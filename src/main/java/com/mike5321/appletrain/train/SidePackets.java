package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Never sends inventories, entity NBT, workshop locations or the private template catalogue. */
final class SidePackets {
    private final Map<UUID, Long> seen = new HashMap<>();

    void clear() { seen.clear(); }
    void forget(UUID id) { seen.remove(id); }

    private static boolean atCrossing(ServerPlayer player, SideRun s) {
        return !player.isSpectator() && player.position().distanceToSqr(s.main.position().getCenter()) < 32 * 32;
    }

    static void acknowledge(ServerPlayer player, long generation, String vehicle) {
        TrainRun run = TrainService.active(player.serverLevel());
        if (run == null || run.side == null) return;
        SideRun s = run.side;
        if (s.phase == SideRun.Phase.WAITING && generation == s.generation && vehicle.equals(s.vehicle.id().toString())
                && atCrossing(player, s)) s.ready.add(player.getUUID());
    }

    boolean ready(ServerLevel world, SideRun s) {
        for (ServerPlayer p : world.players()) {
            if (atCrossing(p, s) && (!s.ready.contains(p.getUUID())
                    || !StationService.sent(p, new ChunkPos(s.guest.position()))
                    || !StationService.sent(p, new ChunkPos(s.main.position())))) return false;
        }
        return true;
    }

    private static ListTag model(SideRun s) {
        ListTag cars = new ListTag();
        for (int i = 0; i < s.cars.size(); i++) {
            var car = s.cars.get(i);
            var copy = s.copies.get(i);
            CompoundTag entry = new CompoundTag();
            entry.putString("Id", car.id().toString());
            entry.putLong("Version", s.visual);
            entry.putLong("Min", car.box().min().asLong());
            entry.putInt("Length", car.box().length());
            entry.putInt("Height", car.box().height());
            entry.putInt("Width", car.box().width());
            ListTag parts = new ListTag();
            for (int offset = 0; offset < copy.states.length; offset += SceneBlocks.SLICE) {
                CompoundTag part = new CompoundTag();
                part.putInt("Offset", offset);
                part.putLong("Version", s.visual);
                SceneBlocks.encode(part, copy.states, offset);
                parts.add(part);
            }
            entry.put("Parts", parts);
            cars.add(entry);
        }
        return cars;
    }

    void tick(ServerLevel level, TrainRun run, SideRun s, boolean changed) {
        boolean moving = s.phase == SideRun.Phase.APPROACH || s.phase == SideRun.Phase.DEPARTING;
        if (!changed && level.getGameTime() % (moving ? 2 : 8) != 0) return;
        CompoundTag packet = new CompoundTag();
        packet.putUUID("Run", run.id);
        packet.putUUID("Vehicle", s.vehicle.id());
        packet.putString("Stage", s.phase.name());
        packet.putLong("Generation", s.generation);
        packet.putLong("Tick", level.getGameTime());
        packet.putLong("Visual", s.visual);
        packet.putInt("Speed", s.speed);
        packet.putInt("Offset", s.offset);
        packet.putFloat("Health", s.health);
        packet.putBoolean("Model", s.model());
        packet.putLong("Main", s.main.position().asLong());
        packet.putLong("Guest", s.guest.position().asLong());
        packet.putString("Warning", s.warning);
        CompoundTag full = null;
        for (ServerPlayer p : level.players()) {
            if (Math.abs(p.getX() - s.main.position().getX()) > 192 || Math.abs(p.getZ() - s.main.position().getZ()) > 96
                    || Math.abs(p.getY() - s.main.position().getY()) > 96) {
                forget(p.getUUID());
                continue;
            }
            if (!s.model()) forget(p.getUUID());
            if (s.model() && seen.getOrDefault(p.getUUID(), 0L) != s.visual) {
                if (full == null) {
                    full = packet.copy();
                    full.put("Cars", model(s));
                }
                TrainControl.reply(p, "Side", full);
                seen.put(p.getUUID(), s.visual);
            } else TrainControl.reply(p, "Side", packet);
        }
    }
}
