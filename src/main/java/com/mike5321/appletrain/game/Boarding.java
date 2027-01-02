package com.mike5321.appletrain.game;

import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.network.LuggagePayload;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One per level. Only the clock is public, never the pending or delivered luggage. */
public final class Boarding {
    public static final int INTRO = 60;
    public static final int SELECTION = 160;
    public static final int CLOSING = 24;
    public static final int DURATION = INTRO + SELECTION + CLOSING;

    private final Map<UUID, Integer> bags = new HashMap<>();
    private final Map<UUID, LuggagePayload> results = new HashMap<>();
    // An opaque receipt survives slot swaps but does not expose a passenger's UUID.
    private static final String RECEIPT = "appletrain:packed";
    private final Map<UUID, UUID> receipts = new HashMap<>();
    private UUID session;
    private int ticks;
    private int localPacked;
    private UUID localReceipt;

    public int packed(UUID id) {
        return receipts.containsKey(id) ? bags.getOrDefault(id, 0) : 0;
    }

    private static boolean matchesReceipt(UUID token, ItemStack stack) {
        if (token == null || !stack.has(DataComponents.CUSTOM_DATA)) return false;
        var data = stack.get(DataComponents.CUSTOM_DATA).copyTag();
        return data.hasUUID(RECEIPT) && token.equals(data.getUUID(RECEIPT));
    }

    // Only confirmed deliveries are durable. Never persist a pending selection.
    public void saveDeliveries(CompoundTag tag) {
        ListTag entries = new ListTag();
        receipts.forEach((id, token) -> {
            CompoundTag row = new CompoundTag();
            row.putUUID("Player", id);
            row.putUUID("Receipt", token);
            row.putInt("Packed", packed(id));
            entries.add(row);
        });
        if (!entries.isEmpty()) tag.put("Deliveries", entries);
    }

    public void loadDeliveries(CompoundTag tag) {
        receipts.clear();
        bags.clear();
        for (Tag entry : tag.getList("Deliveries", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            if (!row.hasUUID("Player") || !row.hasUUID("Receipt") || !Luggage.valid(row.getInt("Packed"))) continue;
            UUID id = row.getUUID("Player");
            receipts.put(id, row.getUUID("Receipt"));
            bags.put(id, row.getInt("Packed"));
        }
    }

    public void writePrivate(CompoundTag tag, UUID id) {
        if (receipts.containsKey(id)) {
            tag.putUUID("BagReceipt", receipts.get(id));
            tag.putInt("Packed", packed(id));
        }
    }

    public void readPrivate(CompoundTag tag) {
        localReceipt = tag.hasUUID("BagReceipt") ? tag.getUUID("BagReceipt") : null;
        localPacked = localReceipt == null ? 0 : tag.getInt("Packed");
    }

    public int localPacked() { return localPacked; }
    public boolean localOrigin(ItemStack stack) { return matchesReceipt(localReceipt, stack); }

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

    public boolean invited(UUID player) {
        return session != null && bags.containsKey(player);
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
            UUID receipt = UUID.randomUUID();
            receipts.put(player.getUUID(), receipt);
            // Room keys and letters were issued before the optional energy-budget items.
            // Never alter bound Baiyu story stacks because JourneyLedger validates exact DataComponents.
            if (PassengerInventory.active(player)) {
                for (int i = 0; i < PassengerInventory.SIZE; i++) {
                    ItemStack issued = inventory.getItem(i);
                    if (!issued.isEmpty() && !JourneyState.boundItem(issued)) {
                        CustomData.update(DataComponents.CUSTOM_DATA, issued,
                                data -> data.putUUID(RECEIPT, receipt));
                    }
                }
            }
            for (Luggage option : Luggage.OPTIONS) {
                if (!option.in(mask)) continue;
                int slot = inventory.getFreeSlot();
                if (slot < 0 || slot >= (PassengerInventory.active(player) ? PassengerInventory.SIZE : 9)) break;
                ItemStack stack = option.stack();
                CustomData.update(DataComponents.CUSTOM_DATA, stack, data -> data.putUUID(RECEIPT, receipt));
                inventory.setItem(slot, stack);
                packed |= option.bit();
            }
            bags.put(player.getUUID(), packed);
            player.inventoryMenu.broadcastChanges();
        }
    }

    public void recordPersonalResult(UUID id, boolean won, boolean alive) {
        results.put(id, new LuggagePayload(id, bags.getOrDefault(id, 0), true, won, alive));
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
        receipts.clear();
        localReceipt = null;
        localPacked = 0;
    }
}
