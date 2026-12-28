package com.mike5321.appletrain.api.event;

import com.mike5321.appletrain.game.GameConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Fired on {@link NeoForge#EVENT_BUS} before a player is eliminated via
 * {@link com.mike5321.appletrain.game.GameFunctions#killPlayer}.
 * Canceling this event prevents the player from dying.
 *
 * @see GameConstants.DeathReasons
 */
public class AllowPlayerDeathEvent extends Event implements ICancellableEvent {
    private final Player victim;
    private final @Nullable Player killer;
    private final ResourceLocation deathReason;

    public AllowPlayerDeathEvent(@NotNull Player victim, @Nullable Player killer, @NotNull ResourceLocation deathReason) {
        this.victim = victim;
        this.killer = killer;
        this.deathReason = deathReason;
    }

    public @NotNull Player getVictim() {
        return this.victim;
    }

    public @Nullable Player getKiller() {
        return this.killer;
    }

    public @NotNull ResourceLocation getDeathReason() {
        return this.deathReason;
    }

    public static boolean check(@NotNull Player victim, @Nullable Player killer, @NotNull ResourceLocation deathReason) {
        AllowPlayerDeathEvent event = new AllowPlayerDeathEvent(victim, killer, deathReason);
        NeoForge.EVENT_BUS.post(event);
        return !event.isCanceled();
    }
}
