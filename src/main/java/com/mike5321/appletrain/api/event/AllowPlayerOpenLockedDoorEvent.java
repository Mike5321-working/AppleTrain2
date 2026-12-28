package com.mike5321.appletrain.api.event;

import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.NotNull;

/**
 * Fired on {@link NeoForge#EVENT_BUS} to determine whether a player is allowed
 * to open locked train/cabin doors without a key or lockpick.
 */
public class AllowPlayerOpenLockedDoorEvent extends Event {
    private final Player player;
    private boolean allowed = false;

    public AllowPlayerOpenLockedDoorEvent(@NotNull Player player) {
        this.player = player;
    }

    public @NotNull Player getPlayer() {
        return this.player;
    }

    public boolean isAllowed() {
        return this.allowed;
    }

    public void setAllowed(boolean allowed) {
        this.allowed = allowed;
    }

    public static boolean check(@NotNull Player player) {
        AllowPlayerOpenLockedDoorEvent event = new AllowPlayerOpenLockedDoorEvent(player);
        NeoForge.EVENT_BUS.post(event);
        return event.isAllowed();
    }
}
