package com.mike5321.appletrain.api.event;

import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.NotNull;

/**
 * Fired on {@link NeoForge#EVENT_BUS} on the client to determine whether a non-killer player
 * can see poison indicator particles on beverage plates and scorpion beds.
 */
public class CanSeePoisonEvent extends Event {
    private final Player player;
    private boolean visible = false;

    public CanSeePoisonEvent(@NotNull Player player) {
        this.player = player;
    }

    public @NotNull Player getPlayer() {
        return this.player;
    }

    public boolean isVisible() {
        return this.visible;
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    public static boolean check(@NotNull Player player) {
        CanSeePoisonEvent event = new CanSeePoisonEvent(player);
        NeoForge.EVENT_BUS.post(event);
        return event.isVisible();
    }
}
