package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Operating timetable only. #N denotes N metres of open running, other entries are physical platforms.
 * The landscape is generated continuously from the odometer, even across timetable laps. */
public record RoutePlan(String name, Mode mode, List<String> steps, List<Zone> zones) {
    public enum Mode { FIXED, INFINITE, RANDOM, EVENT }

    /** Zero-based section indices. The next entry ends this zone. -1 means play through once. */
    public record Zone(String id, int first, int repeat) {
        public Zone {
            TrainTemplate.id(id);
            if (first < 0 || repeat < -1 || repeat >= 0 && repeat < first) {
                throw new IllegalArgumentException("请检查分区起点和循环起点");
            }
        }

        public boolean loops() { return repeat >= 0; }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Id", id);
            t.putInt("First", first);
            t.putInt("Repeat", repeat);
            return t;
        }

        static Zone load(CompoundTag t) {
            return new Zone(t.getString("Id"), t.getInt("First"), t.getInt("Repeat"));
        }
    }

    public RoutePlan(String name, Mode mode, List<String> steps) {
        this(name, mode, steps, List.of());
    }

    static void checkZones(List<Zone> zones, int count) {
        if (zones.isEmpty() || zones.getFirst().first != 0) throw new IllegalArgumentException("首区必须从第 1 段开始");
        Set<String> names = new LinkedHashSet<>();
        for (int i = 0; i < zones.size(); i++) {
            Zone zone = zones.get(i);
            if (!names.add(zone.id)) throw new IllegalArgumentException("分区重名 " + zone.id);
            int end = i + 1 == zones.size() ? count : zones.get(i + 1).first;
            if (zone.first >= end || zone.repeat >= end) throw new IllegalArgumentException(zone.id + " 分区或循环起点越界");
        }
    }

    public RoutePlan {
        TrainTemplate.id(name);
        steps = List.copyOf(steps);
        zones = List.copyOf(zones);
        if (!zones.isEmpty()) {
            if (mode != Mode.EVENT) throw new IllegalArgumentException("请先启用事件分区");
            checkZones(zones, steps.size());
        }
        if (steps.size() > 256) throw new IllegalArgumentException("线路最多 256 段");
    }

    public static final RoutePlan AUTOMATIC = new RoutePlan("自动线路", Mode.INFINITE, List.of("#960"));

    /** Convert old layered templates to distances before they leave the active catalogue.
     * Preserve stops and event boundaries. Scenery-only lines become unbounded. */
    RoutePlan migrate(Map<String, TrainTemplate> templates) {
        List<String> schedule = new ArrayList<>();
        boolean legacy = false;
        for (String step : steps) {
            if (step.startsWith("#")) {
                schedule.add(step);
                continue;
            }
            String platform = null;
            int metres = 320;
            for (String name : step.split("[+|]")) {
                TrainTemplate t = templates.get(name);
                if (t == null || t.isCar()) continue;
                metres = t.box().length();
                if (t.scenery().station()) {
                    platform = name;
                    break;
                }
            }
            String replacement = platform == null ? "#" + metres : platform;
            legacy |= !step.equals(replacement);
            schedule.add(replacement);
        }
        if (steps.isEmpty() || legacy && zones.isEmpty() && schedule.stream().allMatch(s -> s.startsWith("#"))) {
            return new RoutePlan(name, Mode.INFINITE, AUTOMATIC.steps);
        }
        return new RoutePlan(name, mode, schedule, zones);
    }

    public Set<String> references() {
        Set<String> ids = new LinkedHashSet<>();
        for (String step : steps) if (!step.startsWith("#")) ids.add(step);
        return ids;
    }

    public Itinerary resolve(Map<String, TrainTemplate> templates, long seed) {
        if (steps.isEmpty()) throw new IllegalArgumentException(name + " 无行车时刻表");
        List<Itinerary.Segment> segments = new ArrayList<>();
        int start = 0;
        for (String step : steps) {
            if (step.startsWith("#")) {
                int metres = Integer.parseInt(step.substring(1));
                if (metres < 1 || metres > 1_000_000) throw new IllegalArgumentException("无效里程");
                segments.add(new Itinerary.Segment(List.of(), start, start + metres, -1));
            } else {
                TrainTemplate t = templates.get(step);
                if (t == null || t.isCar() || !t.scenery().station()) throw new IllegalArgumentException("无效站台 " + step);
                int end = start + t.box().length();
                int stop = end - t.scenery().stopLine();
                if (stop <= start || stop > end) throw new IllegalArgumentException("停车线越界 " + step);
                segments.add(new Itinerary.Segment(List.of(step), start, end, stop));
            }
            start = segments.getLast().end();
        }
        return new Itinerary(name, mode, segments, zones, List.of());
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.putString("Mode", mode.name());
        tag.put("Steps", TrainTags.strings(steps));
        if (!zones.isEmpty()) tag.put("Zones", TrainTags.write(zones, Zone::save));
        return tag;
    }

    public static RoutePlan load(CompoundTag tag) {
        return new RoutePlan(tag.getString("Name"), Mode.valueOf(tag.getString("Mode")), TrainTags.strings(tag, "Steps"),
                TrainTags.read(tag, "Zones", Zone::load));
    }
}
