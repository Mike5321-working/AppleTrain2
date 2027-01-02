package com.mike5321.appletrain.game.story;

import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.story.StoryBook.*;
import com.mike5321.appletrain.game.story.JourneyContacts.Kind;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.train.Journey;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import net.minecraft.Util;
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

/** Server-only ledger. Only filtered passenger and host projections leave the server. */
public final class JourneyState implements INBTSerializable<CompoundTag> {
    private static final class Entry {
        final Card card;
        final String player;
        UUID primary, secondary;
        int vote;
        Entry(Card card, String player) { this.card = card; this.player = player; }
    }

    private final Map<UUID,Entry> seats = new LinkedHashMap<>();
    private final JourneyContacts contacts = new JourneyContacts();
    private final JourneyCommissions commissions = new JourneyCommissions();
    // The world clock keeps ticking while the round clock can be paused.
    private final Map<Integer,Long> offline = new HashMap<>();
    private final Set<Integer> absent = new HashSet<>();
    private boolean checkPresence;
    private static final class CaseSlot {
        final PersonalTask task;
        int waitingSince;
        boolean lateClose;
        CaseSlot(PersonalTask task, int remaining) {
            this.task = task;
            this.waitingSince = remaining;
        }
    }
    private final Map<Integer,CaseSlot> cases = new LinkedHashMap<>();
    // Old active saves keep their original rules until the next deal.
    private JourneyLedger ledger;
    private Rehearsal requested;
    private boolean rehearsal;
    private boolean practiceRequested;
    private int practiceChapter;
    private boolean practice;
    private int trialPoll, trialDeadline;
    private int chapter, next, duration, resolved, slowMask, restoreTicks, priorSpeed;
    private boolean voting, repaired, concluded, substitute;
    private Chapter book() { return BOOK.chapters().get(chapter); }
    public int nextChapter() { return next; }
    public int chapter() { return chapter; }
    public int size() { return seats.size(); }
    public int delays() { return Math.max(0, Integer.bitCount(slowMask) - (repaired ? 1 : 0)); }
    public Card card(UUID id) { return seats.containsKey(id) ? seats.get(id).card : null; }
    public void setNext(int index) { next = Math.floorMod(index, BOOK.chapters().size()); }

    private Set<UUID> expectedReady;
    private int hostChapter;
    public void requestRehearsal(Rehearsal trial) { requested = trial; practiceRequested = false; expectedReady = null; }
    public void requestPractice(boolean enable, int chapterIndex) {
        practiceRequested = enable;
        if (enable) {
            requested = null;
            practiceChapter = Math.floorMod(chapterIndex, BOOK.chapters().size());
        }
        expectedReady = null;
    }

    void confirmHostRoster(List<ServerPlayer> ready,int selectedChapter) {
        expectedReady=new HashSet<>();
        ready.forEach(p->expectedReady.add(p.getUUID()));
        hostChapter=selectedChapter;
    }

    /** A player can enter or leave the ready area during the three-second fade. */
    public boolean acceptHostRoster(List<ServerPlayer> ready) {
        if (expectedReady==null) return true;
        var expected=expectedReady;
        expectedReady=null;
        if (ready.size()!=expected.size() || !ready.stream().allMatch(p->expected.contains(p.getUUID()))) return false;
        if (requested==null && !practiceRequested) setNext(hostChapter);
        return true;
    }
    public Rehearsal requested() { return requested; }
    public boolean rehearsal() { return rehearsal; }
    public boolean practiceRequested() { return practiceRequested; }
    public boolean practice() { return practice; }

    private CaseSlot slot(Entry e) { return cases.get(e.card.scene()); }
    private boolean hasTask(Entry e) { return slot(e) != null; }
    private boolean complete(Entry e) { return hasTask(e) && slot(e).task.complete(e.card.id()); }
    private CompoundTag projection(Entry e) {
        CaseSlot slot = slot(e);
        return slot.task.view(e.card.id(),slot.lateClose,concluded);
    }

    private void makeCases() {
        cases.clear();
        for (int n = 1; n <= 12; n++) {
            int scene = n;
            var ids = seats.values().stream().filter(e -> e.card.scene() == scene)
                    .map(e -> e.card.id()).sorted().toList();
            if (ids.isEmpty()) continue;
            PersonalTask task = chapter == 0 && scene == 1 ? new ReunionCase()
                    : new ScriptedCase(book(),scene,ids,rehearsal);
            cases.put(scene,new CaseSlot(task,duration));
            if (rehearsal && task instanceof ScriptedCase script) trialPoll = script.poll();
        }
    }

    // Invalidates old clicks after a new deal or server restart, even if card numbers repeat.
    private long hostRevision = UUID.randomUUID().getLeastSignificantBits();
    private final Map<Integer,Long> remindedUntil=new HashMap<>();

    long hostRevision() { return hostRevision; }
    private void resetHost() {
        hostRevision=UUID.randomUUID().getLeastSignificantBits();
        remindedUntil.clear();
        expectedReady=null;
    }

    String remind(ServerLevel level,int id,long revision) {
        if (concluded || revision!=hostRevision) return "本趟已更换，请重新选择。";
        ServerPlayer player=participant(level,id);
        if (offline.containsKey(id) || !active(player)) return "对方不在线，未发送。";
        long now=level.getGameTime();
        if (remindedUntil.getOrDefault(id,0L)>now) return "刚提醒过这位乘客，请稍候。";
        remindedUntil.put(id,now+300);
        String text="主持人提醒 · 请按 G 查看行动、提醒和待签单据。";
        contacts.notice(id,text,now);
        flush(level);
        player.sendSystemMessage(Component.literal("§6"+text));
        return "已单独提醒 "+find(id).player;
    }

    /** Whitelist operational facts. Never forward a player's private view, answers or trade tokens. */
    void writeHostReport(ServerLevel level,CompoundTag out) {
        long now=level.getGameTime();
        int remaining=level.getData(ModAttachments.GAME_TIME).getTime();
        out.putLong("revision",hostRevision);
        out.putInt("remaining",(remaining+19)/20);
        out.putInt("delays",delays());
        out.putString("title",book().code()+" · "+book().title()+(practice ? "　测试局" : rehearsal ? "　试演" : "　正式局"));
        if (voting) {
            out.putInt("poll",pollNumber());
            out.putInt("voted",(int)seats.values().stream().filter(e -> e.vote!=0).count());
        }
        var rows=new ListTag();
        for (Entry e:seats.values().stream().sorted(Comparator.comparingInt(entry -> entry.card.id())).toList()) {
            Card card=e.card;
            int id=card.id();
            CaseSlot slot=slot(e);
            boolean done=complete(e);
            var progress=slot!=null ? slot.task.progress(id) : PersonalTask.Progress.waitFor("查看人物卡");
            var row=new CompoundTag();
            row.putInt("id",id);
            row.putString("case",new Rehearsal(chapter,card.scene()).code());
            row.putString("scene",book().scenes().get(card.scene()-1));
            row.putString("player",e.player);
            row.putString("job",card.job());
            row.putString("name",card.name());
            row.putInt("room",card.room());
            row.putBoolean("done",done);
            row.putBoolean("started",progress.started());
            row.putString("step",progress.step());
            int idle=slot==null ? 0 : Math.max(0,slot.waitingSince-remaining)/20;
            row.putInt("idle",idle);
            row.putBoolean("stalled",!done && !progress.waitingPoll() && idle>=60);
            if (slot!=null && slot.lateClose && !done) row.putBoolean("late",true);
            if (remindedUntil.getOrDefault(id,0L)>now)
                row.putInt("cooldown",seconds(remindedUntil.get(id),now));
            if (offline.containsKey(id) || participant(level,id)==null) {
                row.putBoolean("offline",true);
                row.putInt("grace",seconds(offline.getOrDefault(id,now+600),now));
            } else {
                var bill=ledger==null ? null : ledger.bill(id);
                if (bill!=null) {
                    boolean sender=bill.rule.actor()==id;
                    Entry peerEntry = find(bill.rule.peer());
                    Entry actorEntry = find(bill.rule.actor());
                    String text=!bill.sent ? "待本人核单" : sender ? "等 "+(peerEntry == null ? "对方" : peerEntry.card.job())+" 签收"
                            : "待签 · "+(actorEntry == null ? "对方" : actorEntry.card.job());
                    row.putString("bill",text+" "+seconds(bill.expires,now)+"s");
                }
                var invite=contacts.nextFor(id);
                if (invite!=null) {
                    Entry otherEntry = find(invite.other(id));
                    row.putString("invite",invite.kind().label+(invite.to()==id ? "待回应" : "已发出")
                            +" · "+(otherEntry == null ? "乘客" : otherEntry.card.job())+" "+seconds(invite.expires(),now)+"s");
                }
                if (lostFriend(e)) row.putBoolean("transfer",true);
            }
            rows.add(row);
        }
        out.put("rows",rows);
    }
    private static int seconds(long until,long now) { return (int)Math.max(0,(until-now+19)/20); }

