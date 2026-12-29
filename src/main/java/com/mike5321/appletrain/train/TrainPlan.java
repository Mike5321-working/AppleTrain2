package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Immutable draft. Slots are one-based in the command API and on the train. */
public record TrainPlan(String name, int revision, BlockPos origin, List<Slot> slots, String route) {
    public TrainPlan {
        TrainTemplate.id(name);
        if (!route.isEmpty()) TrainTemplate.id(route);
        slots = List.copyOf(slots);
        if (slots.size() > 32) throw new IllegalArgumentException("每列车最多 32 个位置");
    }

    public record Slot(List<String> candidates, boolean locked) {
        public Slot(List<String> candidates) { this(candidates, false); }

        public Slot {
            candidates = List.copyOf(candidates);
            if (candidates.isEmpty() || candidates.size() > 16 || candidates.stream().distinct().count() != candidates.size()) {
                throw new IllegalArgumentException("每个位置需要 1–16 个不同的候选车厢");
            }
            candidates.forEach(TrainTemplate::id);
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.put("Candidates", TrainTags.strings(candidates));
            tag.putBoolean("Locked", locked);
            return tag;
        }
    }

    public TrainPlan set(int position, List<String> candidates) {
        if (position < 1 || position > slots.size() + 1) throw new IllegalArgumentException("请依次设置位置，下一个为 " + (slots.size() + 1));
        List<Slot> copy = new ArrayList<>(slots);
        Slot slot = new Slot(candidates);
        if (position > slots.size()) copy.add(slot);
        else {
            if (slots.get(position - 1).locked()) throw new IllegalStateException("位置 #" + position + " 已锁定");
            copy.set(position - 1, slot);
        }
        return new TrainPlan(name, revision + 1, origin, copy, route);
    }

    public TrainPlan toggleLock(int position) {
        if (position < 1 || position > slots.size()) throw new IllegalArgumentException("位置编号超出范围");
        List<Slot> copy = new ArrayList<>(slots);
        Slot slot = copy.get(position - 1);
        copy.set(position - 1, new Slot(slot.candidates, !slot.locked));
        return new TrainPlan(name, revision + 1, origin, copy, route);
    }

    public TrainPlan move(int position, int destination) {
        if (position < 1 || position > slots.size() || destination < 0 || destination > slots.size()) {
            throw new IllegalArgumentException("位置编号超出范围");
        }
        List<Slot> copy = new ArrayList<>(slots);
        int end = destination == 0 ? slots.size() : destination;
        for (int n = Math.min(position, end); n <= Math.max(position, end); n++) {
            if (slots.get(n - 1).locked()) throw new IllegalStateException("操作会移动锁定的 #" + n);
        }
        Slot slot = copy.remove(position - 1);
        if (destination > 0) copy.add(destination - 1, slot);
        return new TrainPlan(name, revision + 1, origin, copy, route);
    }

    public List<String> draw(long seed) {
        if (slots.isEmpty()) throw new IllegalArgumentException(name + " 无车厢");
        Random random = new Random(seed);
        return slots.stream().map(s -> s.candidates.get(random.nextInt(s.candidates.size()))).toList();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.putInt("Revision", revision);
        tag.putLong("Origin", origin.asLong());
        tag.putString("Route", route);
        tag.put("Slots", TrainTags.write(slots, Slot::save));
        return tag;
    }

    public static TrainPlan load(CompoundTag tag) {
        return new TrainPlan(tag.getString("Name"), tag.getInt("Revision"), BlockPos.of(tag.getLong("Origin")),
                TrainTags.read(tag, "Slots", s -> new Slot(TrainTags.strings(s, "Candidates"), s.getBoolean("Locked"))), tag.getString("Route"));
    }
}
