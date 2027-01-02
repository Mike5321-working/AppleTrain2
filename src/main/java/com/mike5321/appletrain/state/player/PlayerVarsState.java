package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces Wathe's PlayerVariablesComponent.
 * Private per-round state for cold exposure.
 */
public class PlayerVarsState implements INBTSerializable<CompoundTag> {
    private static final ResourceLocation COLD_SLOWDOWN = AppleTrainMod.id("cold_slowdown");
    private final Player player;
    private float cold;
    private boolean warming;
    private int freezingTicks;

    public PlayerVarsState(Player player) {
        this.player = player;
    }

    public void sync() {
        StateSyncManager.syncPlayerState(this.player, PlayerStateKind.PLAYER_VARS);
    }

    public void reset() {
        this.cold = 0;
        this.warming = false;
        this.freezingTicks = 0;
        updateSpeed();
        this.sync();
    }

    public float getCold() {
        return cold;
    }

    public boolean isWarming() {
        return warming;
    }

    public void setCold(float value, boolean warming) {
        float next = Math.clamp(value, 0f, (float) ColdExposure.MAX);
        if (next < ColdExposure.MAX || warming) freezingTicks = 0;
        boolean changed = cold != next || this.warming != warming;
        cold = next;
        this.warming = warming;
        // Reapply a transient modifier after a reconnect even at the upper bound.
        if (changed || cold >= ColdExposure.SHIVER) {
            updateSpeed();
        }
        if (changed) {
            sync();
        }
    }

    /** Count complete intervals at maximum cold, independently of the world clock. */
    public boolean advanceFreezing(boolean exposedForWholeSample) {
        if (!exposedForWholeSample || warming || cold < ColdExposure.MAX) {
            freezingTicks = 0;
            return false;
        }
        freezingTicks += ColdExposure.SAMPLE_TICKS;
        if (freezingTicks < ColdExposure.DAMAGE_INTERVAL_TICKS) return false;
        freezingTicks = 0;
        return true;
    }

    private void updateSpeed() {
        if (player.level().isClientSide) {
            return;
        }
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        double penalty = ColdExposure.speedPenalty(cold);
        var previous = speed.getModifier(COLD_SLOWDOWN);
        if (previous == null ? penalty == 0 : previous.amount() == -penalty) {
            return;
        }
        if (penalty == 0) {
            speed.removeModifier(COLD_SLOWDOWN);
        } else {
            speed.addOrUpdateTransientModifier(new AttributeModifier(COLD_SLOWDOWN, -penalty,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    public @NotNull CompoundTag writeSyncTag() {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("Cold", cold);
        tag.putBoolean("Warming", warming);
        if (player instanceof com.mike5321.appletrain.game.PlayerStaminaAccess stamina) {
            tag.putFloat("StaminaTicks", stamina.appletrain$getStaminaTicks());
            tag.putInt("MaxStaminaTicks", stamina.appletrain$getMaxStaminaTicks());
            tag.putBoolean("SprintExhausted", stamina.appletrain$isSprintExhausted());
        }
        return tag;
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = writeSyncTag();
        tag.putInt("FreezingTicks", freezingTicks);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        cold = Math.clamp(tag.getFloat("Cold"), 0f, (float) ColdExposure.MAX);
        warming = tag.getBoolean("Warming");
        freezingTicks = cold == ColdExposure.MAX && !warming
                ? Math.clamp(tag.getInt("FreezingTicks"), 0, ColdExposure.DAMAGE_INTERVAL_TICKS - 1) : 0;
        if (player.level() != null
                && player.level().isClientSide
                && tag.contains("StaminaTicks")
                && player instanceof com.mike5321.appletrain.game.PlayerStaminaAccess stamina) {
            int syncedMax = tag.contains("MaxStaminaTicks") ? tag.getInt("MaxStaminaTicks") : 0;
            stamina.appletrain$applySyncedStamina(
                    tag.getFloat("StaminaTicks"),
                    syncedMax,
                    tag.getBoolean("SprintExhausted")
            );
        }
    }
}
