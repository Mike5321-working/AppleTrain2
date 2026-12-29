package com.mike5321.appletrain.train;

import com.mike5321.appletrain.train.RoutePlan.Zone;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** The frozen order, not the draft. Increasing mileage travels towards world -X. */
public record Itinerary(String name, RoutePlan.Mode mode, List<Segment> segments, List<Zone> zones, List<Visit> visits) {
    public static final Itinerary EMPTY = new Itinerary("", RoutePlan.Mode.FIXED, List.of());

    public Itinerary(String name, RoutePlan.Mode mode, List<Segment> segments) {
        this(name, mode, segments, List.of(), List.of());
    }

    public Itinerary {
        segments = List.copyOf(segments);
        zones = List.copyOf(zones);
        visits = List.copyOf(visits);
        if (mode == RoutePlan.Mode.EVENT) {
            RoutePlan.checkZones(zones, segments.size());
            if (visits.isEmpty()) visits = List.of(new Visit(0, 0, 0));
            long previous = -1;
            for (Visit visit : visits) {
                if (visit.zone < 0 || visit.zone >= zones.size() || visit.at <= previous || visit.lap < 0) {
                    throw new IllegalArgumentException("分区切换记录无效");
                }
                previous = visit.at;
            }
        } else if (!zones.isEmpty() || !visits.isEmpty()) throw new IllegalArgumentException("线路类型与分区不匹配");
    }

    public record Segment(List<String> layers, int start, int end, int stop) {
        public Segment { layers = List.copyOf(layers); }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.put("Layers", TrainTags.strings(layers));
            tag.putInt("Start", start);
            tag.putInt("End", end);
            tag.putInt("Stop", stop);
            return tag;
        }

