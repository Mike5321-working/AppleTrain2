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

    void bind(@Nullable RoutePlan route) {
        baseLine = line = route;
        plan = new TrainPlan(plan.name(), plan.revision() + 1, plan.origin(), plan.slots(), route == null ? "" : route.name());
    }

    void editLine(TrainData data, String action, List<String> args) {
        if (action.equals("loop")) {
            if (line != null) throw new IllegalStateException("已有线路，请在“线路编辑”中修改");
            String id = TrainTemplate.id(args.getFirst());
            if (data.routes.containsKey(id)) throw new IllegalArgumentException("已有同名线路 " + id);
            TrainTemplate scene = data.template(args.get(1), false);
            if (scene.scenery().station()) throw new IllegalArgumentException("站台请在“线路编辑”中加入");
            // Validate the complete loop before changing the draft or its watched templates.
            RoutePlan loop = new RoutePlan(id, RoutePlan.Mode.INFINITE, List.of(scene.name()));
            loop.resolve(data.templates, seed);
            bind(loop);
            baseLine = null;
            return;
        }
        if (action.equals("route")) {
            bind(args.getFirst().isEmpty() ? null : data.route(args.getFirst()));
            return;
        }
        if (action.equals("line") || action.equals("lineCopy")) {
            String id = TrainTemplate.id(args.getFirst());
            if (data.routes.containsKey(id)) throw new IllegalArgumentException("已有同名线路 " + id);
            bind(action.equals("lineCopy") && line != null ? new RoutePlan(id, line.mode(), line.steps(), line.zones())
                    : new RoutePlan(id, RoutePlan.Mode.FIXED, List.of()));
            baseLine = null;
            return;
        }
        if (line == null) throw new IllegalStateException("请先选择或新建线路");
        List<String> steps = new ArrayList<>(line.steps());
        RoutePlan.Mode mode = line.mode();
        var zones = new ArrayList<>(line.zones());
        switch (action) {
            case "mode" -> {
                mode = RoutePlan.Mode.valueOf(args.getFirst());
                if (mode != RoutePlan.Mode.EVENT) zones.clear();
            }
            case "zone" -> {
                if (mode != RoutePlan.Mode.EVENT) throw new IllegalStateException("请先启用事件分区");
                int first = Integer.parseInt(args.get(1)) - 1;
                int repeat = -1;
                if (!args.get(2).equals("once")) {
                    repeat = Integer.parseInt(args.get(2)) - 1;
                    if (repeat < 0) throw new IllegalArgumentException("循环起始段从 1 开始");
                }
                zones.removeIf(z -> z.first() == first);
                zones.add(new RoutePlan.Zone(args.getFirst(), first, repeat));
                zones.sort(java.util.Comparator.comparingInt(RoutePlan.Zone::first));
            }
            case "mergeZone" -> {
                int first = Integer.parseInt(args.getFirst()) - 1;
                if (first <= 0 || !zones.removeIf(z -> z.first() == first)) throw new IllegalArgumentException("请选择要并入前区的分区");
            }
            case "step" -> {
                int i = Integer.parseInt(args.getFirst());
                String op = args.get(1);
                String layer = data.template(args.get(2), false).name();
                if (op.equals("insert")) {
                    steps.add(i, layer);
                    zones.replaceAll(z -> new RoutePlan.Zone(z.id(), z.first() > i ? z.first() + 1 : z.first(),
                            z.repeat() > i ? z.repeat() + 1 : z.repeat()));
                }
                else if (op.equals("replace")) steps.set(i, layer);
                else if (op.equals("layer") || op.equals("choice")) {
                    String value = steps.get(i) + (op.equals("layer") ? "+" : "|") + layer;
                    if (op.equals("choice") && mode != RoutePlan.Mode.RANDOM) throw new IllegalArgumentException("请先切换到随机线路");
                    new RoutePlan(line.name(), mode, List.of(value)).validateStep(value, data.templates);
                    steps.set(i, value);
                } else throw new IllegalArgumentException("无效的片段操作");
            }
            case "stepMove" -> {
                int from = Integer.parseInt(args.getFirst());
                int to = Integer.parseInt(args.get(1));
                String value = steps.remove(from);
                if (to >= 0) steps.add(to, value);
                else if (steps.isEmpty()) zones.clear();
                else zones.replaceAll(z -> new RoutePlan.Zone(z.id(), z.first() > from ? z.first() - 1 : z.first(),
                        z.repeat() > from ? z.repeat() - 1 : z.repeat()));
            }
            default -> throw new IllegalArgumentException("未知线路操作");
        }
        if (mode == RoutePlan.Mode.EVENT && zones.isEmpty() && !steps.isEmpty()) {
            zones.add(new RoutePlan.Zone("start", 0, 0));
        }
        RoutePlan result = new RoutePlan(line.name(), mode, steps, zones);
        if (steps.stream().mapToInt(String::length).sum() > 48_000) throw new IllegalStateException("线路过长，请简化候选");
        line = result;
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
            default -> editLine(data, action, args);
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
