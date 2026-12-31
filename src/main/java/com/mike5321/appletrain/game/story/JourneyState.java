package com.mike5321.appletrain.game.story;

import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect;
import com.mike5321.appletrain.game.story.StoryBook.*;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import static com.mike5321.appletrain.game.story.StoryBook.BOOK;

/** Server-only ledger. Only view(owner) may leave the server. */
public final class JourneyState implements INBTSerializable<CompoundTag> {
    private static final class Entry {
        final Card card;
        final String player;
        UUID primary, secondary;
        int vote;
        Entry(Card card, String player) { this.card = card; this.player = player; }
    }
    private record Request(UUID recipient, long expires, boolean repair) {}
    private final Map<UUID,Entry> seats = new LinkedHashMap<>();
    private final Map<UUID,Request> requests = new HashMap<>();
    private int chapter, next, duration, resolved, slowMask, restoreTicks, priorSpeed;
    private boolean voting, repaired, concluded, substitute;
    private Chapter book() { return BOOK.chapters().get(chapter); }
    public int nextChapter() { return next; }
    public int chapter() { return chapter; }
    public int size() { return seats.size(); }
    public int delays() { return Math.max(0, Integer.bitCount(slowMask) - (repaired ? 1 : 0)); }
    public Card card(UUID id) { return seats.containsKey(id) ? seats.get(id).card : null; }
    public void setNext(int index) { next = Math.floorMod(index, BOOK.chapters().size()); }

    public void begin(ServerLevel level, GameState game, List<ServerPlayer> players) {
        chapter = next;
        setNext(next + 1);
        duration = Math.max(1, level.getData(ModAttachments.GAME_TIME).getTime());
        resolved = slowMask = restoreTicks = 0;
        voting = repaired = concluded = substitute = false;
        requests.clear();
        var last = new HashMap<>(seats);
        seats.clear();
        Random rng = new Random(level.random.nextLong());
        var cards = new ArrayList<>(book().deal(players.size(), rng));
        var shuffled = new ArrayList<>(players);
        Collections.shuffle(shuffled, rng);
        Collections.shuffle(cards, rng);
        // Bias away from repeating a story and action, without breaking any pair.
        for (var p : shuffled) {
            var old = last.get(p.getUUID());
            var choice = cards.stream().filter(c -> old == null ||
                    c.scene() != old.card.scene() && !c.action().equals(old.card.action())).findFirst().orElse(cards.getFirst());
            cards.remove(choice);
            seats.put(p.getUUID(), new Entry(choice, p.getGameProfile().getName()));
            game.addRole(p, ModRoles.TRAVELER);
            if (game.getMapEffect() instanceof HarpyExpressTrainMapEffect) HarpyExpressTrainMapEffect.giveKey(p, choice.room());
        }
        level.getData(ModAttachments.ROUND_END).clear();
        // Deal silently. Non-participants get an empty view to clear the previous trip.
        level.players().forEach(JourneyState::sync);
    }

    private static void sync(ServerPlayer p) {
        StateSyncManager.syncPlayerState(p, PlayerStateKind.STORY);
    }
    private void announce(ServerLevel level, String text) {
        for (ServerPlayer p : level.players()) {
            if (!seats.containsKey(p.getUUID())) continue;
            sync(p);
            p.sendSystemMessage(Component.literal("§6白榆线  §r" + text));
        }
    }
    private static String describe(Entry e) {
        return e.card.room() + " 号房 · " + e.card.job() + " " + e.card.name() + "（" + e.player + "）";
    }
    private Entry find(int id) {
        for (Entry e : seats.values()) if (e.card.id() == id) return e;
        return null;
    }
    private Entry contact(Entry self) {
        Entry other = find(self.card.friend());
        if (other != null) return other;
        // A smaller game needs a real, present contact outside this case.
        var external=seats.values().stream().filter(e -> e.card.scene()!=self.card.scene()).toList();
        return external.isEmpty() ? null : external.get((self.card.id()-1) % external.size());
    }
    private boolean preference(Card c) {
        return resolved >= c.event() && c.delay() == ((slowMask & (1 << (c.event()-1))) != 0);
    }
    private String ending() {
        return switch (delays()) {
            case 0 -> "准点抵达";
            case 1 -> "晚点进站";
            case 2 -> "错过接驳";
            default -> "滞留途中";
        };
    }