    public void begin(ServerLevel level, GameState game, List<ServerPlayer> players) {
        resetHost();
        Rehearsal trial = requested;
        practice = practiceRequested;
        practiceRequested = false;
        rehearsal = !practice && trial != null;
        requested = null;
        trialPoll = trialDeadline = 0;
        chapter = practice ? practiceChapter : rehearsal ? trial.chapter() : next;
        if (!rehearsal && !practice) setNext(next + 1);
        ledger = new JourneyLedger(book());
        duration = Math.max(1, level.getData(ModAttachments.GAME_TIME).getTime());
        resolved = slowMask = restoreTicks = 0;
        voting = repaired = concluded = substitute = false;
        contacts.clear();
        commissions.clear();
        offline.clear();
        absent.clear();
        var last = new HashMap<>(seats);
        seats.clear();
        checkPresence = false;
        Random rng = new Random(level.random.nextLong());
        var cards = new ArrayList<>(practice ? book().dealPractice(players.size(), rng)
                : rehearsal ? trial.cast() : book().deal(players.size(), rng));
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
            ledger.deal(choice.id(),p);
        }
        makeCases();
        // Deal silently. Non-participants get an empty view to clear the previous trip.
        level.players().forEach(JourneyState::sync);
    }

    static void sync(ServerPlayer p) {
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
    private UUID uuidOf(int id) {
        for (var seat : seats.entrySet()) if (seat.getValue().card.id() == id) return seat.getKey();
        return null;
    }
    public static int pureGiftRuleCount() {
        return JourneyLedger.pureGiftRuleCount();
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

    private boolean lostFriend(Entry e) {
        Entry friend = contact(e);
        return !rehearsal && e.secondary == null && friend != null && absent.contains(friend.card.id());
    }

    private int relation(Entry e, Entry other, Entry friend) {
        if (other.card.id()==e.card.target()) return 0;
        if (other.card.scene()==e.card.scene()) return 1;
        return other==friend ? 2 : 3;
    }

    private void directory(Entry e, CompoundTag view) {
        var list = new ListTag();
        Entry friend = rehearsal ? null : contact(e);
        var order = Comparator.<Entry>comparingInt(o -> relation(e,o,friend)).thenComparingInt(o -> o.card.id());
        for (Entry other : seats.values().stream().filter(o -> o!=e).sorted(order).toList()) {
            int id = other.card.id();
            var row = new CompoundTag();
            row.putInt("id",id);
            UUID otherUuid = uuidOf(id);
            if (otherUuid != null) row.putString("uuid", otherUuid.toString());
            row.putString("job",other.card.job());
            row.putString("name",other.card.name());
            row.putString("player",other.player);
            row.putInt("room",other.card.room());
            row.putInt("relation",relation(e,other,friend));
            if (offline.containsKey(id)) row.putLong("offline",offline.get(id));
            list.add(row);
        }
        view.put("directory", list);
        contacts.project(e.card.id(),view,id -> find(id).card.job()+" "+find(id).player, this::uuidOf);
        if (lostFriend(e)) view.putBoolean("friendAway",true);
    }

    public CompoundTag liveView(ServerPlayer player) {
        if (player.level().getData(ModAttachments.GAME_STATE).getGameMode()!=ModGameModes.BAIYU) return new CompoundTag();
        var tag = view(player.getUUID());
        if (tag.contains("directory"))
            contacts.toast(card(player.getUUID()).id(),tag,player.level().getGameTime());
        return tag;
    }

    private void flush(ServerLevel level) {
        contacts.flush(level.players(),p -> {
            Card c=card(p.getUUID());
            return c==null ? -1 : c.id();
        });
    }

    private void presenceChanged(ServerLevel level, Entry changed, String message) {
        for (var slot : cases.values()) slot.task.absent(absent);
        for (ServerPlayer p : level.players()) {
            Entry e = seats.get(p.getUUID());
            if (e==null || offline.containsKey(e.card.id())) continue;
            if (e!=changed && (e.card.scene()==changed.card.scene() || (!rehearsal && contact(e)==changed)))
                contacts.notice(e.card.id(), changed.card.job()+message,level.getGameTime());
            sync(p);
        }
    }

    private void tickContacts(ServerLevel level) {
        long now=level.getGameTime();
        if (checkPresence || now%20==0) {
            checkPresence=false;
            for (var seat : seats.entrySet()) {
                var e=seat.getValue();
                var p=level.getPlayerByUUID(seat.getKey());
                if (p==null && !offline.containsKey(e.card.id())) away(level,e);
                if (p instanceof ServerPlayer online && offline.containsKey(e.card.id()) && active(online)) back(level,e);
            }
        }
        for (var left : offline.entrySet()) {
            if (now>=left.getValue() && absent.add(left.getKey())) {
                refundCommissionsForAbsent(level, left.getKey());
                presenceChanged(level,find(left.getKey()),"仍缺席，请查看行动页或故交页。");
            }
        }
        contacts.tick(now,id -> participant(level,id));
        flush(level);
    }

    private void away(ServerLevel level, Entry e) {
        int id=e.card.id();
        if (offline.putIfAbsent(id,level.getGameTime()+600)!=null) return;
        contacts.leave(id,level.getGameTime());
        if (ledger!=null) {
            for (var b:ledger.involving(id)) cancel(level,b,"一方离线，已取消请求。");
        }
        for (var c : commissions.proposalsInvolving(id)) {
            cancelCommissionProposal(level, c, "一方离线，待接单委托已取消。");
        }
        presenceChanged(level,e,"离线。保留 30 秒，未签单据已取消。");
    }

    private void back(ServerLevel level, Entry e) {
        if (offline.remove(e.card.id())==null) return;
        absent.remove(e.card.id());
        presenceChanged(level,e,"已回来，未结事项可重新发起。");
    }

    /** A directory request only opens a private, revocable invitation. */
    public String locate(ServerPlayer p,int id) {
        if (!active(p)) return "当前无法寻人。";
        var level=p.serverLevel();
        var other=participant(level,id);
        if (p==other || !active(other) || offline.containsKey(id)) return "该乘客暂不在线。";
        int from=card(p.getUUID()).id();
        String result=contacts.invite(from,id,Kind.FIND,level.getGameTime());
        if (!result.isEmpty()) contacts.notice(from,result,level.getGameTime());
        flush(level);
        return result.isEmpty() ? "已邀请"+find(id).card.job()+"，等待对方同意。" : result;
    }

    public String respond(ServerPlayer p, String token, boolean accept) {
        if (!active(p)) return "当前无法回应。";
        ServerLevel level=p.serverLevel();
        long now=level.getGameTime();
        int id=card(p.getUUID()).id();
        var guide=contacts.guide(id);
        if (!accept && guide!=null && guide.token().equals(token)) {
            contacts.close(guide,"已结束寻人，停止共享。",now);
            flush(level);
            return "已结束寻人。";
        }
        var i=contacts.byToken(id,token,now);
        if (i==null || (accept && i.to()!=id)) return "邀请已失效或不属于你。";
        if (!accept) {
            String reason=i.kind().label+(i.from()==id ? "邀请已撤回。" : "邀请已婉拒。");
            contacts.close(i,reason,now);
            flush(level);
            return reason;
        }
        ServerPlayer other=participant(level,i.from());
        if (!active(other)) return "对方已经离开。";
        if (i.kind()==Kind.FIND) {
            contacts.startGuide(i,now,n -> participant(level,n));
            flush(level);
            return "双方已同意。60 秒内可以互看方向和距离。";
        }
        if (!nearby(p,other)) {
            String reason="请靠近到五格内并保持视线无遮挡。";
            contacts.notice(id,reason,now);
            flush(level);
            return reason;
        }
        return meet(p,other,i.kind()==Kind.REPAIR,i);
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
        if (!concluded) directory(e,tag);
        tag.putString("title", ch.code()+" · "+ch.title()+"  /  "+ch.scenes().get(c.scene()-1));
        tag.putString("intro", ch.date()+" · "+ch.trip()+"   "+ch.intro());
        tag.putString("identity", c.room()+" 号房  "+c.name()+" · "+c.job()+"  #"+c.goal()+"  #"+c.action());
        tag.putString("task", c.task());
        tag.putString("line", "“"+c.opening()+"”");
        tag.putString("action", c.action()+" · "+BOOK.actions().get(c.action()));
        Entry target = find(c.target());
        // In older reduced B02 casts the ticket clerk could be absent.
        if (target == null) target = seats.values().stream()
                .filter(a -> a != e && a.card.scene() == c.scene()).findFirst().orElse(null);
        tag.putString("target", target == null ? "请查看行动页" : describe(target));
        if (hasTask(e)) {
            var roleView = projection(e);
            String cast = String.join("、", seats.values().stream().filter(person -> person != e && person.card.scene() == c.scene())
                    .sorted(Comparator.comparingInt(person -> person.card.id()))
                    .map(person -> person.card.job() + " " + person.player).toList());
            roleView.putString("cast", cast);
            for (Entry other : seats.values()) {
                if (other==e || other.card.scene()!=c.scene() || !offline.containsKey(other.card.id())) continue;
                roleView.putString("away",other.card.job());
                roleView.putLong("until",offline.get(other.card.id()));
                if (!absent.contains(other.card.id())) break;
            }
            tag.put("case", roleView);
        }
        if (ledger != null) {
            var wallet = ledger.view(c.id());
            int other = wallet.getInt("other");
            if (wallet.contains("bill")) {
                Entry otherEntry = other == 0 ? null : find(other);
                UUID otherUuid = other == 0 ? null : uuidOf(other);
                wallet.putString("partner",other == 0 ? "站务柜台" : otherEntry == null ? "同行乘客" : describe(otherEntry));
                wallet.putString("party",other == 0 ? "站务柜台" : otherEntry == null ? "同行乘客" : otherEntry.card.job()+" "+otherEntry.player);
                if (otherUuid != null) wallet.putString("partnerUuid", otherUuid.toString());
                wallet.putBoolean("received",ledger.bill(c.id()).rule.actor()!=c.id());
            }
            wallet.remove("other");
            var scene = tag.getCompound("case");
            var trades = new ListTag();
            var storyGifts = new ListTag();
            int coins = ledger.coins(c.id());
            for (int i=0;i<scene.getInt("count");i++) {
                String cmd = scene.getString("cmd"+i);
                String rawLabel = scene.getString("label"+i);
                var r = JourneyLedger.rule(cmd);
                if (r != null) {
                    scene.putString("label"+i,"◇ "+rawLabel);
                    if (r.isP2pTrade()) {
                        Entry peerEntry = find(r.peer());
                        UUID peerUuid = uuidOf(r.peer());
                        scene.putBoolean("trade"+i, true);
                        scene.putString("tradePeer"+i, peerEntry == null ? "对方" : peerEntry.card.job());
                        scene.putString("tradeTitle"+i, r.title());
                        if (!concluded && peerEntry != null && peerUuid != null) {
                            var entry = new CompoundTag();
                            entry.putString("key", cmd);
                            entry.putString("label", rawLabel);
                            entry.putString("title", r.title());
                            entry.putString("peerUuid", peerUuid.toString());
                            entry.putString("peerJob", peerEntry.card.job());
                            entry.putString("peerPlayer", peerEntry.player);
                            entry.putString("peerName", peerEntry.card.job() + " " + peerEntry.player);
                            entry.putInt("items", r.items());
                            if (r.items() != 0) entry.putString("itemName", ledger.goodName(r.origin()));
                            entry.putInt("cash", r.cash());
                            entry.putInt("fee", r.fee());
                            entry.putInt("share", r.share());
                            entry.putInt("cost", r.cost());
                            entry.putInt("otherCost", r.otherCost());
                            entry.putInt("after", coins - r.cost());
                            if (r.proof() != 0) entry.putString("proof", ledger.goodName(r.proof()));
                            entry.putBoolean("hasProof", r.proof() == 0 || ledger.holds(c.id(), r.proof(), 1));
                            entry.putBoolean("hasProp", r.items() <= 0 || (ledger.opened(c.id()) && ledger.holds(c.id(), r.origin(), Math.abs(r.items()))));
                            entry.putString("terms", ledger.describeTerms(r, true));
                            entry.putString("summary", ledger.describeSummary(r, true));
                            entry.putBoolean("offline", offline.containsKey(r.peer()));
                            trades.add(entry);
                        }
                    } else if (r.pureGift()) {
                        Entry peerEntry = find(r.peer());
                        UUID peerUuid = uuidOf(r.peer());
                        scene.putBoolean("gift"+i, true);
                        scene.putString("giftPeer"+i, peerEntry == null ? "对方" : peerEntry.card.job());
                        scene.putString("giftTitle"+i, r.title());
                        if (!concluded && r.actor() == c.id() && peerUuid != null) {
                            var item = ledger.good(r.origin());
                            var gift = new CompoundTag();
                            gift.putString("cmd", cmd);
                            gift.putString("peerUuid", peerUuid.toString());
                            gift.putString("title", r.title());
                            gift.putString("label", rawLabel);
                            gift.putString("itemName", item.name());
                            gift.putInt("itemModel", item.model());
                            gift.putInt("count", Math.abs(r.items()));
                            gift.putBoolean("outgoing", r.items() > 0);
                            gift.putString("kind", r.giftKind());
                            gift.putBoolean("offline", offline.containsKey(r.peer()));
                            storyGifts.add(gift);
                        }
                    }
                }
            }
            if (!trades.isEmpty()) wallet.put("trades", trades);
            if (!storyGifts.isEmpty()) tag.put("storyGifts", storyGifts);
            if (!concluded && hasTask(e) && slot(e).task instanceof ScriptedCase script) {
                var locked = new ListTag();
                for (var lt : script.lockedP2pTrades(c.id())) {
                    var r = lt.rule();
                    Entry peerEntry = find(r.peer());
                    UUID peerUuid = uuidOf(r.peer());
                    if (peerEntry == null || peerUuid == null) continue;
                    var entry = new CompoundTag();
                    entry.putString("key", lt.key());
                    entry.putString("label", lt.label());
                    entry.putString("title", r.title());
                    entry.putString("peerUuid", peerUuid.toString());
                    entry.putString("peerJob", peerEntry.card.job());
                    entry.putString("peerPlayer", peerEntry.player);
                    entry.putString("peerName", peerEntry.card.job() + " " + peerEntry.player);
                    entry.putInt("items", r.items());
                    if (r.items() != 0) entry.putString("itemName", ledger.goodName(r.origin()));
                    entry.putInt("cash", r.cash());
                    entry.putInt("fee", r.fee());
                    entry.putInt("share", r.share());
                    entry.putInt("cost", r.cost());
                    entry.putInt("otherCost", r.otherCost());
                    if (r.proof() != 0) entry.putString("proof", ledger.goodName(r.proof()));
                    entry.putString("terms", ledger.describeTerms(r, true));
                    entry.putString("summary", ledger.describeSummary(r, true));
                    entry.putString("reason", lt.reason());
                    entry.putBoolean("offline", offline.containsKey(r.peer()));
                    locked.add(entry);
                }
                if (!locked.isEmpty()) wallet.put("lockedTrades", locked);
            }
            wallet.putInt("escrowed", commissions.escrowedBy(c.id()));
            tag.put("wallet",wallet);
            var commTag = commissions.project(c.id(), this::roleLabel,
                    id -> {
                        UUID u = uuidOf(id);
                        return u == null ? null : u.toString();
                    }, absent);
            if (!concluded) {
                var repairPeers = new ListTag();
                for (var entry : seats.entrySet()) {
                    if (canJointRepair(e, entry.getValue())) {
                        repairPeers.add(net.minecraft.nbt.StringTag.valueOf(entry.getKey().toString()));
                    }
                }
                if (!repairPeers.isEmpty()) commTag.put("repairEligible", repairPeers);
                var handovers = new ListTag();
                for (int i = 0; i < scene.getInt("count"); i++) {
                    String cmd = scene.getString("cmd" + i);
                    String rawLabel = scene.getString("label" + i);
                    if (rawLabel.startsWith("◇ ")) rawLabel = rawLabel.substring(2);
                    var r = JourneyLedger.rule(cmd);
                    if (r != null && r.peer() != 0 && !r.isP2pTrade()) {
                        UUID peerUuid = uuidOf(r.peer());
                        if (peerUuid != null) {
                            var h = new CompoundTag();
                            h.putString("key", cmd);
                            h.putString("title", r.title());
                            h.putString("label", rawLabel);
                            h.putString("peerUuid", peerUuid.toString());
                            handovers.add(h);
                        }
                    }
                }
                if (!handovers.isEmpty()) commTag.put("handovers", handovers);
            }
            tag.put("commissions", commTag);
            if (!concluded) {
                var props = new ListTag();
                for (var lot : ledger.lotsOf(c.id()).entrySet()) {
                    int origin = lot.getKey();
                    int count = lot.getValue();
                    if (origin <= 0 || count <= 0) continue;
                    var good = ledger.good(origin);
                    if (good == null) continue;
                    var p = new CompoundTag();
                    p.putInt("source", origin);
                    p.putString("name", good.name());
                    p.putInt("model", good.model());
                    p.putInt("count", count);
                    p.putBoolean("ownProp", origin == c.id());
                    Card originCard = ch.card(origin);
                    p.putString("originRole", originCard.job() + " · " + originCard.name());
                    var proofRules = ledger.proofRulesUsing(chapter, origin);
                    if (!proofRules.isEmpty()) {
                        List<String> titles = proofRules.stream().map(JourneyLedger.Rule::title).distinct().toList();
                        p.putString("proofTitles", String.join(" / ", titles));
                        var proofPeers = new ListTag();
                        Set<String> seenPeers = new LinkedHashSet<>();
                        for (var r : proofRules) {
                            UUID actorUuid = uuidOf(r.actor());
                            UUID peerUuid = r.peer() == 0 ? null : uuidOf(r.peer());
                            if (actorUuid != null && !actorUuid.equals(owner)) seenPeers.add(actorUuid.toString());
                            if (peerUuid != null && !peerUuid.equals(owner)) seenPeers.add(peerUuid.toString());
                            for (var seat : seats.entrySet()) {
                                if (!seat.getKey().equals(owner) && seat.getValue().card.scene() == ch.card(r.actor()).scene()) {
                                    seenPeers.add(seat.getKey().toString());
                                }
                            }
                        }
                        seenPeers.forEach(u -> proofPeers.add(net.minecraft.nbt.StringTag.valueOf(u)));
                        if (!proofPeers.isEmpty()) p.put("proofPeers", proofPeers);
                    }
                    var sameScenePeers = new ListTag();
                    for (var seat : seats.entrySet()) {
                        if (!seat.getKey().equals(owner) && seat.getValue().card.scene() == c.scene()) {
                            sameScenePeers.add(net.minecraft.nbt.StringTag.valueOf(seat.getKey().toString()));
                        }
                    }
                    if (!sameScenePeers.isEmpty()) p.put("sameScenePeers", sameScenePeers);
                    p.putString("sceneTitle", ch.scenes().get(c.scene() - 1));
                    props.add(p);
                }
                if (!props.isEmpty()) tag.put("presentableProps", props);
            }
        }
        if (!concluded) {
            var cardPreview = new CompoundTag();
            cardPreview.putInt("room", c.room());
            cardPreview.putString("job", c.job());
            cardPreview.putString("name", c.name());
            cardPreview.putString("player", e.player);
            cardPreview.putString("action", c.action());
            cardPreview.putString("actionDesc", BOOK.actions().getOrDefault(c.action(), ""));
            cardPreview.putString("opening", c.opening());
            cardPreview.putString("tripLine", ch.code() + " · " + ch.title() + "（" + ch.date() + " · " + ch.route() + "）");
            tag.put("cardPreview", cardPreview);
        }
        Entry friend = contact(e);
        tag.putString("friend", friend == null ? "另找一位乘客" : describe(friend));
        tag.putString("memory", find(c.friend()) == null ? "你们曾在旧站排过同一列队。请对方说一件最不想忘记的事。" : c.memory());
        tag.putString("cast", String.join("、",seats.values().stream().filter(a -> a != e && a.card.scene()==c.scene())
                .map(a -> a.card.job()+" "+a.player).toList()));
        var wish = ch.events().get(c.event()-1);
        tag.putString("wish", "第"+c.event()+"次 · "+wish.title()+" / "+(c.delay()?wish.slow():wish.go()));
        boolean personal = hasTask(e) ? complete(e) : e.primary != null;
        boolean oldFriend = e.secondary != null;
        boolean travel = !rehearsal && preference(c);
        int score = (personal ? 1 : 0) + (oldFriend ? 1 : 0) + (travel ? 1 : 0);
        boolean success = (rehearsal || (practice && seats.size() < 6)) ? personal : score >= 2 && (!hasTask(e) || personal);
        tag.putBoolean("personal", personal);
        if (!concluded && !rehearsal && !practice && hasTask(e) && personal && !success)
            tag.putString("remaining", resolved >= c.event() ? "还差故交见证 · "+tag.getString("friend")
                    : "还需故交见证，或等行车表决符合你的期望。");
        if (!concluded && personal && lostFriend(e) && !success)
            tag.putString("remaining","故交缺席，可与其他案件的乘客互相见证。");
        tag.putBoolean("success", success);
        tag.putBoolean("rehearsal", rehearsal);
        tag.putBoolean("practice", practice);
        tag.putString("result", (personal ? "✓" : "○") + " 心愿" + (practice ? " · 测试局（" + seats.size() + "人）"
                : rehearsal ? " · 单案试演" :
                "   " + (oldFriend ? "✓" : "○") + " 故交   " + (travel ? "✓" : "○") +
                " 行车   误点 " + delays() + " 格" + (repaired ? " · 已抢修" : "")));
        tag.putInt("score", score);
        tag.putInt("resolved", resolved);
        tag.putBoolean("substitute", substitute);
        tag.putBoolean("repair", !rehearsal && !repaired && delays()>0 && (c.action().equals("担保")||c.action().equals("抢修")));
        tag.putBoolean("finished", concluded);
        if (!concluded) {
            tag.put("witness", buildWitnessProjection(e, friend));
        }
        if (concluded) tag.putString("end", (practice ? "测试局结束" : rehearsal ? "试演结束" : ending() + " · " + score + "/3") +
                (success ? " · 此行如愿" : " · 未完待续"));
        if (rehearsal) {
            tag.remove("wish");
            tag.remove("friend");
            tag.remove("memory");
        }
        if (voting) {
            Incident ev=ch.events().get(pollNumber()-1);
            String summary = reports();
            if (!summary.isEmpty()) tag.putString("reports",summary);
            tag.putString("question", ev.question());
            tag.putString("slow", ev.slow());
            tag.putString("go", ev.go());
            tag.putInt("vote", e.vote);
            tag.putInt("weight", weight(c));
            tag.putInt("close", duration - deadline());
        }
        List<String> log = new ArrayList<>();
        for (int i=0;i<resolved;i++) {
            int index = rehearsal ? trialPoll - 1 : i;
            var ev=ch.events().get(index);
            log.add((index+1)+" · "+((slowMask & (1<<index))!=0 ? ev.slowEnd():ev.goEnd()));
        }
        tag.putString("log", String.join("\n",log));
        return tag;
    }

    private CompoundTag buildWitnessProjection(Entry e, Entry friend) {
        Card c = e.card;
        CompoundTag w = new CompoundTag();
        CaseSlot caseSlot = slot(e);
        boolean scripted = caseSlot != null && caseSlot.task instanceof ScriptedCase;
        boolean started = caseSlot == null || caseSlot.task.progress(c.id()).started();
        w.putBoolean("scripted", scripted);
        w.putBoolean("started", started);
        w.putBoolean("needsExtra", needsWitness(e));
        w.putBoolean("oldFriendDone", e.secondary != null);
        w.putBoolean("hasRepairRole", !rehearsal && ("抢修".equals(c.action()) || "担保".equals(c.action())));
        w.putBoolean("repaired", repaired);
        w.putInt("delays", delays());
        if (!rehearsal && friend != null) {
            UUID friendUuid = uuidOf(friend.card.id());
            if (friendUuid != null) w.putString("friendUuid", friendUuid.toString());
        }
        if (e.primary != null) w.putString("primaryUuid", e.primary.toString());
        if (e.secondary != null) w.putString("secondaryUuid", e.secondary.toString());

        ListTag sameScene = new ListTag();
        seats.values().stream()
                .filter(other -> other != e && other.card.scene() == c.scene())
                .sorted(Comparator.comparingInt(other -> other.card.id()))
                .forEach(other -> {
                    UUID u = uuidOf(other.card.id());
                    if (u != null) sameScene.add(net.minecraft.nbt.StringTag.valueOf(u.toString()));
                });
        if (!sameScene.isEmpty()) w.put("sameScene", sameScene);

        ListTag expectedMeets = new ListTag();
        ListTag completedMeets = new ListTag();
        if (caseSlot != null && caseSlot.task instanceof ScriptedCase script) {
            for (int peerCard : script.expectedContacts(c.id()).stream().sorted().toList()) {
                UUID u = uuidOf(peerCard);
                if (u == null) continue;
                expectedMeets.add(net.minecraft.nbt.StringTag.valueOf(u.toString()));
                if (script.hasMet(c.id(), peerCard)) {
                    completedMeets.add(net.minecraft.nbt.StringTag.valueOf(u.toString()));
                }
            }
        } else if (caseSlot != null && caseSlot.task instanceof ReunionCase reunion) {
            for (int peerCard : reunion.pendingMeetCards(c.id()).stream().sorted().toList()) {
                UUID u = uuidOf(peerCard);
                if (u != null) expectedMeets.add(net.minecraft.nbt.StringTag.valueOf(u.toString()));
            }
        }
        if (!expectedMeets.isEmpty()) w.put("expectedMeets", expectedMeets);
        if (!completedMeets.isEmpty()) w.put("completedMeets", completedMeets);
        return w;
    }

    private int pollNumber() { return rehearsal ? trialPoll : resolved + 1; }
    private int weight(Card c) { return c.scene() == 9 + pollNumber() ? 2 : 1; }
    private int opening() { return duration * (resolved+1) / 5; }
    private int deadline() { return rehearsal ? trialDeadline : opening() + Math.max(1, duration / 20); }

    private String reports() {
        CaseSlot slot = cases.get(9 + pollNumber());
        return slot != null && slot.task instanceof ScriptedCase script ? script.reports() : "";
    }

    private boolean shouldOpen(int elapsed) {
        if (voting) return false;
        if (!rehearsal) return resolved < 3 && elapsed >= opening();
        if (trialPoll == 0 || resolved != 0) return false;
        if (elapsed < duration / 2 && cases.values().stream().noneMatch(slot ->
                slot.task instanceof ScriptedCase script && script.readyToVote())) return false;
        trialDeadline = elapsed + Math.min(600, Math.max(1, duration / 20));
        return true;
    }

    public void tick(ServerLevel level) {
        var game=level.getData(ModAttachments.GAME_STATE);
        if (game.getGameStatus()!=GameState.GameStatus.ACTIVE) return;
        if (!concluded) {
            tickContacts(level);
            tickCommissions(level);
        }
        if (ledger != null) for (var bill : ledger.expired(level.getGameTime()))
            cancel(level,bill,"钱物请求已过期，未移交财物。");
        int remaining=level.getData(ModAttachments.GAME_TIME).getTime();
        if (remaining<=0 || seats.isEmpty() || concluded ||
                (rehearsal && absent.size()<seats.size()
                        && seats.values().stream().allMatch(e -> complete(e) || absent.contains(e.card.id())))) {
            finish(level);
            GameFunctions.stopGame(level);
            return;
        }
        if (restoreTicks>0 && --restoreTicks==0) setTrainSpeed(level, priorSpeed);
        int elapsed=duration-remaining;
        if (shouldOpen(elapsed)) {
            voting=true;
            var ev=book().events().get(pollNumber()-1);
            announce(level,ev.question()+" 请打开人物卡表决。");
        }
        if (voting && (elapsed>=deadline() || rehearsal && seats.values().stream().allMatch(e -> e.vote != 0 || absent.contains(e.card.id()))))
            resolve(level);
        // Other cases cannot reset this case's inactivity window.
        if (elapsed >= duration * 7 / 10) for (CaseSlot slot : cases.values()) {
            if (slot.lateClose || slot.waitingSince - remaining < Math.min(600, Math.max(1, duration / 20))) continue;
            slot.lateClose = true;
            if (substitute) for (var p : level.players()) {
                Entry e = seats.get(p.getUUID());
                if (e != null && slot(e) == slot) sync(p);
            }
        }
        if (!substitute && elapsed>=duration*7/10) {
            substitute=true;
            for (var p : level.players()) {
                Entry e = seats.get(p.getUUID());
                if (e == null) continue;
                sync(p);
                p.sendSystemMessage(Component.literal(hasTask(e)
                        ? "进入末段。久候未果可在行动页留存未决。" + (rehearsal ? "" : "故交可另找案外乘客转托。")
                        : "末段开放转托。找不到原定对象时，可与另一位乘客互相见证。"));
            }
        }
    }

    private static void setTrainSpeed(ServerLevel level, int speed) {
        TrainRun run = TrainService.active(level);
        Journey.Phase phase = run == null ? null : run.phase();
        if (run != null && !run.ended()
                && (phase == Journey.Phase.READY || phase == Journey.Phase.RUNNING || phase == Journey.Phase.STOPPED)) {
            TrainService.get(level).speed(level, Math.max(0, Math.min(speed, Journey.MAX_SPEED)));
        }
    }

    private void resolve(ServerLevel level) {
        int tally=0;
        for (Entry e : seats.values()) {
            tally+=e.vote*weight(e.card);
            e.vote=0;
        }
        int number = pollNumber();
        boolean slow=tally>0 || (tally==0 && number==2);
        var ev=book().events().get(number-1);
        for (var slot : cases.values()) {
            if (slot.task instanceof ScriptedCase script && script.poll() == number) {
                script.resolve(number,slow);
                slot.waitingSince = level.getData(ModAttachments.GAME_TIME).getTime();
                slot.lateClose = false;
            }
        }
        if (slow) {
            slowMask |= 1<<(number-1);
            TrainRun run = TrainService.active(level);
            if (restoreTicks==0) priorSpeed = run != null ? run.speed() : 0;
            setTrainSpeed(level, Math.min(priorSpeed, ev.speed()));
            restoreTicks=Math.min(300,Math.max(1,duration/10));
        } else if (chapter==0 && number==2) {
            level.getData(ModAttachments.BLACKOUT_STATE).triggerBlackout(160,160);
        }
        resolved++;
        voting=false;
        announce(level,(slow?ev.slowEnd():ev.goEnd())+"  误点 "+delays()+" 格");
    }

    private boolean active(ServerPlayer p) {
        return p!=null && !concluded && seats.containsKey(p.getUUID()) && !GameFunctions.isPlayerEliminated(p)
                && p.level().getData(ModAttachments.GAME_STATE).getGameMode()==ModGameModes.BAIYU
                && p.level().getData(ModAttachments.GAME_TIME).hasTime()
                && p.level().getData(ModAttachments.GAME_STATE).getGameStatus()==GameState.GameStatus.ACTIVE
                && p.level().getData(ModAttachments.GAME_STATE).isRole(p,ModRoles.TRAVELER);
    }
    public String vote(ServerPlayer player, boolean slow) {
        if (!active(player) || !voting) return "现在没有可参与的表决。";
        Entry e=seats.get(player.getUUID());
        e.vote=slow?1:-1;
        sync(player);
        var ev=book().events().get(pollNumber()-1);
        return "已选择"+(slow?ev.slow():ev.go())+(rehearsal ? "。全员投票后即结算。" : "。截止前可改票。");
    }

    // Only notify a participant if their own information has changed.
    private Map<UUID,CompoundTag> caseViews(CaseSlot slot) {
        Map<UUID,CompoundTag> before = new HashMap<>();
        seats.forEach((id, e) -> {
            if (slot(e) == slot) before.put(id, projection(e));
        });
        return before;
    }

    private void syncCase(ServerPlayer actor, CaseSlot slot, Map<UUID,CompoundTag> before) {
        slot.waitingSince = actor.level().getData(ModAttachments.GAME_TIME).getTime();
        slot.lateClose = false;
        for (var p : actor.serverLevel().players()) {
            UUID id = p.getUUID();
            if (!before.containsKey(id)) continue;
            var after = projection(seats.get(id));
            if (after.equals(before.get(id))) continue;
            sync(p);
            if (p != actor && (!after.getString("next").equals(before.get(id).getString("next"))
                    || !after.getString("status").equals(before.get(id).getString("status")))) {
                p.sendSystemMessage(Component.literal("§6职业行动 · §r" + after.getString("next")));
            }
        }
    }

    public boolean act(ServerPlayer p, String key) {
        if (!active(p)) return false;
        Entry e = seats.get(p.getUUID());
        var slot = slot(e);
        if (slot == null || !slot.task.prompt(e.card.id(),slot.lateClose).allows(key)) return false;
        if (ledger != null) {
            int id=e.card.id();
            if (ledger.bill(id)!=null) return refuse(p,"请先在钱物页确认或取消当前请求。");
            String error=ledger.checkProp(p,id);
            if (!error.isEmpty()) return refuse(p,error);
            var rule = JourneyLedger.rule(key);
            if (rule != null) {
                if (rule.actor()!=id || rule.peer()!=0 && find(rule.peer())==null) return false;
                if (offline.containsKey(rule.peer())) return refuse(p,"对方暂时离线，交接尚未发起。");
                ledger.preview(new JourneyLedger.Bill(rule,key,p.level().getGameTime()));
                sync(p);
                return true;
            }
        }
        return perform(p,e,key,null,null);
    }

    private boolean perform(ServerPlayer p,Entry e,String key,JourneyLedger.Bill bill,ServerPlayer peer) {
        var slot=slot(e);
        var before = caseViews(slot);
        String summary = voting ? reports() : "";
        if (!slot.task.prompt(e.card.id(), slot.lateClose).apply(key)) return false;
        if (ledger!=null) ledger.open(e.card.id());
        if (bill!=null) ledger.commit(bill,p,peer);
        syncCase(p, slot, before);
        if (voting && !summary.equals(reports())) {
            for (var viewer : p.serverLevel().players())
                if (seats.containsKey(viewer.getUUID())) sync(viewer);
        }
        return true;
    }

    public static boolean boundItem(net.minecraft.world.item.ItemStack stack) {
        return JourneyLedger.bound(stack);
    }
    private boolean refuse(ServerPlayer p,String reason) {
        if (ledger!=null && active(p)) {
            ledger.warn(card(p.getUUID()).id(),reason,p.level().getGameTime());
            sync(p);
        }
        p.sendSystemMessage(Component.literal("§6白榆钱物 · §r"+reason));
        return false;
    }
    private ServerPlayer participant(ServerLevel level,int card) {
        for (var p : level.players()) {
            var entry=seats.get(p.getUUID());
            if (entry!=null && entry.card.id()==card) return p;
        }
        return null;
    }
    private void notifyBill(ServerLevel level,JourneyLedger.Bill b,String line) {
        for (var p : level.players()) {
            var e=seats.get(p.getUUID());
            if (e!=null && (e.card.id()==b.rule.actor() || b.sent && e.card.id()==b.rule.peer())) {
                contacts.notice(e.card.id(),line,level.getGameTime());
                sync(p);
                p.sendSystemMessage(Component.literal("§6白榆钱物 · §r"+line));
            }
        }
    }
    private void cancel(ServerLevel level,JourneyLedger.Bill bill,String reason) {
        ledger.remove(bill);
        notifyBill(level,bill,reason);
    }
    public void leave(ServerPlayer p) {
        Entry e=seats.get(p.getUUID());
        if (e!=null && !concluded) away(p.serverLevel(),e);
    }
    public void reconcile(ServerPlayer p) {
        if (active(p)) back(p.serverLevel(),seats.get(p.getUUID()));
        if (ledger==null || !active(p)) {
            JourneyLedger.clear(p);
            return;
        }
        if (!ledger.reissue(p,card(p.getUUID()).id())) refuse(p,"请腾出快捷栏后在钱物页补领。");
    }
    public boolean reissue(ServerPlayer p) {
        if (ledger==null || !active(p)) return false;
        int id=card(p.getUUID()).id();
        if (ledger.bill(id)!=null) return refuse(p,"请先取消待办请求。");
        if (!ledger.reissue(p,id)) return refuse(p,"快捷栏已满。");
        sync(p);
        p.sendSystemMessage(Component.literal("已按本趟记录补齐物品，余额不变。"));
        return true;
    }
    private static boolean nearby(ServerPlayer a,ServerPlayer b) {
        return a!=b && a.level()==b.level() && a.distanceToSqr(b)<=25 && a.hasLineOfSight(b) && b.hasLineOfSight(a);
    }
    public boolean pay(ServerPlayer p,ServerPlayer to,int amount) {
        if (ledger==null || amount<1 || amount>99 || !active(p) || !active(to) || !nearby(p,to))
            return refuse(p,"请与本趟乘客在五格内面对面办理。");
        int id=card(p.getUUID()).id();
        if (ledger.bill(id)!=null) return refuse(p,"请先处理当前请求。");
        var rule=new JourneyLedger.Rule(id,card(to.getUUID()).id(),0,amount,0,0,"自愿转账",0);
        var b=new JourneyLedger.Bill(rule,"",p.level().getGameTime());
        String error=ledger.validate(b,p,to);
        if (!error.isEmpty()) return refuse(p,error);
        ledger.preview(b);
        sync(p);
        return true;
    }

    /** Creates and immediately delivers a face-to-face P2P money story trade offer to the targeted peer. */
    public boolean proposeFaceToFaceTrade(ServerPlayer actor, UUID targetUuid, String key) {
        if (ledger == null || !active(actor)) return false;
        ServerLevel level = actor.serverLevel();
        if (!(level.getPlayerByUUID(targetUuid) instanceof ServerPlayer peer) || !active(peer) || !nearby(actor, peer)) {
            return refuse(actor, "请与交易对象保持在五格内、视线无遮挡。");
        }
        Entry actorEntry = seats.get(actor.getUUID());
        Entry peerEntry = seats.get(peer.getUUID());
        int actorId = actorEntry.card.id();
        int peerId = peerEntry.card.id();
        if (ledger.bill(actorId) != null) return refuse(actor, "你还有待签单据未处理，请先办完或取消。");
        if (ledger.bill(peerId) != null) return refuse(actor, "对方还有待签单据待处理，请稍候。");
        var slot = slot(actorEntry);
        if (slot == null || !slot.task.prompt(actorId, slot.lateClose).allows(key)) {
            return refuse(actor, "该交易项目尚未解锁或已失效，请核对任务条件。");
        }
        String propError = ledger.checkProp(actor, actorId);
        if (!propError.isEmpty()) return refuse(actor, propError);
        var rule = JourneyLedger.rule(key);
        if (rule == null || !rule.isP2pTrade() || rule.actor() != actorId || rule.peer() != peerId) {
            return refuse(actor, "当前面对的乘客不是该交易的指定对象。");
        }
        var bill = new JourneyLedger.Bill(rule, key, level.getGameTime());
        String error = ledger.validate(bill, actor, peer);
        if (!error.isEmpty()) return refuse(actor, error);
        ledger.preview(bill);
        ledger.send(bill);
        notifySentOffer(level, actor, peer, bill);
        return true;
    }

    /** Creates and immediately delivers a face-to-face voluntary coin transfer offer to the targeted peer. */
    public boolean proposeFaceToFaceTransfer(ServerPlayer actor, UUID targetUuid, int amount) {
        if (ledger == null || amount < 1 || amount > 99 || !active(actor)) {
            return refuse(actor, "转账金额须为 1 至 99 枚铜币。");
        }
        ServerLevel level = actor.serverLevel();
        if (!(level.getPlayerByUUID(targetUuid) instanceof ServerPlayer peer) || !active(peer) || !nearby(actor, peer)) {
            return refuse(actor, "请与收款对象保持在五格内、视线无遮挡。");
        }
        int actorId = card(actor.getUUID()).id();
        int peerId = card(peer.getUUID()).id();
        if (ledger.bill(actorId) != null) return refuse(actor, "你还有待签单据未处理，请先办完或取消。");
        if (ledger.bill(peerId) != null) return refuse(actor, "对方还有待签单据待处理，请稍候。");
        var rule = new JourneyLedger.Rule(actorId, peerId, 0, amount, 0, 0, "自愿转账", 0);
        var bill = new JourneyLedger.Bill(rule, "", level.getGameTime());
        String error = ledger.validate(bill, actor, peer);
        if (!error.isEmpty()) return refuse(actor, error);
        ledger.preview(bill);
        ledger.send(bill);
        notifySentOffer(level, actor, peer, bill);
        return true;
    }

    private void notifySentOffer(ServerLevel level, ServerPlayer actor, ServerPlayer peer, JourneyLedger.Bill bill) {
        long now = level.getGameTime();
        Entry actorEntry = seats.get(actor.getUUID());
        Entry peerEntry = seats.get(peer.getUUID());
        String actorLabel = actorEntry == null ? actor.getGameProfile().getName()
                : actorEntry.card.job() + " " + actorEntry.player;
        String peerLabel = peerEntry == null ? peer.getGameProfile().getName()
                : peerEntry.card.job() + " " + peerEntry.player;
        String actorNotice;
        String peerNotice;
        if (bill.gift()) {
            int coins = Math.abs(bill.rule.cash());
            actorNotice = "已向 " + peerLabel + " 发起自愿转账 " + coins + " 枚，等待对方确认（30 秒内有效）。";
            peerNotice = actorLabel + " 欲向你转账 " + coins + " 枚铜币，请面对对方长按 F 选择「转账」确认（30 秒内有效）。";
        } else if (bill.rule.isP2pTrade()) {
            actorNotice = "已向 " + peerLabel + " 发起「" + bill.rule.title() + "」，等待对方长按 F 确认（30 秒内有效）。";
            peerNotice = actorLabel + " 向你发起交易「" + bill.rule.title() + "」，请面对对方长按 F 选择「交易」确认（30 秒内有效）。";
        } else if (bill.rule.pureGift()) {
            actorNotice = "已向 " + peerLabel + " 发起交物「" + bill.rule.title() + "」，等待对方长按 F 确认（30 秒内有效）。";
            peerNotice = actorLabel + " 向你发起交物「" + bill.rule.title() + "」，请面对对方长按 F 选择「赠送」或按 G 签收（30 秒内有效）。";
        } else {
            actorNotice = "已向 " + peerLabel + " 送交「" + bill.rule.title() + "」，等待对方确认。";
            peerNotice = actorLabel + " 送交「" + bill.rule.title() + "」，请按 G 查看钱物页确认。";
        }
        contacts.notice(bill.rule.actor(), actorNotice, now);
        contacts.notice(bill.rule.peer(), peerNotice, now);
        sync(actor);
        sync(peer);
        actor.sendSystemMessage(Component.literal("§6白榆钱物 · §r" + actorNotice));
        peer.sendSystemMessage(Component.literal("§6白榆钱物 · §r" + peerNotice));
    }

    public boolean trade(ServerPlayer p,String token,boolean accept) {
        if (ledger==null || !active(p)) return false;
        int id=card(p.getUUID()).id();
        var b=ledger.bill(id);
        if (b==null || !b.id.toString().equals(token)) {
            p.sendSystemMessage(Component.literal("请求已失效。"));
            return false;
        }
        var level=p.serverLevel();
        if (!accept || level.getGameTime()>=b.expires) {
            cancel(level,b,"已取消或过期，未移交财物。");
            return !accept;
        }
        var r=b.rule;
        if (id!=(b.sent ? r.peer() : r.actor())) return refuse(p,"请等对方签收。");
        ServerPlayer actor=participant(level,r.actor());
        ServerPlayer peer=r.peer()==0 ? null : participant(level,r.peer());
        if (!active(actor) || r.peer()!=0 && (!active(peer) || !nearby(actor,peer)))
            return refuse(p,"请双方在五格内、视线无遮挡时确认。");
        Entry e=seats.get(actor.getUUID());
        if (!b.gift()) {
            var slot=slot(e);
            if (slot==null || !slot.task.prompt(r.actor(),slot.lateClose).allows(b.action)) {
                cancel(level,b,"剧情已变化，原请求失效。");
                return false;
            }
            String error=ledger.checkProp(actor,r.actor());
            if (!error.isEmpty()) return refuse(p,error);
        }
        if (peer!=null && !b.sent && ledger.bill(r.peer())!=null) return refuse(p,"对方还有请求待处理。");
        String error=ledger.validate(b,actor,peer);
        if (!error.isEmpty()) return refuse(p,error);
        if (peer!=null && !b.sent) {
            ledger.send(b);
            notifySentOffer(level, actor, peer, b);
            return true;
        }
        if (b.gift()) ledger.commit(b,actor,peer);
        else if (!perform(actor,e,b.action,b,peer)) return false;
        notifyBill(level,b,"已办妥「"+r.title()+"」。");
        return true;
    }

    private String roleLabel(int cardId) {
        Entry e = find(cardId);
        return e == null ? "同行乘客" : e.card.job() + " " + e.player;
    }

    private boolean canJointRepair(Entry a, Entry b) {
        return !concluded && !rehearsal && !repaired && delays() > 0
                && a != null && b != null && a.card.scene() != b.card.scene()
                && (isCrew(a, b) || isCrew(b, a));
    }

    private void notifyCommissionParty(ServerLevel level, int cardId, String text) {
        long now = level.getGameTime();
        contacts.notice(cardId, text, now);
        ServerPlayer player = participant(level, cardId);
        if (player != null) {
            sync(player);
            player.sendSystemMessage(Component.literal("§6白榆委托 · §r" + text));
        }
    }

    private void notifyCommissionBoth(ServerLevel level, JourneyCommissions.Commission c,
                                      String clientText, String contractorText) {
        notifyCommissionParty(level, c.clientId, clientText);
        notifyCommissionParty(level, c.contractorId, contractorText);
    }

    private void cancelCommissionProposal(ServerLevel level, JourneyCommissions.Commission c, String reason) {
        commissions.remove(c);
        notifyCommissionBoth(level, c, reason, reason);
    }

    private void refundCommissionsForAbsent(ServerLevel level, int absentCardId) {
        for (var c : commissions.activeInvolving(absentCardId)) {
            commissions.remove(c);
            int refunded = c.escrow;
            c.escrow = 0;
            if (ledger != null && refunded > 0) {
                ledger.refundEscrow(c.clientId, refunded, c.shortTitle());
            }
            String who = roleLabel(absentCardId);
            String line = who + "缺席，委托「" + c.shortTitle() + "」已中止"
                    + (refunded > 0 ? "，托管 " + refunded + " 枚已退回委托人。" : "。");
            commissions.recordHistory(c.clientId, "中止 · " + c.shortTitle() + (refunded > 0 ? "（退 " + refunded + " 枚）" : ""));
            commissions.recordHistory(c.contractorId, "中止 · " + c.shortTitle());
            if (c.clientId != absentCardId) notifyCommissionParty(level, c.clientId, line);
            if (c.contractorId != absentCardId) notifyCommissionParty(level, c.contractorId, line);
        }
    }

    private void refundAllEscrow() {
        for (var c : commissions.allOpen()) {
            if (ledger != null && c.escrow > 0) {
                ledger.refundEscrow(c.clientId, c.escrow, c.shortTitle());
            }
            c.escrow = 0;
        }
        commissions.clear();
    }

    private void tickCommissions(ServerLevel level) {
        long now = level.getGameTime();
        for (var expired : commissions.expiredProposals(now)) {
            cancelCommissionProposal(level, expired, "委托「" + expired.shortTitle() + "」已过期（60 秒未接单）。");
        }
        List<JourneyCommissions.Commission> newlyMet = commissions.tickProgress(now, id -> participant(level, id));
        for (var c : newlyMet) {
            String msg = c.condition == JourneyCommissions.Condition.ESCORT_FOLLOW
                    ? "同行护送条件已达标（「" + c.shortTitle() + "」），可面对面验收放款。"
                    : "已会面指定对象（「" + c.shortTitle() + "」），可打卡转达或返回验收。";
            notifyCommissionBoth(level, c, msg, msg);
        }
        if (now % 20 == 0) {
            for (var c : commissions.allOpen()) {
                if (c.status == JourneyCommissions.Status.ACTIVE
                        && c.condition == JourneyCommissions.Condition.ESCORT_FOLLOW
                        && !c.conditionMet && c.escortTicks > 0) {
                    ServerPlayer client = participant(level, c.clientId);
                    ServerPlayer contractor = participant(level, c.contractorId);
                    if (client != null) sync(client);
                    if (contractor != null) sync(contractor);
                }
            }
        }
    }

    private void markSubjectMetIfApplicable(ServerLevel level, int a, int b) {
        for (var c : commissions.allOpen()) {
            if (c.status != JourneyCommissions.Status.ACTIVE || c.conditionMet
                    || c.condition != JourneyCommissions.Condition.MEET_SUBJECT) continue;
            if ((c.contractorId == a && c.subjectId == b) || (c.contractorId == b && c.subjectId == a)) {
                c.conditionMet = true;
                String msg = "受托人已与" + roleLabel(c.subjectId) + "会面，委托「" + c.shortTitle() + "」条件已达成。";
                notifyCommissionBoth(level, c, msg, msg);
            }
        }
    }

    /** Creates a face-to-face commission proposal targeting the aimed peer. */
    public boolean proposeCommission(ServerPlayer client, UUID targetUuid, int kindId, int conditionId,
                                     int subjectCardId, int reward, String rawNote) {
        if (ledger == null || !active(client)) return false;
        ServerLevel level = client.serverLevel();
        if (!(level.getPlayerByUUID(targetUuid) instanceof ServerPlayer contractor)
                || !active(contractor) || !nearby(client, contractor)) {
            return refuse(client, "请与受托对象保持在五格内、视线无遮挡。");
        }
        Entry clientEntry = seats.get(client.getUUID());
        Entry contractorEntry = seats.get(contractor.getUUID());
        int clientId = clientEntry.card.id();
        int contractorId = contractorEntry.card.id();
        if (clientId == contractorId) return refuse(client, "不能向自己发起委托。");
        if (reward < 0 || reward > 99) return refuse(client, "委托报酬须为 0 至 99 枚铜币。");
        if (commissions.countAsClient(clientId) >= JourneyCommissions.MAX_OPEN_PER_ROLE) {
            return refuse(client, "你发出的未结委托已达上限（" + JourneyCommissions.MAX_OPEN_PER_ROLE + " 项）。");
        }
        if (commissions.countAsContractor(contractorId) >= JourneyCommissions.MAX_OPEN_PER_ROLE) {
            return refuse(client, "对方承接的未结委托已达上限，请稍后再试。");
        }
        if (commissions.hasProposedBetween(clientId, contractorId)) {
            return refuse(client, "你向对方已有一份待接单的委托，请先等候或撤回。");
        }
        var kind = JourneyCommissions.Kind.byId(kindId);
        var condition = JourneyCommissions.Condition.byId(conditionId);
        int subjectId = Math.max(0, subjectCardId);
        if (condition == JourneyCommissions.Condition.MEET_SUBJECT) {
            if (subjectId <= 0 || subjectId == clientId || subjectId == contractorId || find(subjectId) == null) {
                return refuse(client, "「会面指定人」条件须指定一位在场的第三方乘客。");
            }
            if (absent.contains(subjectId)) {
                return refuse(client, "指定乘客已缺席，请改选其他对象或验收方式。");
            }
        } else if (subjectId > 0 && (subjectId == clientId || subjectId == contractorId || find(subjectId) == null)) {
            subjectId = 0;
        }
        if (reward > 0) {
            if (ledger.bill(clientId) != null) return refuse(client, "请先处理当前待签单据，再发起含托管报酬的委托。");
            String error = ledger.checkEscrow(client, clientId, reward);
            if (!error.isEmpty()) return refuse(client, error);
        }
        long now = level.getGameTime();
        String note = JourneyCommissions.sanitize(rawNote, kind.defaultNote);
        var c = new JourneyCommissions.Commission(
                UUID.randomUUID(), clientId, contractorId, subjectId, kind, condition, note,
                reward, 0, JourneyCommissions.Status.PROPOSED, now, now + JourneyCommissions.PROPOSAL_LIFETIME_TICKS);
        commissions.add(c);
        String clientLabel = roleLabel(clientId);
        String contractorLabel = roleLabel(contractorId);
        String rewardTag = reward > 0 ? "（拟托管 " + reward + " 枚）" : "（无偿相托）";
        notifyCommissionBoth(level, c,
                "已向 " + contractorLabel + " 发出「" + c.shortTitle() + "」" + rewardTag + "，等待接单（60 秒内有效）。",
                clientLabel + " 向你发起「" + c.shortTitle() + "」" + rewardTag + "，请面对对方长按 F 选择「委托」接单或婉拒。");
        return true;
    }

    /** Contractor accepts a PROPOSED commission face-to-face, atomically locking escrow from the client. */
    public boolean acceptCommission(ServerPlayer contractor, UUID targetUuid, String commissionId) {
        if (ledger == null || !active(contractor)) return false;
        ServerLevel level = contractor.serverLevel();
        var c = commissions.findById(commissionId);
        int contractorId = card(contractor.getUUID()).id();
        if (c == null || c.status != JourneyCommissions.Status.PROPOSED || c.contractorId != contractorId) {
            return refuse(contractor, "该委托单已失效或不属于你。");
        }
        if (level.getGameTime() >= c.expiresAt) {
            cancelCommissionProposal(level, c, "委托「" + c.shortTitle() + "」已过期。");
            return false;
        }
        ServerPlayer client = participant(level, c.clientId);
        if (!active(client) || (targetUuid != null && !targetUuid.equals(Util.NIL_UUID) && !client.getUUID().equals(targetUuid))
                || !nearby(contractor, client)) {
            return refuse(contractor, "请与委托人保持在五格内、视线无遮挡时接单。");
        }
        if (c.reward > 0) {
            if (ledger.bill(c.clientId) != null) {
                return refuse(contractor, "委托人另有待签单据未处理，暂无法冻结托管报酬。");
            }
            String err = ledger.checkEscrow(client, c.clientId, c.reward);
            if (!err.isEmpty()) {
                cancelCommissionProposal(level, c, "委托人余额或钱袋不满足托管条件，委托已取消。");
                return false;
            }
            ledger.lockEscrow(c.clientId, c.reward, roleLabel(contractorId) + " · " + c.shortTitle());
            c.escrow = c.reward;
        }
        c.status = JourneyCommissions.Status.ACTIVE;
        c.expiresAt = 0L;
        String rewardTag = c.escrow > 0 ? "，报酬 " + c.escrow + " 枚已进入托管" : "";
        notifyCommissionBoth(level, c,
                roleLabel(contractorId) + " 已接下「" + c.shortTitle() + "」" + rewardTag + "。",
                "已接下 " + roleLabel(c.clientId) + " 的「" + c.shortTitle() + "」" + rewardTag + "。履约后请返回面对面验收。");
        return true;
    }

    /** Contractor declines a PROPOSED commission. */
    public boolean declineCommission(ServerPlayer contractor, String commissionId) {
        if (!active(contractor)) return false;
        ServerLevel level = contractor.serverLevel();
        var c = commissions.findById(commissionId);
        int contractorId = card(contractor.getUUID()).id();
        if (c == null || c.status != JourneyCommissions.Status.PROPOSED || c.contractorId != contractorId) {
            return refuse(contractor, "该委托单已失效。");
        }
        commissions.remove(c);
        notifyCommissionBoth(level, c,
                roleLabel(contractorId) + " 婉拒了委托「" + c.shortTitle() + "」。",
                "已婉拒委托「" + c.shortTitle() + "」。");
        return true;
    }

    /** Client cancels a PROPOSED commission, or an ACTIVE commission before condition is met (or if contractor is absent). */
    public boolean cancelCommission(ServerPlayer client, String commissionId) {
        if (!active(client)) return false;
        ServerLevel level = client.serverLevel();
        var c = commissions.findById(commissionId);
        int clientId = card(client.getUUID()).id();
        if (c == null || c.clientId != clientId) {
            return refuse(client, "该委托单不存在或你不是委托人。");
        }
        if (c.status == JourneyCommissions.Status.PROPOSED) {
            commissions.remove(c);
            notifyCommissionBoth(level, c,
                    "已撤回委托「" + c.shortTitle() + "」。",
                    roleLabel(clientId) + " 撤回了委托「" + c.shortTitle() + "」。");
            return true;
        }
        if (c.status == JourneyCommissions.Status.SUBMITTED && !absent.contains(c.contractorId)) {
            return refuse(client, "受托人已提交履约，请面对面验收放款或退回整改。");
        }
        if (c.status == JourneyCommissions.Status.ACTIVE && c.conditionMet
                && c.condition != JourneyCommissions.Condition.VERIFY
                && c.condition != JourneyCommissions.Condition.REPAIR_PACT
                && !absent.contains(c.contractorId)) {
            return refuse(client, "受托人已达成履约条件，请面对面验收放款或与对方协商放弃。");
        }
        commissions.remove(c);
        int refunded = c.escrow;
        c.escrow = 0;
        if (ledger != null && refunded > 0) {
            ledger.refundEscrow(clientId, refunded, c.shortTitle());
        }
        String suffix = refunded > 0 ? "，托管 " + refunded + " 枚已退回。" : "。";
        commissions.recordHistory(c.clientId, "撤单 · " + c.shortTitle() + (refunded > 0 ? "（退 " + refunded + " 枚）" : ""));
        commissions.recordHistory(c.contractorId, "撤单 · " + c.shortTitle());
        notifyCommissionBoth(level, c,
                "已撤回委托「" + c.shortTitle() + "」" + suffix,
                roleLabel(clientId) + " 撤销了委托「" + c.shortTitle() + "」" + suffix);
        return true;
    }

    /** Contractor checks in face-to-face with the designated third-party subject (delivering relay message if applicable). */
    public boolean checkInCommissionSubject(ServerPlayer contractor, UUID subjectUuid, String commissionId) {
        if (!active(contractor)) return false;
        ServerLevel level = contractor.serverLevel();
        var c = commissions.findById(commissionId);
        int contractorId = card(contractor.getUUID()).id();
        if (c == null || c.status != JourneyCommissions.Status.ACTIVE || c.contractorId != contractorId
                || c.condition != JourneyCommissions.Condition.MEET_SUBJECT || c.subjectId <= 0) {
            return refuse(contractor, "该委托无需向第三方打卡，或已提交验收。");
        }
        ServerPlayer subject = participant(level, c.subjectId);
        if (!active(subject) || !subject.getUUID().equals(subjectUuid) || !nearby(contractor, subject)) {
            return refuse(contractor, "请靠近指定对象五格内、视线无遮挡时打卡。");
        }
        c.conditionMet = true;
        c.relayedToSubject = true;
        c.status = JourneyCommissions.Status.SUBMITTED;
        String subjectLabel = roleLabel(c.subjectId);
        c.proofNote = "已与" + subjectLabel + (c.kind == JourneyCommissions.Kind.RELAY ? "当面转达口信" : "当面交接打卡");
        String relayMsg = roleLabel(contractorId) + " 受 " + roleLabel(c.clientId) + " 所托（" + c.kind.label + "）：「" + c.note + "」";
        notifyCommissionParty(level, c.subjectId, relayMsg);
        notifyCommissionBoth(level, c,
                roleLabel(contractorId) + " 已向 " + subjectLabel + " 打卡履约（「" + c.shortTitle() + "」），请面对面长按 F 验收放款。",
                "已向 " + subjectLabel + " 完成打卡并提交履约，请返回找 " + roleLabel(c.clientId) + " 验收。");
        return true;
    }

    /** Contractor submits an ACTIVE commission for client verification. */
    public boolean submitCommission(ServerPlayer contractor, String commissionId, String proofNote) {
        if (!active(contractor)) return false;
        ServerLevel level = contractor.serverLevel();
        var c = commissions.findById(commissionId);
        int contractorId = card(contractor.getUUID()).id();
        if (c == null || c.status != JourneyCommissions.Status.ACTIVE || c.contractorId != contractorId) {
            return refuse(contractor, "该委托当前不可提交履约。");
        }
        if (c.condition == JourneyCommissions.Condition.MEET_SUBJECT && !c.conditionMet) {
            return refuse(contractor, "尚未会面指定对象（" + roleLabel(c.subjectId) + "），请先靠近并打卡。");
        }
        c.status = JourneyCommissions.Status.SUBMITTED;
        c.proofNote = JourneyCommissions.sanitize(proofNote, c.conditionMet ? "已完成委托条件，请验收" : "已完成事项，请面对面验收");
        notifyCommissionBoth(level, c,
                roleLabel(contractorId) + " 提交了「" + c.shortTitle() + "」履约申请，请面对对方长按 F 选择「委托」验收放款。",
                "已提交「" + c.shortTitle() + "」履约申请，请面对 " + roleLabel(c.clientId) + " 等待验收。");
        return true;
    }

    /** Client verifies face-to-face and releases escrowed reward to contractor (triggering joint repair if eligible). */
    public boolean approveCommission(ServerPlayer client, UUID contractorUuid, String commissionId) {
        if (ledger == null || !active(client)) return false;
        ServerLevel level = client.serverLevel();
        var c = commissions.findById(commissionId);
        int clientId = card(client.getUUID()).id();
        if (c == null || (c.status != JourneyCommissions.Status.ACTIVE && c.status != JourneyCommissions.Status.SUBMITTED)
                || c.clientId != clientId) {
            return refuse(client, "该委托当前不可验收。");
        }
        ServerPlayer contractor = participant(level, c.contractorId);
        if (!active(contractor) || (contractorUuid != null && !contractorUuid.equals(Util.NIL_UUID)
                && !contractor.getUUID().equals(contractorUuid)) || !nearby(client, contractor)) {
            return refuse(client, "请与受托人保持在五格内、视线无遮挡时面对面验收。");
        }
        commissions.remove(c);
        int paid = c.escrow;
        c.escrow = 0;
        ledger.releaseEscrow(clientId, c.contractorId, paid,
                roleLabel(c.contractorId) + " · " + c.shortTitle(),
                roleLabel(clientId) + " · " + c.shortTitle());
        boolean didRepair = false;
        if (c.condition == JourneyCommissions.Condition.REPAIR_PACT
                && canJointRepair(seats.get(client.getUUID()), seats.get(contractor.getUUID()))) {
            repaired = true;
            didRepair = true;
            announce(level, "抢修担保委托验收完成，追回一格误点。已作出的选择保留。");
        }
        String payText = paid > 0 ? "（托管放款 " + paid + " 枚）" : "（无偿结案）";
        String repairText = didRepair ? "，并已联动抢修追回一格误点" : "";
        commissions.recordHistory(clientId, "✓ 已验收 · " + roleLabel(c.contractorId) + " · " + c.shortTitle() + payText);
        commissions.recordHistory(c.contractorId, "✓ 已结案 · " + roleLabel(clientId) + " · " + c.shortTitle() + payText);
        notifyCommissionBoth(level, c,
                "已验收「" + c.shortTitle() + "」" + payText + repairText + "。",
                roleLabel(clientId) + " 已验收「" + c.shortTitle() + "」" + payText + repairText + "。");
        return true;
    }

    /** Client returns a SUBMITTED commission to ACTIVE for revision without releasing escrow. */
    public boolean returnCommission(ServerPlayer client, String commissionId) {
        if (!active(client)) return false;
        ServerLevel level = client.serverLevel();
        var c = commissions.findById(commissionId);
        int clientId = card(client.getUUID()).id();
        if (c == null || c.status != JourneyCommissions.Status.SUBMITTED || c.clientId != clientId) {
            return refuse(client, "该委托当前不可退回。");
        }
        c.status = JourneyCommissions.Status.ACTIVE;
        notifyCommissionBoth(level, c,
                "已将「" + c.shortTitle() + "」退回受托人继续履约，托管报酬维持冻结。",
                roleLabel(clientId) + " 将「" + c.shortTitle() + "」退回整改，完成后可重新提交验收或放弃。");
        return true;
    }

    /** Contractor abandons an ACTIVE or SUBMITTED commission, refunding 100% of escrowed coins to the client. */
    public boolean abandonCommission(ServerPlayer contractor, String commissionId) {
        if (!active(contractor)) return false;
        ServerLevel level = contractor.serverLevel();
        var c = commissions.findById(commissionId);
        int contractorId = card(contractor.getUUID()).id();
        if (c == null || c.status == JourneyCommissions.Status.PROPOSED || c.contractorId != contractorId) {
            return refuse(contractor, "该委托当前不可放弃。");
        }
        commissions.remove(c);
        int refunded = c.escrow;
        c.escrow = 0;
        if (ledger != null && refunded > 0) {
            ledger.refundEscrow(c.clientId, refunded, c.shortTitle());
        }
        String refundText = refunded > 0 ? "，托管 " + refunded + " 枚已退回委托人。" : "。";
        commissions.recordHistory(c.clientId, "受托放弃 · " + c.shortTitle() + (refunded > 0 ? "（退 " + refunded + " 枚）" : ""));
        commissions.recordHistory(contractorId, "已放弃 · " + c.shortTitle());
        notifyCommissionBoth(level, c,
                roleLabel(contractorId) + " 放弃了委托「" + c.shortTitle() + "」" + refundText,
                "已放弃委托「" + c.shortTitle() + "」" + refundText);
        return true;
    }

    public record GiftOutcome(boolean success, String message) {}

    /**
     * Initiates and immediately dispatches one of the 36 pure player-to-player story item handoffs
     * directly from the face-to-face Hold-F interaction menu.
     */
    public GiftOutcome initiateStoryGift(ServerPlayer actor, ServerPlayer target, String actionKey) {
        if (ledger == null || !active(actor) || !active(target)) {
            return new GiftOutcome(false, "当前对局无法办理剧情交物。");
        }
        if (GameFunctions.isPlayerDowned(actor) || GameFunctions.isPlayerDowned(target) || !nearby(actor, target)) {
            return new GiftOutcome(false, "请双方在五格内、视线无遮挡时面对面办理。");
        }
        Entry actorEntry = seats.get(actor.getUUID());
        Entry targetEntry = seats.get(target.getUUID());
        int actorId = actorEntry.card.id();
        int targetId = targetEntry.card.id();
        var slot = slot(actorEntry);
        if (slot == null || !slot.task.prompt(actorId, slot.lateClose).allows(actionKey)) {
            return new GiftOutcome(false, "该剧情交物当前不可用，请核对行动进度。");
        }
        var rule = JourneyLedger.rule(actionKey);
        if (rule == null || !rule.pureGift() || rule.actor() != actorId || rule.peer() != targetId) {
            return new GiftOutcome(false, "该交物对象或规则不匹配。");
        }
        if (offline.containsKey(targetId)) {
            return new GiftOutcome(false, "对方暂时离线，交物尚未发起。");
        }
        if (ledger.bill(actorId) != null) {
            return new GiftOutcome(false, "请先处理你当前的待签请求。");
        }
        if (ledger.bill(targetId) != null) {
            return new GiftOutcome(false, "对方还有待签请求未处理，请稍候。");
        }
        String propError = ledger.checkProp(actor, actorId);
        if (!propError.isEmpty()) {
            refuse(actor, propError);
            return new GiftOutcome(false, propError);
        }
        var bill = new JourneyLedger.Bill(rule, actionKey, actor.level().getGameTime());
        String error = ledger.validate(bill, actor, target);
        if (!error.isEmpty()) {
            refuse(actor, error);
            return new GiftOutcome(false, error);
        }
        ledger.preview(bill);
        ledger.send(bill);
        notifyBill(actor.serverLevel(), bill, "「" + rule.title() + "」待签：对准对方长按 [F] 赠送或按 [G] 签收。");
        return new GiftOutcome(true, "已发起「" + rule.title() + "」，等候对方签收。");
    }

    /**
     * Confirms or cancels a pure player-to-player story gift bill face-to-face from the Hold-F menu.
     */
    public GiftOutcome respondStoryGift(ServerPlayer player, ServerPlayer target, String token, boolean accept) {
        if (ledger == null || !active(player)) {
            return new GiftOutcome(false, "当前对局无法办理剧情交物。");
        }
        int id = card(player.getUUID()).id();
        var bill = ledger.bill(id);
        if (bill == null || !bill.id.toString().equals(token) || !bill.rule.pureGift()) {
            return new GiftOutcome(false, "交物请求已失效或已处理。");
        }
        int expectedOther = bill.rule.actor() == id ? bill.rule.peer() : bill.rule.actor();
        Card targetCard = card(target.getUUID());
        if (targetCard == null || targetCard.id() != expectedOther) {
            return new GiftOutcome(false, "请对准本次交物的对应乘客操作。");
        }
        String title = bill.rule.title();
        boolean wasSender = bill.rule.actor() == id;
        boolean wasPreview = !bill.sent;
        if (!accept) {
            boolean ok = trade(player, token, false);
            return ok
                    ? new GiftOutcome(true, wasSender ? "已撤回「" + title + "」。" : "已婉拒「" + title + "」。")
                    : new GiftOutcome(false, "交物请求已失效。");
        }
        if (GameFunctions.isPlayerDowned(player) || GameFunctions.isPlayerDowned(target)) {
            return new GiftOutcome(false, "倒地状态下无法办理交物。");
        }
        boolean ok = trade(player, token, true);
        if (!ok) {
            String reason = ledger.warning(id);
            return new GiftOutcome(false, reason.isEmpty() ? "交物未能完成，请检查距离与快捷栏空位。" : reason);
        }
        if (!wasPreview) {
            player.serverLevel().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                    net.minecraft.sounds.SoundEvents.ITEM_PICKUP, net.minecraft.sounds.SoundSource.PLAYERS, 0.55f, 1.15f);
            target.serverLevel().playSound(null, target.getX(), target.getEyeY(), target.getZ(),
                    net.minecraft.sounds.SoundEvents.ITEM_PICKUP, net.minecraft.sounds.SoundSource.PLAYERS, 0.55f, 1.15f);
        }
        return new GiftOutcome(true, wasPreview ? "已送交「" + title + "」，等候对方签收。" : "已办妥「" + title + "」。");
    }

    public record PresentedDocument(
            String categoryTag,
            String title,
            String subtitle,
            List<String> lines,
            String verificationLine,
            net.minecraft.world.item.ItemStack icon
    ) {}

    /** Returns the public occupation nameplate ("职业 · 角色名") if the player is an active Baiyu participant. */
    public String publicBadge(ServerPlayer target) {
        if (target == null || concluded) return "";
        GameState game = target.level().getData(ModAttachments.GAME_STATE);
        if (!game.isRunning() || game.getGameMode() != ModGameModes.BAIYU) return "";
        Entry entry = seats.get(target.getUUID());
        return entry == null ? "" : entry.card.job() + " · " + entry.card.name();
    }

    /** Builds the public passenger calling card for face-to-face presentation (never exposes private goals or relations). */
    public PresentedDocument buildCardPresentation(ServerPlayer presenter) {
        if (!active(presenter)) return null;
        Entry entry = seats.get(presenter.getUUID());
        if (entry == null) return null;
        Card c = entry.card;
        Chapter ch = book();
        String title = c.job() + " · " + c.name() + " 的名片";
        String subtitle = c.room() + " 号房  ·  #" + c.action() + "  ·  旅客 " + entry.player;
        List<String> lines = List.of(
                "车次：" + ch.code() + " · " + ch.title() + "（" + ch.date() + " · " + ch.route() + "）",
                "公开身份：" + c.room() + " 号房 · " + c.job() + " " + c.name(),
                "协作专长：#" + c.action() + " — " + BOOK.actions().getOrDefault(c.action(), ""),
                "当面自述：“" + c.opening() + "”"
        );
        return new PresentedDocument(
                "乘客名片",
                title,
                subtitle,
                lines,
                "✓ 本趟列车旅客名册核验 · 仅当面展示",
                net.minecraft.world.item.ItemStack.EMPTY
        );
    }

    /** Checks whether a story prop stack in inventory is still genuinely backed by the current trip ledger. */
    public boolean isValidStoryPropFor(ServerPlayer presenter, net.minecraft.world.item.ItemStack stack) {
        if (ledger == null || !active(presenter) || stack == null || stack.isEmpty()
                || !stack.is(com.mike5321.appletrain.registry.ModItems.STORY_PROP.get())) {
            return false;
        }
        Entry actorEntry = seats.get(presenter.getUUID());
        if (actorEntry == null) return false;
        var custom = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (custom == null) return false;
        CompoundTag tag = custom.copyTag();
        if (!tag.hasUUID("trip") || !ledger.tripId().equals(tag.getUUID("trip"))) return false;
        int ownerId = actorEntry.card.id();
        int source = tag.getInt("source");
        return tag.getInt("owner") == ownerId
                && tag.getInt("generation") == ledger.generation(ownerId)
                && source >= 1 && source <= 40
                && ledger.holds(ownerId, source, 1);
    }

    /**
     * Verifies a story prop against the authoritative server ledger and builds a face-to-face
     * presentation view without transferring ownership or exposing private ledger tokens.
     */
    public PresentedDocument verifyAndBuildPropPresentation(ServerPlayer presenter, ServerPlayer audience,
                                                            net.minecraft.world.item.ItemStack stack) {
        if (!isValidStoryPropFor(presenter, stack)) {
            return null;
        }
        Entry actorEntry = seats.get(presenter.getUUID());
        Entry audienceEntry = audience == null ? null : seats.get(audience.getUUID());
        Card actorCard = actorEntry.card;
        CompoundTag tag = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag();
        int source = tag.getInt("source");
        int count = ledger.lotCount(actorCard.id(), source);
        var good = ledger.good(source);
        if (good == null || count <= 0) return null;

        Chapter ch = book();
        Card originCard = ch.card(source);
        var proofRules = ledger.proofRulesUsing(chapter, source);
        List<String> relevantProofTitles = new ArrayList<>();
        for (var r : proofRules) {
            boolean matchesSceneOrPeer = audienceEntry == null
                    || audienceEntry.card.scene() == ch.card(r.actor()).scene()
                    || audienceEntry.card.id() == r.actor()
                    || audienceEntry.card.id() == r.peer();
            if (matchesSceneOrPeer && !relevantProofTitles.contains(r.title())) {
                relevantProofTitles.add(r.title());
            }
        }
        if (relevantProofTitles.isEmpty() && !proofRules.isEmpty()) {
            for (var r : proofRules) {
                if (!relevantProofTitles.contains(r.title())) {
                    relevantProofTitles.add(r.title());
                }
            }
        }

        boolean sameCase = audienceEntry != null && audienceEntry.card.scene() == actorCard.scene();
        String categoryTag = !relevantProofTitles.isEmpty() ? "剧情证明物"
                : source != actorCard.id() ? "流转凭证"
                : sameCase ? "同案证物"
                : "职业道具";
        String title = count > 1 ? good.name() + " ×" + count : good.name();
        String subtitle = "持有人：" + actorCard.job() + " " + actorCard.name() + "（" + actorEntry.player + "）";

        List<String> lines = new ArrayList<>(4);
        lines.add("核验物件：「" + good.name() + "」×" + count);
        if (source == actorCard.id()) {
            lines.add("持有登记：" + actorCard.job() + " · " + actorCard.name() + " 本人随身物件");
        } else {
            lines.add("流转登记：原属 " + originCard.job() + " · " + originCard.name() + "，现由 " + actorCard.job() + " 合法持有");
        }
        if (!relevantProofTitles.isEmpty()) {
            lines.add("凭据效力：✓ 可作为「" + String.join(" / ", relevantProofTitles) + "」在场持有证明");
        } else if (sameCase) {
            lines.add("同案关联：✓ 与《" + ch.scenes().get(actorCard.scene() - 1) + "》相关的在场实物");
        }
        lines.add("所有权说明：仅当面展示核验，不发生交割，物件仍留存于持有人行囊。");

        var icon = new net.minecraft.world.item.ItemStack(com.mike5321.appletrain.registry.ModItems.STORY_PROP.get(),
                Math.min(count, 64));
        icon.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                Component.literal(good.name()).withColor(0xF5CC84));
        icon.set(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA,
                new net.minecraft.world.item.component.CustomModelData(good.model()));

        return new PresentedDocument(
                categoryTag,
                title,
                subtitle,
                List.copyOf(lines),
                "✓ 白榆账本在场核验真品 · 离开 5 格或遮挡视线立即收回",
                icon
        );
    }

    private boolean needsWitness(Entry e) {
        return hasTask(e) && slot(e).task instanceof ScriptedCase script && script.needsWitness(e.card.id());
    }

    private void attest(ServerPlayer p, Entry e) {
        var slot = slot(e);
        var before = caseViews(slot);
        if (((ScriptedCase)slot.task).witness(e.card.id())) syncCase(p,slot,before);
    }

    /**
     * Initiates or completes a face-to-face witness (same-case meeting, old friend, extra external witness)
     * or cross-case joint repair from the Hold-F interaction menu.
     */
    public GiftOutcome initiateFaceToFaceWitness(ServerPlayer actor, ServerPlayer target, boolean repair) {
        if (!active(actor) || !active(target)) {
            return new GiftOutcome(false, "当前对局无法发起见证。");
        }
        if (GameFunctions.isPlayerDowned(actor) || GameFunctions.isPlayerDowned(target)) {
            return new GiftOutcome(false, "倒地状态下无法进行见证或抢修。");
        }
        String msg = meet(actor, target, repair);
        boolean ok = msg.startsWith("已邀请 ")
                || msg.startsWith("已共同抢修")
                || msg.startsWith("会面已记录")
                || msg.startsWith("案外见证已记录")
                || msg.startsWith("已互相见证");
        return new GiftOutcome(ok, msg);
    }

    /**
     * Confirms, declines, or withdraws a pending face-to-face witness / extra-witness / joint-repair
     * invitation from the Hold-F interaction menu.
     */
    public GiftOutcome respondFaceToFaceWitness(ServerPlayer actor, ServerPlayer target, String token, boolean accept) {
        if (!active(actor)) {
            return new GiftOutcome(false, "当前无法回应见证邀请。");
        }
        int id = card(actor.getUUID()).id();
        long now = actor.level().getGameTime();
        var invite = contacts.byToken(id, token, now);
        if (invite == null || invite.kind() == Kind.FIND) {
            return new GiftOutcome(false, "该见证邀请已失效或已处理。");
        }
        if (accept) {
            if (target == null || !active(target) || GameFunctions.isPlayerDowned(actor) || GameFunctions.isPlayerDowned(target)) {
                return new GiftOutcome(false, "请与对方保持在场且未倒地时面对面确认。");
            }
            Card targetCard = card(target.getUUID());
            if (targetCard == null || targetCard.id() != invite.from()) {
                return new GiftOutcome(false, "请对准发出邀请的乘客面对面确认。");
            }
        }
        String msg = respond(actor, token, accept);
        boolean ok = accept
                ? (msg.startsWith("已共同抢修")
                        || msg.startsWith("会面已记录")
                        || msg.startsWith("案外见证已记录")
                        || msg.startsWith("已互相见证"))
                : (msg.contains("已撤回") || msg.contains("已婉拒"));
        return new GiftOutcome(ok, msg);
    }

    public String meet(ServerPlayer p, ServerPlayer other, boolean repair) {
        return meet(p,other,repair,null);
    }

    private String meet(ServerPlayer p, ServerPlayer other, boolean repair, JourneyContacts.Invite expected) {
        if (!active(p) || !active(other) || p==other || p.level()!=other.level()
                || p.distanceToSqr(other)>25 || !p.hasLineOfSight(other)) return "请与同趟乘客在五格内面对面确认。";
        UUID a=p.getUUID(), b=other.getUUID();
        Entry left=seats.get(a), right=seats.get(b);
        if (repair) {
            if (repaired || delays()==0) return "当前无需抢修，或本局已经抢修过。";
            if (left.card.scene()==right.card.scene() ||
                    !(isCrew(left,right) || isCrew(right,left))) return "需由不同事件的抢修者和担保人共同确认。";
        } else if (!substitute && !lostFriend(left) && !lostFriend(right) && left.card.scene()!=right.card.scene() && !needsWitness(left) && !needsWitness(right)
                && contact(left)!=right && contact(right)!=left) {
            return "请先和同一事件的人或故交交谈。最后三成时间可以转托。";
        }
        long now=p.level().getGameTime();
        boolean attestation = !repair && left.card.scene()!=right.card.scene() && (needsWitness(left) || needsWitness(right));
        Kind kind=repair ? Kind.REPAIR : attestation ? Kind.EXTRA : Kind.MEET;
        int from=left.card.id(), to=right.card.id();
        var mutual=contacts.incoming(to,from,kind,now);
        if (expected!=null && mutual!=expected) {
            contacts.close(expected,"见证用途已变化，请重新邀请。",now);
            flush(p.serverLevel());
            return "见证用途已变化，请重新邀请。";
        }
        if (mutual==null) {
            String error=contacts.invite(from,to,kind,now);
            if (!error.isEmpty()) {
                contacts.notice(from,error,now);
                flush(p.serverLevel());
                return error;
            }
            flush(p.serverLevel());
            String action=repair?"联手抢修":attestation ? "提供案外见证（不计故交）" : "互相见证";
            other.sendSystemMessage(Component.literal("§6"+left.player+" 邀你"+action+"，请 30 秒内对准对方长按 [F] 选「见证」（或按 [G] 进「提醒」）确认。"));
            return "已邀请 "+right.player+"，请对方在 30 秒内回应。";
        }
        contacts.remove(mutual);
        String result=completeMeeting(p,other,left,right,a,b,repair,attestation);
        contacts.notice(from,result,now);
        contacts.notice(to,result,now);
        flush(p.serverLevel());
        return result;
    }

    private String completeMeeting(ServerPlayer p, ServerPlayer other, Entry left, Entry right,
                                   UUID a, UUID b, boolean repair, boolean attestation) {
        markSubjectMetIfApplicable(p.serverLevel(), left.card.id(), right.card.id());
        if (repair) {
            repaired=true;
            announce(p.serverLevel(),"抢修完成，追回一格误点。已作出的选择保留。");
            return "已共同抢修。";
        }
        if (hasTask(left) && slot(left) == slot(right)) {
            var slot = slot(left);
            var before = caseViews(slot);
            if (ledger != null && slot.task instanceof ReunionCase) {
                for (var who : List.of(p,other)) {
                    int id=card(who.getUUID()).id();
                    if (id==3 && !ledger.opened(id)) {
                        String error=ledger.checkProp(who,id);
                        if (!error.isEmpty()) {
                            who.sendSystemMessage(Component.literal(error));
                            return "领队须先手持通行章办理陪同。";
                        }
                    }
                }
            }
            boolean changed = slot.task.meet(left.card.id(), right.card.id());
            if (changed && ledger!=null && slot.task instanceof ReunionCase && (left.card.id()==3 || right.card.id()==3))
                ledger.open(3);
            if (changed) syncCase(p,slot,before);
            String result = changed ? "会面已记录，请查看行动页的下一步。" : "未推进。请先提交行动，再核对约见对象和步骤。";
            other.sendSystemMessage(Component.literal(result));
            return result;
        }
        if (attestation) {
            if (needsWitness(left)) attest(p,left);
            if (needsWitness(right)) attest(other,right);
            String result = "案外见证已记录，不占故交名额。";
            other.sendSystemMessage(Component.literal(result));
            return result;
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
        if (hasTask(self)) {
            // No witness or late substitute can sign a personal decision.
            if (self.secondary == null && self.card.scene() != other.card.scene()
                    && (contact(self) == other || substitute || lostFriend(self))) self.secondary = partner;
            return;
        }
        if (self.primary==null && self.card.scene()==other.card.scene()) self.primary=partner;
        else if (self.secondary==null && contact(self)==other) self.secondary=partner;
        else if (substitute || lostFriend(self)) {
            if (self.primary==null) self.primary=partner;
            else if (self.secondary==null) self.secondary=partner;
        }
    }

    public void finish(ServerLevel level) {
        if (concluded || seats.isEmpty()) return;
        if (restoreTicks>0) setTrainSpeed(level, priorSpeed);
        restoreTicks=0;
        voting=false;
        contacts.clear();
        offline.clear();
        absent.clear();
        concluded=true;
        refundAllEscrow();
        if (ledger!=null) ledger.close();
        var game=level.getData(ModAttachments.GAME_STATE);
        for (ServerPlayer p : level.players()) {
            if (!seats.containsKey(p.getUUID())) continue;
            sync(p);
            var result=view(p.getUUID());
            game.boarding().recordPersonalResult(p.getUUID(), result.getBoolean("success"), !GameFunctions.isPlayerEliminated(p));
            p.sendSystemMessage(Component.literal("§6"+result.getString("end")+"  §r"+result.getString("result")));
            if (result.contains("case")) {
                var story = result.getCompound("case");
                p.sendSystemMessage(Component.literal("职业行动 · " + (result.getBoolean("personal")
                        ? story.getString("outcome") : "心愿尚未完成") + "　" + story.getString("status")));
            }
        }
    }

    @Override public @NotNull CompoundTag serializeNBT(@NotNull HolderLookup.Provider provider) {
        CompoundTag t=new CompoundTag();
        if (ledger!=null) t.put("ledger",ledger.save());
        t.put("commissions", commissions.save());
        t.putBoolean("rehearsal", rehearsal);
        t.putBoolean("practice", practice);
        if (requested != null) t.putString("trial",requested.code());
        t.putInt("trialDeadline",trialDeadline);
        var saved = new CompoundTag();
        cases.forEach((scene,slot) -> {
            var data = slot.task.save();
            data.putBoolean("lateClose",slot.lateClose);
            data.putInt("waitingSince",slot.waitingSince);
            saved.put(Integer.toString(scene),data);
        });
        t.put("cases",saved);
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
        resetHost();
        seats.clear();
        contacts.clear();
        commissions.clear();
        offline.clear();
        absent.clear();
        cases.clear();
        checkPresence = true;
        rehearsal = t.getBoolean("rehearsal");
        practice = t.getBoolean("practice");
        practiceRequested = false;
        requested = Rehearsal.parse(t.getString("trial"));
        if (t.getBoolean("rehearsalRequested")) requested = new Rehearsal(0,1);
        trialPoll = 0;
        trialDeadline = t.getInt("trialDeadline");
        chapter=Math.floorMod(t.getInt("chapter"),3);
        ledger = t.contains("ledger") ? JourneyLedger.restore(book(),t.getCompound("ledger")) : null;
        if (t.contains("commissions", Tag.TAG_COMPOUND)) commissions.restore(t.getCompound("commissions"));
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
        CompoundTag saved = t.getCompound("cases");
        // Round trips from 0.2/0.3 keep the original rules until the next deal.
        if (t.contains("reunion",Tag.TAG_COMPOUND)) {
            var slot = new CaseSlot(ReunionCase.restore(t.getCompound("reunion")), t.getInt("waitingSince"));
            slot.lateClose = t.getBoolean("lateClose");
            cases.put(1,slot);
        } else if (!saved.isEmpty()) {
            makeCases();
            cases.keySet().removeIf(scene -> !saved.contains(scene.toString()));
            cases.replaceAll((scene,slot) -> {
                var data = saved.getCompound(scene.toString());
                if (slot.task instanceof ScriptedCase script) script.restore(data);
                else slot = new CaseSlot(ReunionCase.restore(data),duration);
                slot.waitingSince = data.getInt("waitingSince");
                slot.lateClose = data.getBoolean("lateClose");
                return slot;
            });
        }
    }
}
