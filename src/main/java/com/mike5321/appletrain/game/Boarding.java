package com.mike5321.appletrain.game;

import com.mike5321.appletrain.network.LuggagePayload;
import com.mike5321.appletrain.state.world.RoundEndState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One per level. Only the clock is public, never the pending or delivered luggage. */
public final class Boarding {
    public static final int INTRO = 60;
    public static final int SELECTION = 600;
    public static final int CLOSING = 24;
    public static final int DURATION = INTRO + SELECTION + CLOSING;

    private final Map<UUID, Integer> bags = new HashMap<>();
    private final Map<UUID, LuggagePayload> results = new HashMap<>();
    private UUID session;
    private int ticks;

    public void begin(List<ServerPlayer> ready) {
        clear();
        session = UUID.randomUUID();
        ticks = DURATION;
        for (ServerPlayer player : ready) bags.put(player.getUUID(), 0);
    }

    public int ticks() {
        return ticks;
    }

    public void syncClock(int remaining) {
        ticks = remaining;
    }

    public boolean selecting() {
        return ticks > CLOSING && ticks <= CLOSING + SELECTION;
    }

    public void tick() {
        if (ticks > 0) --ticks;
    }

    public void invite(List<ServerPlayer> ready) {
        if (ticks <= CLOSING) return;
        for (ServerPlayer player : ready) {
            if (bags.putIfAbsent(player.getUUID(), 0) == null) open(player);
        }
    }

    public void open(ServerPlayer player) {
        Integer mask = bags.get(player.getUUID());
        if (ticks > 0 && mask != null) {
            PacketDistributor.sendToPlayer(player, new LuggagePayload(session, mask, false, false, true));
        }
    }

    public boolean choose(UUID player, UUID attempt, int mask) {
        return selecting() && attempt.equals(session) && Luggage.valid(mask) && bags.replace(player, mask) != null;
    }

    /** Always after inventory clearing, role equipment and map effects. */
    public void deliver(List<ServerPlayer> ready) {
        ticks = 0;
        if (session == null) return;
        session = null;
        Map<UUID, Integer> pending = new HashMap<>(bags);
        bags.clear();
        for (ServerPlayer player : ready) {
            int mask = pending.getOrDefault(player.getUUID(), 0);
            var inventory = player.getInventory();
            int packed = 0;
            for (Luggage option : Luggage.OPTIONS) {
                if (!option.in(mask)) continue;
                int slot = inventory.getFreeSlot();
                if (slot < 0 || slot >= 9) break;
                inventory.setItem(slot, option.stack());
                packed |= option.bit();
            }
            bags.put(player.getUUID(), packed);
        }
    }

    public void recordPersonalResult(UUID id, boolean won, boolean alive) {
        results.put(id, new LuggagePayload(id, bags.getOrDefault(id, 0), true, won, alive));
    }

    public void recordResult(RoundEndState round) {
        results.clear();
        for (var entry : round.getPlayers()) {
            UUID id = entry.player().getId();
            results.put(id, new LuggagePayload(id, bags.getOrDefault(id, 0), true, round.didWin(id), !entry.wasDead()));
        }
    }

    public void finish(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            var result = results.get(player.getUUID());
            if (result != null) PacketDistributor.sendToPlayer(player, result);
        }
        clear();
    }

    public void clear() {
        ticks = 0;
        session = null;
        bags.clear();
        results.clear();
    }
}
