package com.mike5321.appletrain.api.event;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.NotNull;

/**
 * Fired on {@link NeoForge#EVENT_BUS} to determine whether an {@link ItemStack} should be dropped
 * from a player's inventory when they are eliminated.
 */
public class ShouldDropOnDeathEvent extends Event {
    private final ItemStack stack;
    private final Player victim;
    private boolean shouldDrop = false;

    public ShouldDropOnDeathEvent(@NotNull ItemStack stack, @NotNull Player victim) {
        this.stack = stack;
        this.victim = victim;
    }

    public @NotNull ItemStack getStack() {
        return this.stack;
    }

    public @NotNull Player getVictim() {
        return this.victim;
    }

    public boolean shouldDrop() {
        return this.shouldDrop;
    }

    public void setShouldDrop(boolean shouldDrop) {
        this.shouldDrop = shouldDrop;
    }

    public static boolean check(@NotNull ItemStack stack, @NotNull Player victim) {
        ShouldDropOnDeathEvent event = new ShouldDropOnDeathEvent(stack, victim);
        NeoForge.EVENT_BUS.post(event);
        return event.shouldDrop();
    }
}
