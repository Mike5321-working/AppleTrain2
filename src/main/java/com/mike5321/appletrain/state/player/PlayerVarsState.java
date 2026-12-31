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
 * Private per-round state for revolver backfires and cold exposure.
 */
public class PlayerVarsState implements INBTSerializable<CompoundTag> {
    private static final ResourceLocation COLD_SLOWDOWN = AppleTrainMod.id("cold_slowdown");
    private final Player player;
    public int innocentKills = 0;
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
        this.setInnocentKills(0);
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

    public int getInnocentKills() {
        return this.innocentKills;
    }

    public void incrementInnocentKills() {
        this.setInnocentKills(this.innocentKills + 1);
    }

    public void setInnocentKills(int innocentKills) {
        this.innocentKills = Math.max(0, innocentKills);
        this.sync();
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("InnocentKills", this.innocentKills);
        tag.putFloat("Cold", cold);
        tag.putBoolean("Warming", warming);
        tag.putInt("FreezingTicks", freezingTicks);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.innocentKills = tag.contains("InnocentKills") ? tag.getInt("InnocentKills") : 0;
        cold = Math.clamp(tag.getFloat("Cold"), 0f, (float) ColdExposure.MAX);
        warming = tag.getBoolean("Warming");
        freezingTicks = cold == ColdExposure.MAX && !warming
                ? Math.clamp(tag.getInt("FreezingTicks"), 0, ColdExposure.DAMAGE_INTERVAL_TICKS - 1) : 0;
    }
}
