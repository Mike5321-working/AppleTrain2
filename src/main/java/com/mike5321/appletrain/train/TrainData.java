package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** One authoritative catalogue per save. Never put controller selections in shared template data. */
public final class TrainData extends SavedData {
    static final String STORAGE = "appletrain_trains";
    private static final int VERSION = 1;
    private static final Factory<TrainData> FACTORY = new Factory<>(TrainData::new, TrainData::load);

    final Map<String, TrainTemplate> templates = new LinkedHashMap<>();
    final Map<String, TrainPlan> plans = new LinkedHashMap<>();
    final Map<String, TrainPlan> npcPlans = new LinkedHashMap<>();
    final Map<String, RoutePlan> routes = new LinkedHashMap<>();
    final Map<UUID, WorkshopFrame> frames = new LinkedHashMap<>();
    final Map<UUID, Workshop.ReturnPoint> boarding = new HashMap<>();
    final Map<UUID, Workshop.ReturnPoint> returns = new HashMap<>();
    final Set<UUID> pendingLobby = new LinkedHashSet<>();
    final Map<UUID, GameType> pendingObservers = new LinkedHashMap<>();
    String selected = "";
    @Nullable TrainRun active;
    @Nullable BlockJournal unfinishedDemo;

    // Transient resources have the same lifetime as this server, never the lifetime of the JVM.
    final Map<UUID, Workshop.Selection> selections = new HashMap<>();
    final TrainService service;
    final YardBook yard = new YardBook(this);
    // Used only in the transient catalogue that prepares a private trial.
    final Map<String, TemplateSnapshot> prototypes = new HashMap<>();
    final TrainEditor editor = new TrainEditor(this);
    private @Nullable CompoundTag unreadable;
    // Preserve old template metadata outside the active catalogue. Workshop blocks are never erased.
    private net.minecraft.nbt.ListTag retired = new net.minecraft.nbt.ListTag();

    TrainData() { this(Workshop::level); }

    TrainData(Function<ServerLevel, ServerLevel> source) {
        service = new TrainService(this, source);
    }

    public static TrainData get(ServerLevel level) {
        ServerLevel home = Yard.trial(level) ? level : level.getServer().overworld();
        return home.getDataStorage().computeIfAbsent(FACTORY, STORAGE);
    }

    public boolean available() { return unreadable == null; }
    public @Nullable TrainRun active() { return active; }
    public String selected() { return selected; }

    public @Nullable TrainTemplate findTemplate(String id, boolean car) {
        TrainTemplate t = templates.get(id);
        return (t != null && t.isCar() == car) ? t : null;
    }

    TrainTemplate template(String id, boolean car) {
        TrainTemplate t = templates.get(id);
        if (t == null || t.isCar() != car) throw new IllegalArgumentException((car ? "车厢" : "景物") + "不存在 " + id);
        return t;
    }

    TrainPlan plan(String id) {
        TrainPlan p = plans.get(id);
        if (p == null) throw new IllegalArgumentException("方案不存在 " + id);
        return p;
    }

    RoutePlan route(String id) {
        RoutePlan r = routes.get(id);
        if (r == null) throw new IllegalArgumentException("线路不存在 " + id);
        return r;
    }

