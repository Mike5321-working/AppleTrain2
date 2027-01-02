package com.mike5321.appletrain.game.story;

import com.google.gson.Gson;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemLore;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** One server-owned account per dealt card. A lot is identified by its originating card.
 * Only the ledger changes ownership. A copied, lost or old stack is never a source of credit.
 */
final class JourneyLedger {
    record Good(String name, int model, int count) {}
    // Signed from the actor's perspective. Positive items/cash go to the peer, negative come back.
    // Peer zero means delivery to an institution. Fee/share are paid to it by actor/peer respectively.
    record Rule(int actor, int peer, int items, int cash, int fee, int share, String title, int proof) {
        int cost() { return cash + fee; }
        int otherCost() { return share - cash; }
        int origin() { return items > 0 ? actor : peer; }
        boolean isP2pTrade() { return peer != 0 && (cash != 0 || fee != 0 || share != 0); }
        boolean pureGift() { return peer != 0 && items != 0 && cash == 0 && fee == 0 && share == 0; }
        String giftKind() {
            if (items < 0) {
                if (title.contains("借")) return "borrow";
                if (title.contains("退回") || title.contains("接回") || title.contains("归还")) return "return";
                return "receive";
            }
            if (title.contains("归还") || title.contains("退回")) return "return";
            if (title.contains("赠") || title.contains("颁")) return "give";
            return "deliver";
        }
    }
    private record Catalog(Map<String,Good> goods, Map<String,Rule> rules) {}
    private static final Catalog CATALOG = read();

    private static Catalog read() {
        try (var in = JourneyLedger.class.getResourceAsStream("/data/appletrain/story/cargo.json");
             var reader = new InputStreamReader(Objects.requireNonNull(in), StandardCharsets.UTF_8)) {
            var catalog = new Gson().fromJson(reader,Catalog.class);
            for (var ch : StoryBook.BOOK.chapters()) for (var c : ch.cards()) {
                var good = catalog.goods.get(number(ch,c.id()));
                if (good == null || good.count < 1 || good.count > 10 || good.model < 1)
                    throw new IllegalStateException("Bad cargo " + c.job());
            }
            catalog.rules.forEach((key,r) -> {
                var ch = StoryBook.BOOK.chapters().get(key.equals("print") ? 0 : key.charAt(0)-'A');
                int scene = ch.card(r.actor).scene();
                if (r.peer == r.actor || r.peer == 0 && (r.cash != 0 || r.share != 0 || r.items < 0)
                        || r.peer != 0 && ch.card(r.peer).scene() != scene
                        || r.proof != 0 && ch.card(r.proof).scene() != scene
                        || r.items != 0 && Math.abs(r.items) > catalog.goods.get(number(ch,r.origin())).count)
                    throw new IllegalStateException("Bad exchange "+key);
            });
            return catalog;
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot load journey goods",ex);
        }
    }
    private static String number(StoryBook.Chapter ch,int id) {
        return ch.code() + (id < 10 ? "0" : "") + id;
    }

    private final StoryBook.Chapter chapter;
    private final Map<Integer,Account> accounts = new HashMap<>();
    private final Map<Integer,Bill> bills = new HashMap<>();
    private UUID trip = UUID.randomUUID();

    JourneyLedger(StoryBook.Chapter chapter) { this.chapter = chapter; }
    Good good(int id) { return CATALOG.goods.get(number(chapter,id)); }
    private String job(int id) { return chapter.card(id).job(); }
    static Rule rule(String key) { return CATALOG.rules.get(key); }
    static int pureGiftRuleCount() {
        return (int) CATALOG.rules.values().stream().filter(Rule::pureGift).count();
    }
    private static final class Account {
        int coins = 12;
        int generation;
        boolean opened;
        String warning="";
        long warnUntil;
        final Map<Integer,Integer> lots = new TreeMap<>();
        final Deque<String> history = new ArrayDeque<>();
        void post(String line) {
            history.addFirst(line);
            if (history.size() > 12) history.removeLast();
        }
    }
    void deal(int id, ServerPlayer p) {
        var a = new Account();
        accounts.put(id,a);
        a.lots.put(id,good(id).count);
        reissue(p,id);
    }
    static boolean bound(ItemStack stack) {
        return stack.is(ModItems.STORY_PROP.get()) || stack.is(ModItems.STORY_PURSE.get());
    }

