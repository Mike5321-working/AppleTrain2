package com.mike5321.appletrain.game;

import com.mike5321.appletrain.game.story.JourneyState;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.train.Workshop;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** One physical item per position (with stack preservation for bound Baiyu props), shared by client and server. */
public final class PassengerInventory {
    public static final int SIZE = 8;
    // A selection only. Never a storage slot. Allows empty-hand objectives with a full bag.
    public static final int EMPTY_HAND = SIZE;
    private PassengerInventory() {}

    public static boolean active(Player p) {
        if (p == null || p.isCreative() || p.isSpectator()
                || Workshop.is(p.level())
                || !p.level().hasData(ModAttachments.GAME_STATE)) return false;
        var game = p.level().getData(ModAttachments.GAME_STATE);
        return game.isRunning() && game.getRole(p) != null;
    }

    public static int maxAllowed(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        return JourneyState.boundItem(stack) ? stack.getMaxStackSize() : 1;
    }

    public static boolean visible(int index) {
        return index >= 0 && index < SIZE;
    }

    public static int free(Inventory inv) {
        for (int i = 0; i < SIZE; i++) if (inv.items.get(i).isEmpty()) return i;
        return -1;
    }

    /** Keep remainders on the ground or in the source container. */
    public static boolean insert(Inventory inv, int slot, ItemStack source) {
        int before = source.getCount();
        boolean bound = JourneyState.boundItem(source);
        while (!source.isEmpty()) {
            int target = slot == -1 ? free(inv) : slot;
            if (!visible(target) || !inv.items.get(target).isEmpty()) break;
            int take = bound ? Math.min(source.getCount(), source.getMaxStackSize()) : 1;
            ItemStack item = source.split(take);
            item.setPopTime(5);
            inv.items.set(target, item);
        }
        if (before == source.getCount()) return false;
        inv.setChanged();
        return true;
    }

    /** Also reconcile old saves and direct writes by other mods, without deleting items. */
    public static void reconcile(Player p) {
        if (!active(p)) return;
        Inventory inv = p.getInventory();
        if (!visible(inv.selected) && (inv.selected != EMPTY_HAND || !inv.getItem(EMPTY_HAND).isEmpty() || free(inv) >= 0)) {
            inv.selected = Math.max(0, free(inv));
            if (p instanceof ServerPlayer sp) sp.connection.send(new ClientboundSetCarriedItemPacket(inv.selected));
        }
        if (!(p instanceof ServerPlayer) || !p.isAlive()) return;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            int allowed = visible(i) ? maxAllowed(stack) : 0;
            if (stack.getCount() <= allowed) continue;
            ItemStack excess = inv.removeItem(i, stack.getCount() - allowed);
            insert(inv, -1, excess);
            if (!excess.isEmpty()) {
                if (JourneyState.boundItem(excess)) {
                    if (allowed == 0) inv.setItem(i, excess);
                    else inv.getItem(i).grow(excess.getCount());
                } else {
                    var drop = new ItemEntity(p.level(), p.getX(), p.getY(), p.getZ(), excess);
                    drop.setTarget(p.getUUID());
                    drop.setDefaultPickUpDelay();
                    if (!p.level().addFreshEntity(drop)) {
                        if (allowed == 0) inv.setItem(i, excess);
                        else inv.getItem(i).grow(excess.getCount());
                    }
                }
            }
            inv.setChanged();
        }
    }
}