    List<String> references(String id) {
        List<String> refs = new ArrayList<>();
        for (TrainPlan p : plans.values()) {
            for (int i = 0; i < p.slots().size(); i++) {
                if (p.slots().get(i).candidates().contains(id)) refs.add(p.name() + " #" + (i + 1));
            }
        }
        for (TrainPlan npc : npcPlans.values()) {
            if (npc.slots().stream().anyMatch(slot -> slot.candidates().contains(id))) refs.add("NPC " + npc.name());
        }
        for (RoutePlan route : routes.values()) if (route.references().contains(id)) refs.add("线路 " + route.name());
        return refs;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        if (unreadable != null) return unreadable.copy();
        tag.putInt("Version", VERSION);
        if (!retired.isEmpty()) tag.put("RetiredScenery", retired.copy());
        tag.putString("Workshop", Workshop.KEY.location().toString());
        tag.put("Yard", yard.save());
        tag.put("Templates", TrainTags.write(templates.values().stream()
                .filter(t -> !yard.reserved(t.name())).toList(), TrainTemplate::save));
        tag.put("Plans", TrainTags.write(plans.values(), TrainPlan::save));
        tag.put("NpcPlans", TrainTags.write(npcPlans.values(), TrainPlan::save));
        tag.put("Routes", TrainTags.write(routes.values(), RoutePlan::save));
        tag.putString("Selected", selected);
        tag.put("Editor", editor.save());
        if (active != null) tag.put("Active", active.save());
        if (unfinishedDemo != null) tag.put("UnfinishedDemo", unfinishedDemo.save());
        tag.put("Frames", TrainTags.write(frames.entrySet(), entry -> entry.getValue().save(entry.getKey())));
        tag.put("Returns", TrainTags.write(returns.entrySet(), e -> {
            CompoundTag point = e.getValue().save();
            point.putUUID("Player", e.getKey());
            return point;
        }));
        tag.put("Boarding", TrainTags.write(boarding.entrySet(), e -> {
            CompoundTag point = e.getValue().save();
            point.putUUID("Player", e.getKey());
            return point;
        }));
        tag.put("PendingLobby", TrainTags.write(pendingLobby, NbtUtils::createUUID));
        tag.put("PendingObservers", TrainTags.modes(pendingObservers));
        return tag;
    }

    static TrainData load(CompoundTag tag, HolderLookup.Provider provider) {
        return read(tag, Workshop::level);
    }

    static TrainData read(CompoundTag tag, Function<ServerLevel, ServerLevel> workshop) {
        TrainData result = new TrainData(workshop);
        try {
            if (tag.getInt("Version") != VERSION || !Workshop.KEY.location().toString().equals(tag.getString("Workshop"))) {
                throw new IllegalArgumentException("未知存档版本或建造维度");
            }
            for (TrainTemplate t : TrainTags.read(tag, "Templates", TrainTemplate::load)) result.templates.put(t.name(), t);
            for (TrainPlan p : TrainTags.read(tag, "Plans", TrainPlan::load)) result.plans.put(p.name(), p);
            for (TrainPlan p : TrainTags.read(tag, "NpcPlans", TrainPlan::load)) result.npcPlans.put(p.name(), p);
            for (RoutePlan r : TrainTags.read(tag, "Routes", RoutePlan::load)) result.routes.put(r.name(), r.migrate(result.templates));
            for (CompoundTag frame : TrainTags.read(tag, "Frames", t -> t)) {
                result.frames.put(frame.getUUID("Owner"), WorkshopFrame.load(frame));
            }
            result.selected = tag.getString("Selected");
            result.yard.load(tag.getCompound("Yard"));
            result.editor.load(tag.getCompound("Editor"));
            result.retired = tag.getList("RetiredScenery", Tag.TAG_COMPOUND).copy();
            result.templates.values().removeIf(t -> {
                if (t.isCar() || t.scenery().station()) return false;
                result.retired.add(t.save());
                result.setDirty();
                return true;
            });
            for (CompoundTag p : TrainTags.read(tag, "Returns", t -> t)) result.returns.put(p.getUUID("Player"), Workshop.ReturnPoint.load(p));
            for (CompoundTag p : TrainTags.read(tag, "Boarding", t -> t)) result.boarding.put(p.getUUID("Player"), Workshop.ReturnPoint.load(p));
            for (Tag p : tag.getList("PendingLobby", Tag.TAG_INT_ARRAY)) result.pendingLobby.add(NbtUtils.loadUUID(p));
            TrainTags.readModes(tag.getCompound("PendingObservers"), result.pendingObservers);
            if (tag.contains("UnfinishedDemo")) {
                result.unfinishedDemo = BlockJournal.load(tag.getCompound("UnfinishedDemo"));
                result.service.restoring = true;
            }
            if (tag.contains("Active")) {
                if (result.unfinishedDemo != null) throw new IllegalArgumentException("演示施工与运行记录冲突");
                result.active = TrainRun.load(tag.getCompound("Active"));
                result.active.vehicle.onChange(result::setDirty);
                result.service.restoring = true;
            }
            return result;
        } catch (RuntimeException ex) {
            AppleTrainMod.LOGGER.error("Cannot read appletrain_trains. Preserving original data and disabling dispatch.", ex);
            TrainData locked = new TrainData();
            locked.unreadable = tag.copy();
            return locked;
        }
    }
}