    /** No hidden vote, identity tag or progress belonging to another player is included. */
    public CompoundTag view(UUID owner) {
        CompoundTag tag = new CompoundTag();
        Entry e = seats.get(owner);
        if (e == null) return tag;
        Card c = e.card;
        var ch = book();
        CompoundTag badges = new CompoundTag();
        seats.forEach((id, person) -> badges.putString(id.toString(), person.card.job()+" · "+person.card.name()));
        tag.put("badges",badges);
        tag.putString("title", ch.code()+" · "+ch.title()+"  /  "+ch.scenes().get(c.scene()-1));
        tag.putString("intro", ch.date()+" · "+ch.trip()+"   "+ch.intro());
        tag.putString("identity", c.room()+" 号房  "+c.name()+" · "+c.job()+"  #"+c.goal()+"  #"+c.action());
        tag.putString("task", c.task());
        tag.putString("line", "“"+c.opening()+"”");
        tag.putString("action", c.action()+" · "+BOOK.actions().get(c.action()));
        tag.putString("target", describe(find(c.target())));
        Entry friend = contact(e);
        tag.putString("friend", friend == null ? "另找一位乘客" : describe(friend));
        tag.putString("memory", find(c.friend()) == null ? "你们曾在旧站排过同一列队。请对方说一件最不想忘记的事。" : c.memory());
        tag.putString("cast", String.join("、",seats.values().stream().filter(a -> a != e && a.card.scene()==c.scene())
                .map(a -> a.card.job()+" "+a.player).toList()));
        var wish = ch.events().get(c.event()-1);
        tag.putString("wish", "第"+c.event()+"次 · "+wish.title()+" / "+(c.delay()?wish.slow():wish.go()));
        tag.putString("result", (e.primary!=null?"✓":"○")+" 心愿   "+(e.secondary!=null?"✓":"○")+" 故交   "+
                (preference(c)?"✓":"○")+" 行车   误点 "+delays()+" 格"+(repaired?" · 已抢修":""));
        tag.putInt("score", (e.primary!=null?1:0)+(e.secondary!=null?1:0)+(preference(c)?1:0));
        tag.putInt("resolved", resolved);
        tag.putBoolean("substitute", substitute);
        tag.putBoolean("repair", !repaired && delays()>0 && (c.action().equals("担保")||c.action().equals("抢修")));
        tag.putBoolean("finished", concluded);
        if (concluded) tag.putString("end", ending()+" · "+tag.getInt("score")+"/3 "+
                (tag.getInt("score")>=2?"此行如愿":"未完待续"));
        if (voting && resolved < 3) {
            Incident ev=ch.events().get(resolved);
            tag.putString("question", ev.question());
            tag.putString("slow", ev.slow());
            tag.putString("go", ev.go());
            tag.putInt("vote", e.vote);
            tag.putInt("weight", weight(c));
            tag.putInt("close", duration - deadline());
        }
        List<String> log = new ArrayList<>();
        for (int i=0;i<resolved;i++) {
            var ev=ch.events().get(i);
            log.add((i+1)+" · "+((slowMask & (1<<i))!=0 ? ev.slowEnd() : ev.goEnd()));
        }
        tag.putString("log", String.join("\n",log));
        return tag;
    }

    private int weight(Card c) { return c.scene() == 10 + resolved ? 2 : 1; }
    private int opening() { return duration * (resolved+1) / 5; }
    private int deadline() { return opening() + Math.max(1, duration / 20); }

