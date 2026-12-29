package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** The frozen order, not the draft. Increasing mileage travels towards world -X. */
public record Itinerary(String name, RoutePlan.Mode mode, List<Segment> segments) {
    public static final Itinerary EMPTY = new Itinerary("", RoutePlan.Mode.FIXED, List.of());

    public Itinerary {
        segments = List.copyOf(segments);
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
    public boolean loops() { return mode == RoutePlan.Mode.INFINITE; }

    public long lap(long distance) { return loops() ? Math.floorDiv(distance, length()) : 0; }

    /** Public segment numbers are one-based. At a finite terminus the last segment remains current. */
    public int segmentAt(long distance) {
        if (segments.isEmpty()) return 0;
        long local = distance - lap(distance) * length();
        int low = 0, high = segments.size() - 1;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (local < segments.get(mid).end) high = mid;
            else low = mid + 1;
        }
        return low + 1;
    }

    /** Include the previous lap behind the tail. For a finite line, extend its first view behind the origin. */
    public List<Occurrence> window(long from, long to) {
        List<Occurrence> result = new ArrayList<>();
        if (segments.isEmpty() || from > to) return result;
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

    public long terminus() { return loops() || segments.isEmpty() ? Long.MAX_VALUE : length(); }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.putString("Mode", mode.name());
        tag.put("Segments", TrainTags.write(segments, Segment::save));
        return tag;
    }

    static Itinerary load(CompoundTag tag) {
        return new Itinerary(tag.getString("Name"), RoutePlan.Mode.valueOf(tag.getString("Mode")),
                TrainTags.read(tag, "Segments", Segment::load));
    }
}
