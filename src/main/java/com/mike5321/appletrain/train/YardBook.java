package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Owner registry and immutable submissions. Published car names identify one exact reviewed revision. */
final class YardBook {
    final TrainData data;
    final Map<UUID, Author> authors = new LinkedHashMap<>();
    final Map<String, Edition> editions = new LinkedHashMap<>();
    final Set<String> tombstones = new LinkedHashSet<>();
    private final Map<String, Inspection> inspections = new HashMap<>();
    private final Map<String, Impact> impacts = new HashMap<>();
    final Map<UUID, YardPanel> panels = new HashMap<>();
    @Nullable UUID pilot;
    // A request is valid only for the connection that initiated it, never after a restart.
    @Nullable ServerPlayer waitingForSample;
    int absentTicks;
    @Nullable YardReview pending;

    YardBook(TrainData data) { this.data = data; }

    static final class Author {
        final int number;
        final UUID owner;
        final Map<Integer, YardCar> bays = new LinkedHashMap<>();
        String name;
        boolean allowed = true;
        int selected = 1;

        Author(int number, UUID owner, String name) {
            YardCar.base(number, 1);
            this.number = number;
            this.owner = owner;
            this.name = name;
        }

        YardCar car() {
            var car = bays.get(selected);
            if (car == null) throw new IllegalStateException("请先创建作品");
            return car;
        }

        CompoundTag save() {
            var t = new CompoundTag();
            t.putInt("Number", number);
            t.putUUID("Owner", owner);
            t.putString("Name", name);
            t.putBoolean("Allowed", allowed);
            t.putInt("Selected", selected);
            t.put("Bays", TrainTags.write(bays.values(), YardCar::save));
            return t;
        }

        static Author load(CompoundTag t) {
            var a = new Author(t.getInt("Number"), t.getUUID("Owner"), t.getString("Name"));
            a.selected = t.getInt("Selected");
            YardCar.base(a.number, a.selected);
            a.allowed = t.getBoolean("Allowed");
            for (var car : TrainTags.read(t, "Bays", c -> YardCar.load(a.number, c))) a.bays.put(car.slot, car);
            return a;
        }
    }

    Author require(UUID id) {
        var author = authors.get(id);
        if (author == null || !author.allowed) throw new IllegalStateException("尚未获得造车资格，请联系管理员");
        return author;
    }

    void authorize(ServerPlayer player, boolean allow) {
        var id = player.getUUID();
        if (!allow && !authors.containsKey(id)) throw new IllegalArgumentException("此玩家没有工位");
        var a = authors.computeIfAbsent(id, key -> new Author(authors.size() + 1, id, player.getScoreboardName()));
        a.name = player.getScoreboardName();
        a.allowed = allow;
        data.setDirty();
    }

    private record Permit(String map, int slot) {
        @Override public String toString() { return map + " #" + slot; }
        CompoundTag save() {
            var t = new CompoundTag();
            t.putString("Map", map);
            t.putInt("Slot", slot);
            return t;
        }
    }

    static final class Edition {
        final UUID owner;
        final String author;
        final int bay;
        final TemplateSnapshot snapshot;
        private final Set<Permit> permits = new LinkedHashSet<>();
        boolean withdrawn;

        Edition(UUID owner, String author, int bay, TemplateSnapshot snapshot) {
            this.owner = owner;
            this.author = author;
            this.bay = bay;
            this.snapshot = snapshot;
        }

        String id() { return snapshot.template.name(); }
        int number() { return snapshot.template.revision(); }
        boolean sameWork(Edition other) { return other != null && other.owner.equals(owner) && other.bay == bay; }
        boolean listed() { return !withdrawn && !permits.isEmpty(); }
        int[] positions(String map) {
            return permits.stream().filter(p -> p.map.equals(map)).mapToInt(Permit::slot).toArray();
        }
        String visibility() { return withdrawn ? "已撤回" : permits.isEmpty() ? "待审" : "核准 " + permits; }
        String summary() { return id() + " · " + author + " 工位 " + bay + " v" + number() + " · " + visibility(); }

        CompoundTag save() {
            var t = new CompoundTag();
            t.putUUID("Owner", owner);
            t.putString("Author", author);
            t.putInt("Bay", bay);
            t.put("Snapshot", snapshot.save());
            t.putBoolean("Withdrawn", withdrawn);
            t.put("Approvals", TrainTags.write(permits, Permit::save));
            return t;
        }

        static Edition load(CompoundTag t) {
            var s = TemplateSnapshot.load(t.getCompound("Snapshot"));
            // Rebuild derived end windows and locks. They are not serialized by scene snapshots.
            var e = new Edition(t.getUUID("Owner"), t.getString("Author"), t.getInt("Bay"), s.certified(s.template));
            e.withdrawn = t.getBoolean("Withdrawn");
            e.permits.addAll(TrainTags.read(t, "Approvals", p -> new Permit(p.getString("Map"), p.getInt("Slot"))));
            return e;
        }
    }