    public void tick(ServerLevel level) {
        var game=level.getData(ModAttachments.GAME_STATE);
        if (game.getGameStatus()!=GameState.GameStatus.ACTIVE) return;
        int remaining=level.getData(ModAttachments.GAME_TIME).getTime();
        if (remaining<=0 || seats.isEmpty() || concluded) {
            finish(level);
            GameFunctions.stopGame(level);
            return;
        }
        if (restoreTicks>0 && --restoreTicks==0) level.getData(ModAttachments.TRAIN_STATE).setSpeed(priorSpeed);
        int elapsed=duration-remaining;
        if (resolved<3 && !voting && elapsed>=opening()) {
            voting=true;
            var ev=book().events().get(resolved);
            announce(level,ev.question()+" 请打开人物卡表决。");
        }
        if (voting && elapsed>=deadline()) resolve(level);
        if (!substitute && elapsed>=duration*7/10) {
            substitute=true;
            announce(level,"末段开放转托。找不到原定对象时，可与另一位乘客互相见证。");
        }
    }

    private void resolve(ServerLevel level) {
        int tally=0;
        for (Entry e : seats.values()) {
            tally+=e.vote*weight(e.card);
            e.vote=0;
        }
        boolean slow=tally>0 || (tally==0 && resolved==1);
        var ev=book().events().get(resolved);
        if (slow) {
            slowMask |= 1<<resolved;
            var train=level.getData(ModAttachments.TRAIN_STATE);
            if (restoreTicks==0) priorSpeed=train.getSpeed();
            train.setSpeed(Math.min(priorSpeed, ev.speed()));
            restoreTicks=Math.min(300,Math.max(1,duration/10));
        } else if (chapter==0 && resolved==1) {
            level.getData(ModAttachments.BLACKOUT_STATE).triggerBlackout(160,160);
        }
        resolved++;
        voting=false;
        announce(level,(slow?ev.slowEnd():ev.goEnd())+"  误点 "+delays()+" 格");
    }

    private boolean active(ServerPlayer p) {
        return p!=null && !concluded && seats.containsKey(p.getUUID()) && !GameFunctions.isPlayerEliminated(p)
                && p.level().getData(ModAttachments.GAME_STATE).getGameStatus()==GameState.GameStatus.ACTIVE
                && p.level().getData(ModAttachments.GAME_STATE).isRole(p,ModRoles.TRAVELER);
    }
    public String vote(ServerPlayer player, boolean slow) {
        if (!active(player) || !voting) return "现在没有可参与的表决。";
        Entry e=seats.get(player.getUUID());
        e.vote=slow?1:-1;
        sync(player);
        var ev=book().events().get(resolved);
        return "已选择"+(slow?ev.slow():ev.go())+"。截止前可改票。";
    }

    public String meet(ServerPlayer p, ServerPlayer other, boolean repair) {
        if (!active(p) || !active(other) || p==other || p.level()!=other.level()
                || p.distanceToSqr(other)>25 || !p.hasLineOfSight(other)) return "请与同趟乘客在五格内面对面确认。";
        UUID a=p.getUUID(), b=other.getUUID();
        Entry left=seats.get(a), right=seats.get(b);
        if (repair) {
            if (repaired || delays()==0) return "当前无需抢修，或本局已经抢修过。";
            if (left.card.scene()==right.card.scene() ||
                    !(isCrew(left,right) || isCrew(right,left))) return "需由不同事件的抢修者和担保人共同确认。";
        } else if (!substitute && left.card.scene()!=right.card.scene() && contact(left)!=right && contact(right)!=left) {
            return "请先和同一事件的人或故交交谈。最后三成时间可以转托。";
        }
        long now=p.level().getGameTime();
        Request mutual=requests.get(b);
        if (mutual==null || !mutual.recipient.equals(a) || mutual.expires<now || mutual.repair!=repair) {
            Request previous=requests.get(a);
            if (previous!=null && previous.expires>now+560) return "请稍候再发邀请。";
            requests.put(a,new Request(b,now+600,repair));
            String action=repair?"联手抢修":"互相见证";
            other.sendSystemMessage(Component.literal("§6"+left.player+" 邀你"+action+"，请在 30 秒内面向对方，打开人物卡确认。"));
            other.displayClientMessage(Component.literal(left.player+" 邀你"+action),true);
            return "已邀请 "+right.player+"，请对方在 30 秒内做同一操作。";
        }
        requests.remove(a);
        requests.remove(b);
        if (repair) {
            repaired=true;
            announce(p.serverLevel(),"抢修完成，追回一格误点。已作出的选择保留。");
            return "已共同抢修。";
        }
        recordMeeting(left,right,b);
        recordMeeting(right,left,a);
        sync(p);
        sync(other);
        other.sendSystemMessage(Component.literal("§a已与 "+left.player+" 互相见证。"));
        return "已互相见证。每一项需要不同的乘客。";
    }
    private static boolean isCrew(Entry a, Entry b) {
        return a.card.action().equals("抢修") && b.card.action().equals("担保");
    }
    private void recordMeeting(Entry self, Entry other, UUID partner) {
        if (partner.equals(self.primary) || partner.equals(self.secondary)) return;
        if (self.primary==null && self.card.scene()==other.card.scene()) self.primary=partner;
        else if (self.secondary==null && contact(self)==other) self.secondary=partner;
        else if (substitute) {
            if (self.primary==null) self.primary=partner;
            else if (self.secondary==null) self.secondary=partner;
        }
    }

