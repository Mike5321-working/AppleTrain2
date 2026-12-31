package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** A private working copy. Catalogue edits and queued checks cannot silently change its base. */
final class PlanDraft {
    final @Nullable TrainPlan base;
    @Nullable RoutePlan baseLine;
    TrainPlan plan;
    @Nullable RoutePlan line;
    final Map<String, Integer> watched = new LinkedHashMap<>();
    final Map<Integer, String> picks = new LinkedHashMap<>();
    long seed = 42;

    PlanDraft(@Nullable TrainPlan base, TrainPlan plan, @Nullable RoutePlan line) {
        this.base = base;
        this.plan = plan;
        this.baseLine = this.line = line;
    }

    static PlanDraft open(TrainData data, String name) {
        TrainPlan p = data.plan(name);
        PlanDraft draft = new PlanDraft(p, p, p.route().isEmpty() ? null : data.route(p.route()));
        draft.watch(data);
        return draft;
    }

    static PlanDraft create(String name, BlockPos pos) {
        return new PlanDraft(null, new TrainPlan(name, 1, pos, List.of(), ""), null);
    }

    PlanDraft fork(String name) {
        PlanDraft copy = new PlanDraft(null, new TrainPlan(name, 1, plan.origin(), plan.slots(), plan.route()), line);
        copy.baseLine = baseLine;
        copy.watched.putAll(watched);
        copy.picks.putAll(picks);
        copy.seed = seed;
        return copy;
    }

    TrainPlan release() {
        return new TrainPlan(plan.name(), base == null ? 1 : Math.addExact(base.revision(), 1),
                plan.origin(), plan.slots(), plan.route());
    }

    Set<String> references() {
        Set<String> all = new LinkedHashSet<>();
        for (TrainPlan.Slot slot : plan.slots()) all.addAll(slot.candidates());
        if (line != null) all.addAll(line.references());
        return all;
    }

    void watch(TrainData data) {
        var ids = references();
        watched.keySet().retainAll(ids);
        for (String id : ids) {
            TrainTemplate t = data.templates.get(id);
            if (t != null) watched.putIfAbsent(id, t.save().hashCode());
        }
    }

    boolean matchesRelease(TrainData data) {
        return plan.equals(base) && plan.equals(data.plans.get(plan.name()))
                && Objects.equals(line, baseLine) && (line == null || line.equals(data.routes.get(line.name())));
    }

    List<String> changedTemplates(TrainData data) {
        return references().stream().filter(id -> {
            TrainTemplate t = data.templates.get(id);
            return t == null || !Objects.equals(watched.get(id), t.save().hashCode());
        }).toList();
    }

    void validate(TrainData data) {
        if (!Objects.equals(base, data.plans.get(plan.name()))) {
            throw new IllegalStateException("发布冲突 · 方案 " + plan.name() + " 已变化。草稿已保留，请另存或重新加载");
        }
        if (line != null && !Objects.equals(baseLine, data.routes.get(line.name()))) {
            throw new IllegalStateException("发布冲突 · 线路 " + line.name() + " 已变化。请另存线路或重新选线");
        }
        data.yard.validate(plan);
        var changed = changedTemplates(data);
        if (!changed.isEmpty()) {
            throw new IllegalStateException("模板 " + changed.getFirst() + " 已变化。请在试车与发布核对并刷新模板");
        }
    }

    void edit(TrainData data, String action, List<String> args) {
        switch (action) {
            case "origin" -> plan = new TrainPlan(plan.name(), plan.revision() + 1, origin(args), plan.slots(), plan.route());
            case "lock" -> plan = plan.toggleLock(Integer.parseInt(args.getFirst()));
            case "move" -> {
                plan = plan.move(Integer.parseInt(args.getFirst()), Integer.parseInt(args.get(1)));
                picks.clear();
            }
            case "slot", "candidate", "removeCandidate", "pick" -> {
                int n = Integer.parseInt(args.getFirst());
                // A withdrawn edition is no longer in the library. Its exact ID must
                // still be removable from a published pool or a saved draft.
                String value = action.equals("removeCandidate") ? TrainTemplate.id(args.get(1))
                        : data.template(args.get(1), true).name();
                if (action.equals("pick")) {
                    if (!plan.slots().get(n - 1).candidates().contains(value)) throw new IllegalArgumentException("不在候选中");
                    if (value.equals(picks.get(n))) picks.remove(n);
                    else picks.put(n, value);
                    break;
                }
                if (action.equals("slot")) {
                    plan = plan.set(n, List.of(value));
                } else {
                    List<String> list = new ArrayList<>(plan.slots().get(n - 1).candidates());
                    if (action.equals("removeCandidate")) {
                        if (!list.remove(value)) throw new IllegalArgumentException("不在候选中");
                    } else list.add(value);
                    plan = plan.set(n, list);
                }
                picks.remove(n);
            }
            case "seed" -> seed = Long.parseLong(args.getFirst());
            case "refreshSources" -> watched.clear();
            default -> throw new IllegalArgumentException("不支持的编组操作 " + action);
        }
        watch(data);
    }

    static BlockPos origin(List<String> values) {
        BlockPos p = new BlockPos(Integer.parseInt(values.get(0)), Integer.parseInt(values.get(1)), Integer.parseInt(values.get(2)));
        if (!p.equals(BlockPos.of(p.asLong()))) throw new IllegalArgumentException("起点超出范围");
        return p;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (base != null) tag.put("Base", base.save());
        if (baseLine != null) tag.put("BaseLine", baseLine.save());
        tag.put("Plan", plan.save());
        if (line != null) tag.put("Line", line.save());
        tag.putLong("Seed", seed);
        CompoundTag versions = new CompoundTag(), choices = new CompoundTag();
        watched.forEach(versions::putInt);
        picks.forEach((n, value) -> choices.putString(n.toString(), value));
        tag.put("Watched", versions);
        tag.put("Picks", choices);
        return tag;
    }

    static PlanDraft load(CompoundTag tag) {
        PlanDraft draft = new PlanDraft(tag.contains("Base") ? TrainPlan.load(tag.getCompound("Base")) : null,
                TrainPlan.load(tag.getCompound("Plan")), tag.contains("Line") ? RoutePlan.load(tag.getCompound("Line")) : null);
        draft.baseLine = tag.contains("BaseLine") ? RoutePlan.load(tag.getCompound("BaseLine")) : null;
        draft.seed = tag.getLong("Seed");
        CompoundTag versions = tag.getCompound("Watched"), choices = tag.getCompound("Picks");
        for (String id : versions.getAllKeys()) draft.watched.put(id, versions.getInt(id));
        for (String n : choices.getAllKeys()) draft.picks.put(Integer.parseInt(n), choices.getString(n));
        return draft;
    }
}
