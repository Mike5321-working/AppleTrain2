package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.network.TrunkView.Prop;
import com.mike5321.appletrain.state.world.TrunkPiece.Position;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Exactly one real stack or one outstanding receipt per piece. Grabbing never issues a stack. */
final class TrunkContents {
    private static final String RECEIPT = "appletrain_trunk";
    private final List<Piece> pieces = new ArrayList<>();
    private int next;

    static final class Piece {
        final TrunkPiece type;
        Position rest;
        Position drag;
        UUID holder;
        String hand = "";
        int order;
        int height;
        ItemStack stack;
        UUID ticket;

        Piece(TrunkPiece type, String room) {
            this.type = type;
            rest = new Position(type.x, type.z, type.angle);
            stack = type.create(room);
            order = type.ordinal();
        }

        void clearHand() {
            holder = null;
            drag = null;
            hand = "";
        }

        Prop view() {
            Position p = drag == null ? rest : drag;
            return new Prop(p.x(), p.z(), p.angle(), drag == null ? height : 188, stack.isEmpty(), hand);
        }
    }

    TrunkContents(String room) {
        for (TrunkPiece type : TrunkPiece.ALL) pieces.add(new Piece(type, room));
        next = pieces.size();
    }

    Piece get(int i) { return pieces.get(i); }

    Piece held(UUID id) {
        for (Piece p : pieces) if (id.equals(p.holder)) return p;
        return null;
    }

    private int arrange(boolean includeHeld) {
        List<Piece> resting = pieces.stream().filter(p -> !p.stack.isEmpty() && (includeHeld || p.holder == null))
                .sorted(Comparator.comparingInt(p -> p.order)).toList();
        int top = 0;
        for (Piece p : resting) {
            p.height = 0;
            for (Piece lower : resting) {
                if (lower == p) break;
                if (p.type.overlaps(p.rest, lower.type, lower.rest)) {
                    p.height = Math.max(p.height, lower.height + lower.type.height + 2);
                }
            }
            top = Math.max(top, p.height + p.type.height);
        }
        return top;
    }

    List<Prop> snapshot() {
        arrange(false);
        return pieces.stream().map(Piece::view).toList();
    }

    void release(Piece p, Position pos) {
        Position old = p.rest;
        int order = p.order;
        p.clearHand();
        p.order = next++;
        p.rest = pos;
        // Other hands can still cancel back to their last resting positions.
        if (arrange(true) > 231) {
            p.rest = old;
            p.order = order;
        }
    }

    boolean take(ServerPlayer player, Piece p) {
        p.clearHand();
        var inventory = player.getInventory();
        int slot = inventory.getFreeSlot();
        if (slot < 0 || slot >= 9 || p.stack.isEmpty()) return false;
        p.ticket = UUID.randomUUID();
        p.stack.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY,
                d -> d.update(tag -> tag.putUUID(RECEIPT, p.ticket)));
        inventory.setItem(slot, p.stack);
        inventory.setChanged();
        p.stack = ItemStack.EMPTY;
        p.order = next++;
        return true;
    }

    int putBack(ServerPlayer player, String room) {
        var inventory = player.getInventory();
        for (Piece p : pieces.stream().filter(p -> p.ticket != null)
                .sorted(Comparator.comparingInt((Piece p) -> p.order).reversed()).toList()) {
            for (int i = 0; i < inventory.items.size(); i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack.isEmpty() || !stack.has(DataComponents.CUSTOM_DATA)) continue;
                CompoundTag tag = stack.get(DataComponents.CUSTOM_DATA).copyTag();
                if (!tag.hasUUID(RECEIPT) || !p.ticket.equals(tag.getUUID(RECEIPT))
                        || !stack.is(p.type.create(room).getItem())) continue;
                p.stack = inventory.removeItem(i, 1);
                inventory.setChanged();
                p.ticket = null;
                p.order = next++;
                if (arrange(true) > 231) findSpace(p);
                return p.type.ordinal();
            }
        }
        return -1;
    }

    private void findSpace(Piece p) {
        for (int x = 80; x <= 1120; x += 65) {
            for (int z = 60; z <= 580; z += 65) {
                p.rest = p.type.fit(x, z, p.type.angle);
                if (arrange(true) <= 231) return;
            }
        }
        p.rest = new Position(p.type.x, p.type.z, p.type.angle);
    }

    CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag result = new CompoundTag();
        ListTag list = new ListTag();
        for (Piece p : pieces) {
            CompoundTag entry = new CompoundTag();
            entry.putInt("x", p.rest.x());
            entry.putInt("z", p.rest.z());
            entry.putInt("angle", p.rest.angle());
            entry.putInt("order", p.order);
            if (p.ticket != null) entry.putUUID("ticket", p.ticket);
            else entry.put("stack", p.stack.save(registries));
            list.add(entry);
        }
        result.put("pieces", list);
        return result;
    }

    void load(HolderLookup.Provider registries, CompoundTag tag) {
        ListTag list = tag.getList("pieces", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), pieces.size()); i++) {
            CompoundTag entry = list.getCompound(i);
            Piece p = pieces.get(i);
            p.rest = p.type.fit(entry.getInt("x"), entry.getInt("z"), entry.getInt("angle"));
            p.order = entry.getInt("order");
            next = Math.max(next, p.order + 1);
            if (entry.hasUUID("ticket")) {
                p.ticket = entry.getUUID("ticket");
                p.stack = ItemStack.EMPTY;
            } else {
                p.stack = ItemStack.parseOptional(registries, entry.getCompound("stack"));
            }
        }
    }
}
