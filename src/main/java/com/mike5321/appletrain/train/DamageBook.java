package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** A repair belongs to an instance, never to a template. Container contents never enter this log. */
final class DamageBook {
    enum Mode { PEACE, DRILL, HOSTILE }
    record Target(UUID vehicle, UUID car, BlockPos local) {
        static Target of(VehicleState v, CarInstance c, BlockPos local) {
            return new Target(v.id(), c.id(), local.immutable());
        }
        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("Vehicle", vehicle);
            tag.putUUID("Car", car);
            tag.putLong("Local", local.asLong());
            return tag;
        }
        static Target load(CompoundTag tag) {
            return new Target(tag.getUUID("Vehicle"), tag.getUUID("Car"), BlockPos.of(tag.getLong("Local")));
        }
    }
    record Loss(Target target, long version, BlockState[] original, CompoundTag door) {
        CompoundTag save() {
            CompoundTag tag = target.save();
            tag.putLong("Version", version);
            TemplateSnapshot.saveStates(tag, original);
            if (door != null) tag.put("Door", door);
            return tag;
        }
        static Loss load(CompoundTag tag) {
            return new Loss(Target.load(tag), tag.getLong("Version"), TemplateSnapshot.loadStates(tag),
                    tag.contains("Door") ? tag.getCompound("Door") : null);
        }
    }

    record Entry(UUID run, Target target, long version, long sequence, String action, int number, String template) {
        CompoundTag save() {
            CompoundTag tag = target.save();
            tag.putUUID("Run", run);
            tag.putLong("Source", version);
            tag.putLong("Sequence", sequence);
            tag.putString("Action", action);
            tag.putInt("Number", number);
            tag.putString("Template", template);
            return tag;
        }

        static Entry load(CompoundTag tag) {
            return new Entry(tag.getUUID("Run"), Target.load(tag), tag.getLong("Source"), tag.getLong("Sequence"),
                    tag.getString("Action"), tag.getInt("Number"), tag.getString("Template"));
        }

        String summary() {
            return "Δ" + sequence + " " + action + " #" + number + " " + template + " @" + target.local.toShortString()
                    + " · 原版 " + version + " · 载具 " + target.vehicle + " · 厢 " + target.car;
        }
    }

    Mode mode = Mode.PEACE;
    long sequence;
    final Map<Target, Loss> holes = new LinkedHashMap<>();
    final Deque<Entry> log = new ArrayDeque<>();
    final Map<UUID, Long> cooldown = new HashMap<>();

    void record(VehicleState vehicle, CarInstance car, BlockPos pos, String action) {
        if (log.size() >= 256) log.removeFirst();
        log.addLast(new Entry(vehicle.run(), Target.of(vehicle, car, pos), car.version(), ++sequence, action, car.number(), car.template()));
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("Mode", mode.name());
        t.putLong("Sequence", sequence);
        t.put("Loss", TrainTags.write(holes.values(), Loss::save));
        t.put("Log", TrainTags.write(log, Entry::save));
        return t;
    }

    static DamageBook load(CompoundTag t) {
        DamageBook book = new DamageBook();
        if (t.isEmpty()) return book;
        book.mode = Mode.valueOf(t.getString("Mode"));
        book.sequence = t.getLong("Sequence");
        book.log.addAll(TrainTags.read(t, "Log", Entry::load));
        for (var loss : TrainTags.read(t, "Loss", Loss::load)) book.holes.put(loss.target, loss);
        return book;
    }
}