    private ItemStack token(int owner, int origin, int count) {
        boolean purse = origin == 0;
        var item = new ItemStack(purse ? ModItems.STORY_PURSE.get() : ModItems.STORY_PROP.get(),count);
        var tag = new CompoundTag();
        tag.putUUID("trip",trip);
        tag.putInt("owner",owner);
        tag.putInt("source",origin);
        tag.putInt("generation",accounts.get(owner).generation);
        item.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));
        item.set(DataComponents.CUSTOM_NAME,Component.literal(purse ? "白榆钱袋" : good(origin).name).withColor(0xF5CC84));
        if (!purse) item.set(DataComponents.CUSTOM_MODEL_DATA,new CustomModelData(good(origin).model));
        item.set(DataComponents.LORE,new ItemLore(List.of(
                Component.literal(purse ? "右键查看钱物、收付和账单" : "手持自己的道具，右键打开行动页"),
                Component.literal("本趟有效 · 请在钱物页办理交接"))));
        return item;
    }
    static void clear(ServerPlayer p) {
        var inv = p.getInventory();
        for (int i=0;i<inv.getContainerSize();i++) if (bound(inv.getItem(i))) inv.setItem(i,ItemStack.EMPTY);
        if (bound(p.containerMenu.getCarried())) p.containerMenu.setCarried(ItemStack.EMPTY);
    }
    private static int slotLimit(ServerPlayer p) {
        return PassengerInventory.active(p) ? PassengerInventory.SIZE : 9;
    }

    /** Reconcile a lost stack or a player save that predates the world ledger. Never grant money. */
    boolean reissue(ServerPlayer p, int owner) {
        Account a = accounts.get(owner);
        if (a == null) return false;
        List<Integer> slots = new ArrayList<>();
        int limit = slotLimit(p);
        for (int i=0;i<limit;i++) {
            var stack = p.getInventory().getItem(i);
            if (stack.isEmpty() || bound(stack)) slots.add(i);
        }
        if (slots.size() < a.lots.size()+1) return false;
        clear(p);
        a.warning="";
        a.generation++;
        int index = 0;
        for (var lot : a.lots.entrySet())
            p.getInventory().setItem(slots.get(index++),token(owner,lot.getKey(),lot.getValue()));
        p.getInventory().setItem(slots.get(index),token(owner,0,1));
        p.inventoryMenu.broadcastChanges();
        return true;
    }

    private int slot(ServerPlayer p, int owner, int origin) {
        int count = origin == 0 ? 1 : accounts.get(owner).lots.getOrDefault(origin,0);
        if (count == 0) return -1;
        ItemStack expected = token(owner,origin,count);
        int limit = slotLimit(p);
        for (int i=0;i<limit;i++) {
            if (ItemStack.matches(p.getInventory().getItem(i),expected)) return i;
        }
        return -1;
    }
    private int space(ServerPlayer p) {
        int limit = slotLimit(p);
        for (int i=0;i<limit;i++) if (p.getInventory().getItem(i).isEmpty()) return i;
        return -1;
    }
    void warn(int id,String message,long now) {
        var a=accounts.get(id);
        a.warning=message;
        a.warnUntil=now+120;
    }
    String warning(int id) {
        var a=accounts.get(id);
        return a==null ? "" : a.warning;
    }
    void dismiss(int id) { accounts.get(id).warning=""; }
    boolean opened(int id) { return accounts.get(id).opened; }
    void open(int id) { dismiss(id); accounts.get(id).opened = true; }
    String checkProp(ServerPlayer p,int id) {
        Account a = accounts.get(id);
        for (int origin : a.lots.keySet()) if (origin!=id && slot(p,id,origin)<0)
            return "缺少「"+good(origin).name+"」，请在钱物页补领。";
        if (!a.lots.containsKey(id) && a.opened) return "";
        int location = slot(p,id,id);
        if (location < 0) return "职业道具不在快捷栏。请在钱物页补领。";
        if (!a.opened && location != p.getInventory().selected)
            return "请先手持第 "+(location+1)+" 格的「"+good(id).name+"」，再提交首条行动。";
        return "";
    }
    // Reserve only unavoidable fees. All optional branches remain the player's decision.
    private int reserve(int id) {
        if (!accounts.get(id).lots.containsKey(id)) return 0;
        return switch (number(chapter,id)) {
            case "B12", "B39" -> 6;
            default -> 0;
        };
    }
    private String checkMoney(ServerPlayer p, int id, int cost, boolean gift) {
        if (cost == 0) return "";
        if (slot(p,id,0) < 0) return job(id)+"的钱袋不在快捷栏，请补领。";
        if (accounts.get(id).coins < cost) return job(id)+"余额不足，交易未执行。";
        if (gift && cost > 0 && accounts.get(id).coins - cost < reserve(id))
            return "请留足本案退款准备金 "+reserve(id)+" 枚。";
        return "";
    }
    String validate(Bill bill, ServerPlayer actor, ServerPlayer peer) {
        Rule r = bill.rule;
        String error = checkMoney(actor,r.actor,r.cost(),bill.gift());
        if (!error.isEmpty()) return error;
        if (peer != null) {
            error = checkMoney(peer,r.peer,r.otherCost(),false);
            if (!error.isEmpty()) return error;
        }
        if (r.proof != 0 && slot(actor,r.actor,r.proof)<0) return "请先持有「"+good(r.proof).name+"」。";
        if (r.items != 0) {
            ServerPlayer from = r.items > 0 ? actor : peer;
            ServerPlayer to = r.items > 0 ? peer : actor;
            int origin = r.origin();
            if (!opened(origin) || accounts.get(origin).lots.getOrDefault(origin,0) < Math.abs(r.items)
                    || slot(from,origin,origin) < 0) return job(origin)+"缺少有效的「"+good(origin).name+"」。";
            if (to != null && space(to)<0) return "收件人快捷栏已满，请先腾出一格。";
        }
        return "";
    }
    private void deliver(Rule r,ServerPlayer actor,ServerPlayer peer) {
        int origin = r.origin();
        int dest = r.items > 0 ? r.peer : r.actor;
        ServerPlayer from = r.items > 0 ? actor : peer;
        ServerPlayer to = r.items > 0 ? peer : actor;
        var lots = accounts.get(origin).lots;
        int count = Math.abs(r.items);
        int remaining = lots.get(origin)-count;
        int sourceSlot = slot(from,origin,origin);
        from.getInventory().removeItem(sourceSlot,count);
        if (remaining == 0) lots.remove(origin);
        else lots.put(origin,remaining);
        if (dest != 0) {
            accounts.get(dest).lots.put(origin,count);
            to.getInventory().setItem(space(to),token(dest,origin,count));
        }
    }
    private void post(int id, int cost, String text) {
        var a = accounts.get(id);
        a.coins -= cost;
        a.post(text+" · 余 "+a.coins);
    }
    // Runs on the server thread immediately after revalidating both inventories and the story prompt.
    void commit(Bill bill,ServerPlayer actor,ServerPlayer peer) {
        Rule r = bill.rule;
        if (r.items != 0) deliver(r,actor,peer);
        post(r.actor,r.cost(),(peer==null ? "站务柜台" : peer.getGameProfile().getName())+" · "+summary(bill,r.actor));
        actor.inventoryMenu.broadcastChanges();
        if (peer != null) {
            post(r.peer,r.otherCost(),actor.getGameProfile().getName()+" · "+summary(bill,r.peer));
            peer.inventoryMenu.broadcastChanges();
        }
        remove(bill);
    }

    String checkEscrow(ServerPlayer client, int clientId, int amount) {
        if (amount <= 0) return "";
        return checkMoney(client, clientId, amount, true);
    }

    void lockEscrow(int clientId, int amount, String detail) {
        if (amount <= 0) return;
        Account a = accounts.get(clientId);
        if (a == null) return;
        a.coins -= amount;
        a.post("委托托管 · " + detail + " · 冻结 " + amount + " 枚 · 余 " + a.coins);
    }

    void releaseEscrow(int clientId, int contractorId, int amount, String clientDetail, String contractorDetail) {
        Account client = accounts.get(clientId);
        Account contractor = accounts.get(contractorId);
        if (client != null) {
            client.post("委托验收 · " + clientDetail + (amount > 0 ? " · 放款 " + amount + " 枚" : " · 无偿结案")
                    + " · 余 " + client.coins);
        }
        if (contractor != null) {
            contractor.coins += Math.max(0, amount);
            contractor.post("委托酬劳 · " + contractorDetail + (amount > 0 ? " · 收入 " + amount + " 枚" : " · 无偿结案")
                    + " · 余 " + contractor.coins);
        }
    }

    void refundEscrow(int clientId, int amount, String detail) {
        if (amount <= 0) return;
        Account a = accounts.get(clientId);
        if (a == null) return;
        a.coins += amount;
        a.post("委托退款 · " + detail + " · 退回 " + amount + " 枚 · 余 " + a.coins);
    }

    static final class Bill {
        final Rule rule;
        final String action;
        final UUID id = UUID.randomUUID();
        final long expires;
        boolean sent;
        Bill(Rule rule,String action,long now) {
            this.rule=rule;
            this.action=action;
            expires=now+600;
        }
        boolean gift() { return action.isEmpty(); }
    }
    Bill bill(int id) { return bills.get(id); }
    void preview(Bill bill) {
        dismiss(bill.rule.actor);
        bills.put(bill.rule.actor,bill);
    }
    void send(Bill bill) {
        dismiss(bill.rule.actor);
        dismiss(bill.rule.peer);
        bill.sent = true;
        bills.put(bill.rule.peer,bill);
    }
    void remove(Bill bill) {
        dismiss(bill.rule.actor);
        if (bill.sent) dismiss(bill.rule.peer);
        bills.remove(bill.rule.actor,bill);
        bills.remove(bill.rule.peer,bill);
    }
    // An unsent preview only occupies the sender's slot, but also depends on its future signer.
    List<Bill> involving(int id) {
        return bills.values().stream().filter(b -> b.rule.actor==id || b.rule.peer==id).distinct().toList();
    }
    List<Bill> expired(long now) {
        return bills.values().stream().filter(b -> now >= b.expires).distinct().toList();
    }
    void close() { bills.clear(); }
    UUID tripId() { return trip; }
    int generation(int id) {
        Account a = accounts.get(id);
        return a == null ? -1 : a.generation;
    }
    int lotCount(int id, int origin) {
        Account a = accounts.get(id);
        return a == null ? 0 : a.lots.getOrDefault(origin, 0);
    }
    Map<Integer, Integer> lotsOf(int id) {
        Account a = accounts.get(id);
        return a == null ? Map.of() : Collections.unmodifiableMap(a.lots);
    }
    List<Rule> proofRulesUsing(int chapterIndex, int propOrigin) {
        if (propOrigin <= 0) return List.of();
        List<Rule> matches = new ArrayList<>();
        CATALOG.rules.forEach((key, r) -> {
            int chIdx = key.equals("print") ? 0 : key.charAt(0) - 'A';
            if (chIdx == chapterIndex && r.proof == propOrigin) {
                matches.add(r);
            }
        });
        return matches;
    }
    String goodName(int origin) { return origin == 0 ? "" : good(origin).name; }
    int coins(int id) { return accounts.get(id).coins; }
    boolean holds(int id, int origin, int count) {
        return origin == 0 || accounts.get(id).lots.getOrDefault(origin, 0) >= count;
    }
    String describeSummary(Rule r, boolean actor) {
        int n = actor ? r.items : -r.items;
        int cost = actor ? r.cost() : r.otherCost();
        String item = n==0 ? "" : (n>0 ? " · 交出" : " · 收入")+good(r.origin()).name+"×"+Math.abs(n);
        String money = cost==0 ? "" : (cost>0 ? " · 支付" : " · 收到")+Math.abs(cost)+" 枚";
        return r.title+item+money;
    }
    String describeTerms(Rule r, boolean actor) {
        if (r.cash != 0) return (actor == (r.cash > 0) ? "你付给对方 " : "对方付给你 ") + Math.abs(r.cash)+" 枚";
        if (r.fee + r.share < 0) return "柜台向"+(actor ? "你" : "对方")+"结转预付款 "+(-r.fee-r.share)+" 枚";
        if (r.fee + r.share > 0) return "柜台代收 "+(r.fee+r.share)+" 枚" + (r.peer == 0 ? "" :
                " · 你付 "+(actor ? r.fee : r.share)+" 枚，对方付 "+(actor ? r.share : r.fee)+" 枚");
        return "仅交接物品，双方都无需付款";
    }
    private String summary(Bill b,int id) {
        return describeSummary(b.rule, b.rule.actor == id);
    }
    CompoundTag view(int id) {
        var t = new CompoundTag();
        var a = accounts.get(id);
        t.putInt("coins",a.coins);
        if (!a.warning.isEmpty()) {
            t.putString("warning",a.warning);
            t.putLong("warnUntil",a.warnUntil);
        }
        t.putInt("reserve",reserve(id));
        t.putString("prop",good(id).name);
        t.putBoolean("opened",a.opened);
        t.putString("lots",String.join("、",a.lots.entrySet().stream()
                .map(e -> good(e.getKey()).name+"×"+e.getValue()).toList()));
        t.putString("history",String.join("\n",a.history));
        Bill b = bills.get(id);
        if (b != null) {
            Rule r=b.rule;
            boolean actor = r.actor == id;
            t.putString("bill",b.id.toString());
            t.putString("title",r.title);
            t.putBoolean("p2pTrade",r.isP2pTrade());
            t.putString("summary",summary(b,id));
            t.putBoolean("gift",b.gift());
            t.putInt("items",actor ? r.items : -r.items);
            if (r.items != 0) t.putString("itemName",good(r.origin()).name);
            t.putInt("cost",actor ? r.cost() : r.otherCost());
            t.putInt("cash",actor ? r.cash : -r.cash);
            t.putInt("fee",actor ? r.fee : r.share);
            t.putInt("share",actor ? r.share : r.fee);
            if (!b.action.isEmpty()) t.putString("actionKey",b.action);
            t.putInt("after",a.coins - (actor ? r.cost() : r.otherCost()));
            t.putString("terms",describeTerms(r,actor));
            if (r.proof != 0 && actor) t.putString("proof",good(r.proof).name);
            t.putInt("other",actor ? r.peer : r.actor);
            t.putBoolean("waiting",actor && b.sent);
            t.putString("confirm", !actor ? "确认收付" : b.sent ? "等候对方确认" : r.peer==0 ? "确认办理" : "送交对方确认");
            t.putLong("expires",b.expires);
            t.putBoolean("pureGift", r.pureGift());
            t.putString("billTitle", r.title());
            t.putString("giftKind", r.giftKind());
            if (r.items() != 0) {
                Good g = good(r.origin());
                int delta = actor ? r.items() : -r.items();
                t.putString("itemName", g.name());
                t.putInt("itemModel", g.model());
                t.putInt("itemOut", Math.max(0, delta));
                t.putInt("itemIn", Math.max(0, -delta));
            }
        }
        return t;
    }

    // Offers aren't durable. A restart must never turn an old confirmation into a new transaction.
    CompoundTag save() {
        CompoundTag tag=new CompoundTag();
        tag.putUUID("trip",trip);
        accounts.forEach((id,a)->{
            var data=new CompoundTag();
            data.putInt("coins",a.coins);
            data.putBoolean("opened",a.opened);
            data.putInt("generation",a.generation);
            data.putString("history",String.join("\n",a.history));
            a.lots.forEach((origin,count)->data.putInt("lot"+origin,count));
            tag.put(id.toString(),data);
        });
        return tag;
    }
    static JourneyLedger restore(StoryBook.Chapter chapter,CompoundTag tag) {
        var ledger=new JourneyLedger(chapter);
        ledger.trip=tag.getUUID("trip");
        for (int i=1;i<=40;i++) if (tag.contains(Integer.toString(i))) {
            var data=tag.getCompound(Integer.toString(i));
            var a=new Account();
            a.coins=data.getInt("coins");
            a.opened=data.getBoolean("opened");
            a.generation=data.getInt("generation");
            String history=data.getString("history");
            if (!history.isEmpty()) Collections.addAll(a.history,history.split("\n"));
            for (int j=1;j<=40;j++) {
                int amount=data.getInt("lot"+j);
                if (amount>0) a.lots.put(j,amount);
            }
            ledger.accounts.put(i,a);
        }
        return ledger;
    }
}