    Edition submit(ServerLevel level, Author a) {
        var car = a.car();
        if (editions.values().stream().filter(e -> e.owner.equals(a.owner)).count() >= 48) {
            throw new IllegalStateException("已保存 48 个版本，请先撤回不再使用的版本并由管理删除");
        }
        int version = car.lastEdition + 1;
        String id = "yard_" + a.number + "_" + car.slot + "_v" + version;
        if (data.templates.containsKey(id) || reserved(id)) throw new IllegalStateException("作品名与现有模板冲突 " + id);
        var e = new Edition(a.owner, a.name, car.slot, car.check(level, id, version));
        car.lastEdition = version;
        editions.put(id, e);
        data.setDirty();
        return e;
    }

    boolean reserved(String name) { return editions.containsKey(name) || tombstones.contains(name); }

    void editable(String name) {
        if (reserved(name)) throw new IllegalStateException("玩家快照只读，请用 yard 管理 " + name);
    }

    private Edition get(String name) {
        var e = editions.get(name);
        if (e == null) throw new IllegalArgumentException("作品版本不存在 " + name);
        return e;
    }

    void forgetMap(String map) {
        for (var e : editions.values()) {
            if (e.permits.removeIf(permit -> permit.map.equals(map)) && !e.listed()) data.templates.remove(e.id());
        }
        inspections.values().removeIf(r -> r.plan.name().equals(map));
    }

    // An admin must still be able to unlock and repair a plan with multiple missing versions.
    // Only unchanged broken references are tolerated while editing. Departure and release use validate().
    void validateEdit(TrainPlan plan) { validate(plan, null, null, data.plans.get(plan.name())); }
    void validate(TrainPlan plan) { validate(plan, null, null, null); }

    private void validate(TrainPlan plan, @Nullable String candidate, @Nullable Permit pending, @Nullable TrainPlan previous) {
        for (int i = 0; i < plan.slots().size(); i++) {
            Permit permit = new Permit(plan.name(), i + 1);
            for (String name : plan.slots().get(i).candidates()) {
                if (!reserved(name)) continue;
                Edition e = editions.get(name);
                if (previous != null && previous.slots().size() > i && previous.slots().get(i).candidates().contains(name)) continue;
                if (e == null || e.withdrawn) throw new IllegalStateException(permit + " 缺少已撤回的版本 " + name + "，请更换候选");
                if (!e.permits.contains(permit) && !(name.equals(candidate) && permit.equals(pending))) throw new IllegalStateException(permit + " 未获准使用 " + name);
            }
        }
    }

    private record Impact(String id, List<String> uses, boolean withdrawn, String scope) {}

    private Impact impactOf(Edition e) {
        var uses = new ArrayList<>(data.references(e.id()));
        TrainRun r = data.active;
        if (r != null && (r.cars.stream().anyMatch(c -> c.template().equals(e.id()))
                || r.side != null && r.side.cars.stream().anyMatch(c -> c.template().equals(e.id())))) {
            uses.add("在途 " + r.id + "（保持原样）");
        }
        return new Impact(e.id(), List.copyOf(uses), e.withdrawn, e.visibility());
    }

    String impact(String actor, String name) {
        var e = get(name);
        var now = impactOf(e);
        impacts.put(actor, now);
        return e.summary() + " · 影响 " + now.uses + (now.uses.isEmpty() ? "（无引用）" : " · 撤回后新发车须先处理引用");
    }

    void withdraw(String actor, String name, boolean delete) {
        var e = get(name);
        var now = impactOf(e);
        if (!now.equals(impacts.remove(actor))) throw new IllegalStateException("影响有变化，请先重新查看 impact");
        if (delete) {
            if (!e.withdrawn || !now.uses.isEmpty()) throw new IllegalStateException("仅可删除已撤回且无引用的版本");
            tombstones.add(name);
            editions.remove(name);
        } else {
            if (e.withdrawn) throw new IllegalStateException("已经撤回");
            e.withdrawn = true;
            data.templates.remove(name);
        }
        data.setDirty();
    }

    private record Inspection(Impact edition, TrainPlan plan, int slot, @Nullable Impact previous) {}

    private Inspection inspect(Edition e, String name, int slot) {
        if (e.withdrawn) throw new IllegalArgumentException("此版本已撤回");
        var plan = data.plan(name);
        if (slot < 1 || slot > plan.slots().size()) throw new IllegalArgumentException("位置不存在 #" + slot);
        Impact previous = null;
        for (var id : plan.slots().get(slot - 1).candidates()) {
            var other = editions.get(id);
            if (e.sameWork(other)) {
                if (previous != null) throw new IllegalStateException("同一位置包含多个作品版本，请先整理候选");
                previous = impactOf(other);
            }
        }
        return new Inspection(impactOf(e), plan, slot, previous);
    }

