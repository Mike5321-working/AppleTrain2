package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;

import java.util.Arrays;
import java.util.List;

/** Pure calculation shared by the control panel preview and the authoritative dispatch. */
public final class PowerDispatch {
    private PowerDispatch() {}
    public static final int MAX_DEVICES = 128;

    public enum Type {
        GENERATOR("发电机", 100), ALTERNATOR("发电组", 50), BATTERY("储能", 0),
        DRIVE("牵引", 40), LAMP("照明", 5), MEDICAL("医疗", 15), CAMERA("监控", 10),
        HEAT("供暖", 15), CRANE("吊机", 20);

        public final String label;
        public final int rating;
        Type(String label, int rating) { this.label = label; this.rating = rating; }
        public boolean source() { return this == GENERATOR || this == ALTERNATOR; }
        public boolean load() { return !source() && this != BATTERY; }
        public boolean adjustable() { return this == DRIVE || this == HEAT; }
        public boolean permits(int points) {
            return points == 0 || load() && points > 0 && (points == rating || adjustable() && points < rating);
        }
    }

    public enum Condition {
        OK("正常"), CUT("断路"), DAMAGED("设备故障"), GONE("已拆除"), BLACKOUT("临时停电");
        public final String text;
        Condition(String text) { this.text = text; }
    }

    public record Device(int car, String name, Type type, Condition condition) {
        public int need() { return type.load() && condition != Condition.GONE ? type.rating : 0; }
        public boolean available() { return condition == Condition.OK; }
        public String label() { return "#" + car + " " + type.label; }
        public String reason(int given, int out) {
            if (!available()) return condition.text;
            if (!type.load()) return "在线";
            if (given == 0) return "未分配";
            if (out == 0) return "供给不足";
            return out < given ? "限电" : out < type.rating ? "降档" : "运行";
        }
        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("Car", car);
            tag.putString("Name", name);
            tag.putString("Type", type.name());
            tag.putString("State", condition.name());
            return tag;
        }
        public static Device load(CompoundTag tag) {
            return new Device(tag.getInt("Car"), tag.getString("Name"), Type.valueOf(tag.getString("Type")),
                    Condition.valueOf(tag.getString("State")));
        }
    }

    public record Result(int generation, int reserve, int demand, int assigned, int used, int speed, int[] output) {
        public int supply() { return generation + reserve; }
        public int shortage() { return Math.max(0, assigned - supply()); }
    }

    /** Devices are registered in priority order. A motor or lamp that cannot start leaves its share available. */
    public static Result solve(List<Device> devices, int[] given, int stored, boolean discharge) {
        if (given.length != devices.size() || devices.size() > MAX_DEVICES) throw new IllegalArgumentException("设备列表已变化");
        int supply = 0, batteries = 0, demand = 0, assigned = 0;
        for (int i = 0; i < given.length; i++) {
            Device d = devices.get(i);
            if (given[i] > d.need() || !d.type.permits(given[i])) throw new IllegalArgumentException("分配无效 " + d.label());
            if (d.type.source() && d.available()) supply += d.type.rating;
            if (d.type == Type.BATTERY && d.available()) batteries++;
            demand += d.need();
            assigned += given[i];
        }
        int reserve = discharge ? Math.clamp(stored, 0, 20 * batteries) : 0;
        int free = supply + reserve, speed = 0;
        int[] output = new int[given.length];
        for (int i = 0; i < given.length; i++) {
            Device d = devices.get(i);
            if (!d.available()) continue;
            int points = d.type.adjustable() ? Math.min(given[i], free) : free >= given[i] ? given[i] : 0;
            if (d.type == Type.DRIVE) speed = Math.max(speed, 130 * points / d.type.rating);
            free -= points;
            output[i] = d.type.source() ? d.type.rating : points;
        }
        return new Result(supply, reserve, demand, assigned, supply + reserve - free, speed, output);
    }

    public static int[] preset(List<Device> devices, String mode) {
        if (mode.equals("off")) return new int[devices.size()];
        if (!List.of("all", "unload", "fast", "travel").contains(mode)) throw new IllegalArgumentException("未知分配方案");
        int[] values = devices.stream().mapToInt(Device::need).toArray();
        for (int i = 0; i < values.length; i++) {
            Type type = devices.get(i).type;
            if (mode.equals("travel") && type == Type.CRANE) values[i] = 0;
            if (mode.equals("unload") && type == Type.DRIVE) values[i] = Math.min(25, values[i]);
            if (mode.equals("fast")) {
                if (type == Type.CAMERA) values[i] = 0;
                if (type == Type.HEAT) values[i] = Math.min(10, values[i]);
            }
        }
        return values;
    }

    public static String encode(int[] values) {
        return Arrays.stream(values).mapToObj(Integer::toString).collect(java.util.stream.Collectors.joining(","));
    }
}