    public void finish(ServerLevel level) {
        if (concluded || seats.isEmpty()) return;
        if (restoreTicks>0) level.getData(ModAttachments.TRAIN_STATE).setSpeed(priorSpeed);
        restoreTicks=0;
        voting=false;
        requests.clear();
        concluded=true;
        level.getData(ModAttachments.ROUND_END).setOutcome(ending());
        for (ServerPlayer p : level.players()) {
            if (!seats.containsKey(p.getUUID())) continue;
            sync(p);
            var result=view(p.getUUID());
            p.sendSystemMessage(Component.literal("§6"+result.getString("end")+"  §r"+result.getString("result")));
        }
    }

    @Override public @NotNull CompoundTag serializeNBT(@NotNull HolderLookup.Provider provider) {
        CompoundTag t=new CompoundTag();
        t.putInt("chapter",chapter);
        t.putInt("next",next);
        t.putInt("duration",duration);
        t.putInt("resolved",resolved);
        t.putInt("slow",slowMask);
        t.putInt("restore",restoreTicks);
        t.putInt("speed",priorSpeed);
        t.putBoolean("voting",voting);
        t.putBoolean("repaired",repaired);
        t.putBoolean("concluded",concluded);
        t.putBoolean("substitute",substitute);
        var list=new ListTag();
        seats.forEach((uuid,e)->{
            var s=new CompoundTag();
            s.putUUID("uuid",uuid);
            s.putString("player",e.player);
            s.putInt("card",e.card.id());
            s.putInt("vote",e.vote);
            if(e.primary!=null) s.putUUID("primary",e.primary);
            if(e.secondary!=null) s.putUUID("secondary",e.secondary);
            list.add(s);
        });
        t.put("seats",list);
        return t;
    }

    @Override public void deserializeNBT(@NotNull HolderLookup.Provider provider,@NotNull CompoundTag t) {
        seats.clear();
        requests.clear();
        chapter=Math.floorMod(t.getInt("chapter"),3);
        setNext(t.getInt("next"));
        duration=t.getInt("duration");
        resolved=Math.clamp(t.getInt("resolved"),0,3);
        slowMask=t.getInt("slow")&7;
        restoreTicks=t.getInt("restore");
        priorSpeed=t.getInt("speed");
        voting=t.getBoolean("voting") && resolved<3;
        repaired=t.getBoolean("repaired");
        concluded=t.getBoolean("concluded");
        substitute=t.getBoolean("substitute");
        for (Tag item:t.getList("seats",Tag.TAG_COMPOUND)) {
            CompoundTag s=(CompoundTag)item;
            Entry e=new Entry(book().card(s.getInt("card")),s.getString("player"));
            e.vote=Integer.signum(s.getInt("vote"));
            if(s.hasUUID("primary")) e.primary=s.getUUID("primary");
            if(s.hasUUID("secondary")) e.secondary=s.getUUID("secondary");
            seats.put(s.getUUID("uuid"),e);
        }
    }
}