    List<String> review(String actor, String id, String plan, int slot) {
        var e = get(id);
        var now = inspect(e, plan, slot);
        var old = now.previous == null ? null : get(now.previous.id);
        var next = e.snapshot;
        int changed = 0;
        List<String> samples = new ArrayList<>();
        for (int i = 0; i < next.states.length; i++) {
            var at = next.local(i);
            if (old != null ? old.snapshot.getBlockState(at) == next.states[i] : next.states[i].isAir()) continue;
            changed++;
            if (samples.size() < 4) samples.add(at.toShortString() + "→" + next.states[i].getBlock());
        }
        if (old != null) {
            for (int i = 0; i < old.snapshot.states.length; i++) {
                if (old.snapshot.local(i).getX() >= next.template.box().length() && !old.snapshot.states[i].isAir()) changed++;
            }
        }
        inspections.put(actor, now);
        return List.of(e.summary() + " · 作者 " + e.owner + " · 单人作品 · 依赖 Minecraft / AppleTrain",
                next.template.box().dimensions() + " · 地板 " + next.template.anchor() + " · 出生 " + next.template.spawns()
                        + " · 顶灯 1 路，北侧门 1，端窗 2",
                (old == null ? "新增" : "对比 " + old.id()) + " " + changed + " 格 " + samples,
                plan + " v" + now.plan.revision() + " #" + slot + " " + now.plan.slots().get(slot - 1)
                        + " · 影响 " + now.edition.uses + (old == null ? "" : " · 被替换版本 " + now.previous.uses),
                "确认后使用 yard " + (old != null && old.number() > e.number() ? "rollback" : "approve")
                        + " " + id + " " + plan + " " + slot + " " + now.plan.revision());
    }

    TrainPlan propose(String actor, String id, String map, int slot, int expected, boolean rollback) {
        var e = get(id);
        var now = inspect(e, map, slot);
        var plan = now.plan;
        if (!now.equals(inspections.get(actor)) || expected != plan.revision()) {
            throw new IllegalStateException("请先查看最新改动和受影响方案 yard review " + id + " " + map + " " + slot);
        }
        Permit permit = new Permit(map, slot);
        var old = now.previous == null ? null : get(now.previous.id);
        if (old == e) throw new IllegalStateException("已经使用该版本");
        if (rollback != (old != null && old.number() > e.number()) || rollback && !e.permits.contains(permit)) {
            throw new IllegalStateException("仅可回滚到该位置之前核准的旧版");
        }
        var pool = new ArrayList<>(plan.slots().get(slot - 1).candidates());
        if (old == null) pool.add(id);
        else pool.set(pool.indexOf(old.id()), id);
        var next = plan.set(slot, pool);
        validate(next, id, permit, null);
        return next;
    }

    TrainPlan approve(String actor, String id, String map, int slot, int expected, boolean rollback, Map<String, Long> versions) {
        var next = propose(actor, id, map, slot, expected, rollback);
        var e = get(id);
        inspections.remove(actor);
        e.permits.add(new Permit(map, slot));
        data.templates.put(id, e.snapshot.template);
        data.editor.install(next, null, versions);
        return next;
    }

    CompoundTag save() {
        var t = new CompoundTag();
        t.put("Authors", TrainTags.write(authors.values(), Author::save));
        t.put("Editions", TrainTags.write(editions.values(), Edition::save));
        t.put("Deleted", TrainTags.strings(tombstones));
        if (pilot != null) t.putUUID("Pilot", pilot);
        return t;
    }

    void load(CompoundTag t) {
        if (t.hasUUID("Pilot")) pilot = t.getUUID("Pilot");
        var ids = new LinkedHashSet<Integer>();
        for (var a : TrainTags.read(t, "Authors", Author::load)) {
            if (authors.putIfAbsent(a.owner, a) != null || !ids.add(a.number)) throw new IllegalArgumentException("工位重复");
        }
        tombstones.addAll(TrainTags.strings(t, "Deleted"));
        for (var e : TrainTags.read(t, "Editions", Edition::load)) {
            var a = authors.get(e.owner);
            if (a == null || !e.snapshot.template.box().min().equals(YardCar.base(a.number, e.bay))
                    || reserved(e.id()) || data.templates.containsKey(e.id())) throw new IllegalArgumentException("作品归属冲突");
            editions.put(e.id(), e);
            if (e.listed()) data.templates.put(e.id(), e.snapshot.template);
        }
    }
}
