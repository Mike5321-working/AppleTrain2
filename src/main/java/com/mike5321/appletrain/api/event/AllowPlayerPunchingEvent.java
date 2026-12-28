package com.mike5321.appletrain.api.event;

import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.NotNull;

/**
 * Fired on {@link NeoForge#EVENT_BUS} to determine whether an alive survival player
 * is allowed to punch another player without holding a knife.
 */
public class AllowPlayerPunchingEvent extends Event {
    private final Player attacker;
    private final Player victim;
    private boolean allowed = false;

    public AllowPlayerPunchingEvent(@NotNull Player attacker, @NotNull Player victim) {
        this.attacker = attacker;
        this.victim = victim;
    }

    public @NotNull Player getAttacker() {
        return this.attacker;
    }

    public @NotNull Player getVictim() {
        return this.victim;
    }

    public boolean isAllowed() {
        return this.allowed;
    }

    public void setAllowed(boolean allowed) {
        this.allowed = allowed;
    }

    public static boolean check(@NotNull Player attacker, @NotNull Player victim) {
        AllowPlayerPunchingEvent event = new AllowPlayerPunchingEvent(attacker, victim);
        NeoForge.EVENT_BUS.post(event);
        return event.isAllowed();
    }
}
