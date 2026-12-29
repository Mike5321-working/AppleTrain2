package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** A step is one or more layers joined by '+'. Random routes may use '|' between alternatives. */
public record RoutePlan(String name, Mode mode, List<String> steps) {
    public enum Mode { FIXED, INFINITE, RANDOM }

    public RoutePlan {
        TrainTemplate.id(name);
        steps = List.copyOf(steps);
        if (steps.size() > 256) throw new IllegalArgumentException("线路最多 256 段");
    }

    public Set<String> references() {
        Set<String> ids = new LinkedHashSet<>();
        for (String step : steps) ids.addAll(Arrays.asList(step.split("[+|]", -1)));
        return ids;
    }

    void validateStep(String step, Map<String, TrainTemplate> templates) {
        String[] alternatives = step.split("\\|", -1);
        if (alternatives.length > 16) throw new IllegalArgumentException("每段最多 16 个候选");
        for (String option : alternatives) Option.parse(option, templates);
    }

    /** Validate every path before drawing. A bad branch must not be masked by a lucky seed. */
    public Itinerary resolve(Map<String, TrainTemplate> templates, long seed) {
        if (steps.isEmpty()) throw new IllegalArgumentException(name + " 没有线路片段");
        List<List<Option>> options = new ArrayList<>();
        List<Option> previous = List.of();
        for (String step : steps) {
            String[] alternatives = step.split("\\|", -1);
            if (alternatives.length > 16 || alternatives.length > 1 && mode != Mode.RANDOM) {
                throw new IllegalArgumentException("仅随机线路可设候选，每段最多 16 项 " + step);
            }
            List<Option> current = Arrays.stream(alternatives).map(s -> Option.parse(s, templates)).toList();
            if (!previous.isEmpty()) {
                for (Option before : previous) {
                    if (current.stream().noneMatch(next -> before.exit.equals(next.entry))) {
                        throw new IllegalArgumentException(name + " 第 " + options.size() + " 段 " + before.layers + " 出口 " + before.exit + " 无法接入 " + step);
                    }
                }
                for (Option after : current) {
                    if (previous.stream().noneMatch(before -> before.exit.equals(after.entry))) {
                        throw new IllegalArgumentException(name + " 入口不可达 " + after.layers + " (" + after.entry + ")");
                    }
                }
            }
            options.add(current);
            previous = current;
        }
        if (mode == Mode.INFINITE && !previous.getFirst().exit.equals(options.getFirst().getFirst().entry)) {
            throw new IllegalArgumentException(name + " 末段无法接回首段");
        }
        Random random = new Random(seed);
        List<Itinerary.Segment> segments = new ArrayList<>();
        int start = 0;
        String seam = null;
        for (List<Option> step : options) {
            String required = seam;
            List<Option> valid = step.stream().filter(c -> required == null || required.equals(c.entry)).toList();
            Option selected = valid.get(random.nextInt(valid.size()));
            int end = start + selected.length;
            segments.add(new Itinerary.Segment(selected.layers, start, end, selected.line < 0 ? -1 : end - selected.line));
            seam = selected.exit;
            start = end;
        }
        return new Itinerary(name, mode, segments);
    }

    private record Option(List<String> layers, int length, String entry, String exit, int line) {
        static Option parse(String text, Map<String, TrainTemplate> templates) {
            List<String> layers = List.of(text.split("\\+", -1));
            Set<TrainTemplate.Layer> present = EnumSet.noneOf(TrainTemplate.Layer.class);
            int length = 0;
            String entry = "", exit = "";
            int line = -1;
            for (String id : layers) {
                TrainTemplate template = templates.get(id);
                if (template == null || template.isCar()) throw new IllegalArgumentException("景物不存在 " + id);
                TrainTemplate.Scenery scene = template.scenery();
                TrainBox box = template.box();
                if (!present.add(scene.layer()) || scene.layer() == TrainTemplate.Layer.SLICE
                        && layers.stream().anyMatch(other -> !other.equals(id) && templates.get(other) != null
                        && !templates.get(other).isCar() && templates.get(other).scenery().layer() != TrainTemplate.Layer.TRACK)) {
                    throw new IllegalArgumentException("同层重复或完整切片与普通窗景重叠 " + text);
                }
                if (length != 0 && (length != box.length() || !entry.equals(scene.entry()) || !exit.equals(scene.exit()))) {
                    throw new IllegalArgumentException("同段各层长度或接缝不一致 " + text);
                }
                length = box.length();
                entry = scene.entry();
                exit = scene.exit();
                if (scene.station()) {
                    line = scene.stopLine();
                    if (line < 0 || line >= length) throw new IllegalArgumentException("停车线越界 " + id);
                }
                if (Math.abs((long) scene.centerZ()) > 512 || Math.abs((long) scene.baseY()) > 256) {
                    throw new IllegalArgumentException("景物基准偏移过大 " + id);
                }
            }
            return new Option(layers, length, entry, exit, line);
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.putString("Mode", mode.name());
        tag.put("Steps", TrainTags.strings(steps));
        return tag;
    }

    public static RoutePlan load(CompoundTag tag) {
        return new RoutePlan(tag.getString("Name"), Mode.valueOf(tag.getString("Mode")), TrainTags.strings(tag, "Steps"));
    }
}