        static Segment load(CompoundTag tag) {
            return new Segment(TrainTags.strings(tag, "Layers"), tag.getInt("Start"), tag.getInt("End"), tag.getInt("Stop"));
        }
    }

    public record Occurrence(Segment segment, int index, long lap, long offset) {
        public long end() { return offset + segment.end; }
        public long start() { return offset + segment.start; }
        public long stop() { return offset + segment.stop; }
        public double x(double headX, double distance) { return headX + (distance - end()); }
    }

    public int length() { return segments.isEmpty() ? 0 : segments.getLast().end; }
    public boolean loops() { return mode == RoutePlan.Mode.INFINITE || event() && leg(visits.getLast()).period() > 0; }
    public boolean event() { return mode == RoutePlan.Mode.EVENT; }

    /** An explicit switch. A visit plays consecutive one-shot zones up to the first loop or terminus. */
    public record Visit(long at, int zone, long lap) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("At", at);
            t.putInt("Zone", zone);
            t.putLong("Lap", lap);
            return t;
        }
        static Visit load(CompoundTag t) { return new Visit(t.getLong("At"), t.getInt("Zone"), t.getLong("Lap")); }
    }

    private record Leg(Visit visit, int first, int end, int repeat, long offset, int period, long boundary) {
        long turns(long distance) {
            return period == 0 ? 0 : Math.max(0, 1 + Math.floorDiv(distance - boundary, period));
        }
    }

    private Leg leg(Visit visit) {
        int i = visit.zone;
        while (i + 1 < zones.size() && !zones.get(i).loops()) i++;
        int first = zones.get(visit.zone).first();
        int end = i + 1 == zones.size() ? segments.size() : zones.get(i + 1).first();
        int repeat = zones.get(i).repeat();
        int finish = segments.get(end - 1).end;
        long offset = visit.at - segments.get(first).start;
        return new Leg(visit, first, end, repeat, offset,
                repeat < 0 ? 0 : finish - segments.get(repeat).start, offset + finish);
    }

    private Leg active(long distance) {
        for (Visit v : visits.reversed()) if (distance >= v.at) return leg(v);
        return leg(visits.getFirst());
    }

    public Zone zoneAt(int index) {
        for (Zone zone : zones.reversed()) if (zone.first() <= index) return zone;
        throw new IllegalArgumentException("该片段没有分区");
    }

    private Occurrence occurrence(long distance) {
        Leg leg = active(distance);
        long turns = leg.turns(distance);
        long offset = leg.offset + turns * leg.period;
        if (distance < leg.visit.at) {
            // The first loop also fills the view behind a train longer than the loop.
            if (leg.repeat == leg.first) {
                turns = Math.floorDiv(distance - leg.visit.at, leg.period);
                offset += turns * leg.period;
            } else {
                Segment s = segments.get(leg.first);
                offset += Math.floorDiv(distance - leg.visit.at, s.end - s.start) * (s.end - s.start);
            }
        }
        int index = Math.min(leg.end - 1, rawIndex(distance - offset));
        return new Occurrence(segments.get(index), index, leg.visit.lap + turns, offset);
    }

    /** Only splice at a zone boundary, outside the 144 m station approach. Never move an already passed section. */
    Itinerary switchTo(String id, long distance, java.util.function.Function<String, TrainTemplate.Scenery> scenery) {
        if (!event()) throw new IllegalStateException("请先在 K 的线路中设置事件分区");
        int target = -1;
        for (int i = 0; i < zones.size(); i++) if (zones.get(i).id().equals(id)) target = i;
        if (target < 0) throw new IllegalArgumentException("未知分区 " + id);
        Visit latest = visits.getLast();
        if (latest.at > distance) {
            if (latest.zone == target) return this;
            throw new IllegalStateException("已有切换等待执行");
        }
        int current = zones.indexOf(zoneAt(segmentAt(distance) - 1));
        if (current == target) return this;
        Zone source = zones.get(current);
        int end = current + 1 == zones.size() ? segments.size() : zones.get(current + 1).first();
        Segment outgoing = segments.get(end - 1);
        Segment incoming = segments.get(zones.get(target).first());
        if (!scenery.apply(outgoing.layers.getFirst()).exit().equals(scenery.apply(incoming.layers.getFirst()).entry())) {
            throw new IllegalArgumentException(source.id() + " 出口与 " + id + " 入口不匹配，请添加过渡片段");
        }
        long at = occurrence(distance).offset + outgoing.end;
        long earliest = distance + 145;
        if (at < earliest) {
            if (!source.loops()) throw new IllegalStateException("单次区即将结束，请提前切换或等待下一区");
            int period = outgoing.end - segments.get(source.repeat()).start;
            at += Math.ceilDiv(earliest - at, period) * period;
        }
        List<Visit> next = new ArrayList<>(visits);
        // Keep the longest train (512), maximum preload (512) and viewer margin (96) behind the head.
        while (next.size() > 1 && next.get(1).at < distance - 1152) next.removeFirst();
        next.add(new Visit(at, target, lap(at)));
        return new Itinerary(name, mode, segments, zones, next);
    }

    public long lap(long distance) { return event() ? occurrence(distance).lap : loops() ? Math.floorDiv(distance, length()) : 0; }

    /** Public segment numbers are one-based. At a finite terminus the last segment remains current. */
    public int segmentAt(long distance) {
        if (segments.isEmpty()) return 0;
        if (event()) return occurrence(distance).index + 1;
        return rawIndex(distance - lap(distance) * length()) + 1;
    }

    /** Zero-based catalogue index for the editor, before any looping. */
    public int rawIndex(long local) {
        int low = 0, high = segments.size() - 1;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (local < segments.get(mid).end) high = mid;
            else low = mid + 1;
        }
        return low;
    }

    /** Include the previous lap behind the tail. For a finite line, extend its first view behind the origin. */
    public List<Occurrence> window(long from, long to) {
        List<Occurrence> result = new ArrayList<>();
        if (segments.isEmpty() || from > to) return result;
        if (event()) {
            long limit = Math.min(to, terminus() - 1);
            while (from <= limit) {
                Occurrence part = occurrence(from);
                result.add(part);
                from = part.end();
            }
            return result;
        }
        if (!loops() && from < 0) {
            Segment first = segments.getFirst();
            for (long i = Math.floorDiv(from, first.end); i < 0 && i * first.end <= to; i++) {
                result.add(new Occurrence(first, 0, i, i * first.end));
            }
        }
        for (long lap = lap(from); lap <= lap(to); lap++) {
            long offset = lap * length();
            for (int i = 0; i < segments.size(); i++) {
                Segment segment = segments.get(i);
                if (offset + segment.start > to) break;
                if (offset + segment.end > from) result.add(new Occurrence(segment, i, lap, offset));
            }
        }
        return result;
    }

    public @Nullable Occurrence nextStation(long units) {
        if (segments.isEmpty()) return null;
        if (event()) {
            for (int i = 0; i < visits.size(); i++) {
                long until = i + 1 < visits.size() ? visits.get(i + 1).at : Long.MAX_VALUE;
                if (until <= units / 72) continue;
                Leg leg = leg(visits.get(i));
                Occurrence closest = null;
                for (int j = leg.first; j < leg.end; j++) {
                    Segment s = segments.get(j);
                    if (s.stop < 0) continue;
                    long stop = leg.offset + s.stop;
                    long turns = 0;
                    if (stop <= units / 72) {
                        if (leg.period == 0 || j < leg.repeat) continue;
                        turns = (units / 72 - stop) / leg.period + 1;
                        stop += turns * leg.period;
                    }
                    if (stop <= until && (closest == null || stop < closest.stop())) {
                        closest = new Occurrence(s, j, leg.visit.lap + turns, stop - s.stop);
                    }
                }
                if (closest != null) return closest;
            }
            return null;
        }
        long lap = lap(units / 72);
        for (long i = lap; i <= lap + (loops() ? 1 : 0); i++) {
            for (int j = 0; j < segments.size(); j++) {
                Segment s = segments.get(j);
                if (s.stop >= 0 && (i * length() + s.stop) * 72 > units) {
                    return new Occurrence(s, j, i, i * length());
                }
            }
        }
        return null;
    }

    public long terminus() {
        if (loops() || segments.isEmpty()) return Long.MAX_VALUE;
        return event() ? leg(visits.getLast()).boundary : length();
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.putString("Mode", mode.name());
        tag.put("Segments", TrainTags.write(segments, Segment::save));
        if (event()) {
            tag.put("Zones", TrainTags.write(zones, Zone::save));
            tag.put("Visits", TrainTags.write(visits, Visit::save));
        }
        return tag;
    }

    static Itinerary load(CompoundTag tag) {
        return new Itinerary(tag.getString("Name"), RoutePlan.Mode.valueOf(tag.getString("Mode")),
                TrainTags.read(tag, "Segments", Segment::load),
                TrainTags.read(tag, "Zones", Zone::load), TrainTags.read(tag, "Visits", Visit::load));
    }
}
