package com.mike5321.appletrain.game;

/**
 * Duck-typed stamina state interface implemented on {@link net.minecraft.world.entity.player.Player}
 * via {@code PlayerMixin}.
 */
public interface PlayerStaminaAccess {
    float appletrain$getStaminaTicks();

    int appletrain$getMaxStaminaTicks();

    float appletrain$getStaminaRatio();

    boolean appletrain$isSprintExhausted();

    boolean appletrain$isInExhaustionPenaltyZone();

    void appletrain$setStaminaTicks(float ticks);

    default void appletrain$applySyncedStamina(float ticks, int maxTicks, boolean exhausted) {
        this.appletrain$setStaminaTicks(ticks);
    }

    void appletrain$resetStamina();
}
