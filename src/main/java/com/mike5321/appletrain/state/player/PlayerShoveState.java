package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.ShoveSystem;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Per-player runtime state for the in-game tap-F shove system:
 * <ul>
 *   <li>2-second (40 tick) shove cooldown</li>
 *   <li>Pusher animation progress (14 ticks)</li>
 *   <li>Victim directional hit/stagger animation progress (16 ticks)</li>
 *   <li>Deterministic 6-tick edge-safe ~1-block slide executed on server and mirrored on victim client</li>
 * </ul>
 */
public class PlayerShoveState implements INBTSerializable<CompoundTag> {
    private final Player player;

    private int cooldownTicks = 0;

    // Pusher animation (both sides; driven by ShoveEventS2CPayload on clients)
    private int pushAnimTicks = 0;
    private int prevPushAnimTicks = 0;
    private boolean pushAnimActive = false;
    private float pushYawDeg = 0f;

    // Victim hit/stagger animation (both sides; driven by ShoveEventS2CPayload on clients)
    private int hitAnimTicks = 0;
    private int prevHitAnimTicks = 0;
    private boolean hitAnimActive = false;
    private float hitDirX = 0f;
    private float hitDirZ = 1f;

    // Controlled ~1-block edge-safe slide (server authoritative + victim client prediction)
    private int slideTicksRemaining = 0;
    private float slideDirX = 0f;
    private float slideDirZ = 0f;
    private boolean slideEnforcePlayArea = false;

    public PlayerShoveState(Player player) {
        this.player = player;
    }

    public void reset() {
        this.cooldownTicks = 0;
        this.pushAnimTicks = 0;
        this.prevPushAnimTicks = 0;
        this.pushAnimActive = false;
        this.pushYawDeg = 0f;
        this.hitAnimTicks = 0;
        this.prevHitAnimTicks = 0;
        this.hitAnimActive = false;
        this.hitDirX = 0f;
        this.hitDirZ = 1f;
        this.slideTicksRemaining = 0;
        this.slideDirX = 0f;
        this.slideDirZ = 0f;
        this.slideEnforcePlayArea = false;
    }

    public int getCooldownTicks() {
        return this.cooldownTicks;
    }

    public boolean isOnCooldown() {
        return this.cooldownTicks > 0;
    }

    public void setCooldownTicks(int ticks) {
        this.cooldownTicks = Math.max(0, ticks);
    }

    public boolean isPushing() {
        return this.pushAnimActive;
    }

    public boolean isHitStaggering() {
        return this.hitAnimActive;
    }

    public boolean isSliding() {
        return this.slideTicksRemaining > 0;
    }

    public float getPushYawDeg() {
        return this.pushYawDeg;
    }

    public float getHitDirX() {
        return this.hitDirX;
    }

    public float getHitDirZ() {
        return this.hitDirZ;
    }

    /** Normalized [0, 1] progress through the 14-tick two-handed shove animation. */
    public float getPushProgress(float partialTick) {
        if (!this.pushAnimActive) {
            return 0f;
        }
        float ticks = Mth.lerp(partialTick, this.prevPushAnimTicks, this.pushAnimTicks);
        return Mth.clamp(ticks / (float) GameConstants.SHOVE_PUSH_ANIM_TICKS, 0f, 1f);
    }

    /** Normalized [0, 1] progress through the 16-tick directional hit stagger animation. */
    public float getHitProgress(float partialTick) {
        if (!this.hitAnimActive) {
            return 0f;
        }
        float ticks = Mth.lerp(partialTick, this.prevHitAnimTicks, this.hitAnimTicks);
        return Mth.clamp(ticks / (float) GameConstants.SHOVE_HIT_ANIM_TICKS, 0f, 1f);
    }

    /** Starts the pusher animation and sets the 2-second cooldown. */
    public void beginPush(float yawDeg, int cooldownTicks) {
        this.cooldownTicks = Math.max(0, cooldownTicks);
        this.pushAnimActive = true;
        this.pushAnimTicks = 0;
        this.prevPushAnimTicks = 0;
        this.pushYawDeg = yawDeg;
    }

    /** Starts the victim directional hit/stagger animation and edge-safe ~1-block slide. */
    public void beginHit(float dirX, float dirZ, boolean startSlide, boolean enforcePlayArea) {
        this.hitAnimActive = true;
        this.hitAnimTicks = 0;
        this.prevHitAnimTicks = 0;
        this.hitDirX = dirX;
        this.hitDirZ = dirZ;
        if (startSlide) {
            this.slideTicksRemaining = GameConstants.SHOVE_SLIDE_TICKS;
            this.slideDirX = dirX;
            this.slideDirZ = dirZ;
            this.slideEnforcePlayArea = enforcePlayArea;
        }
    }

    public void stopSlide() {
        this.slideTicksRemaining = 0;
    }

    public void serverTick() {
        if (this.cooldownTicks > 0) {
            this.cooldownTicks--;
        }
        advanceAnimations();
        if (this.slideTicksRemaining > 0) {
            if (!(this.player instanceof ServerPlayer serverPlayer)
                    || !ShoveSystem.canContinueSlide(serverPlayer)) {
                this.slideTicksRemaining = 0;
                return;
            }
            int stepIndex = GameConstants.SHOVE_SLIDE_TICKS - this.slideTicksRemaining;
            boolean moved = ShoveSystem.applySlideTick(
                    serverPlayer, stepIndex, this.slideDirX, this.slideDirZ, this.slideEnforcePlayArea);
            this.slideTicksRemaining--;
            if (!moved) {
                // Blocked by a wall or ledge safety guard; stop immediately with zero residual drift.
                this.slideTicksRemaining = 0;
            }
        }
    }

    public void clientTick(boolean isLocalPlayer) {
        if (this.cooldownTicks > 0) {
            this.cooldownTicks--;
        }
        advanceAnimations();
        if (this.slideTicksRemaining > 0) {
            if (!isLocalPlayer || !ShoveSystem.canContinueSlide(this.player)) {
                this.slideTicksRemaining = 0;
                return;
            }
            int stepIndex = GameConstants.SHOVE_SLIDE_TICKS - this.slideTicksRemaining;
            boolean moved = ShoveSystem.applySlideTick(
                    this.player, stepIndex, this.slideDirX, this.slideDirZ, this.slideEnforcePlayArea);
            this.slideTicksRemaining--;
            if (!moved) {
                this.slideTicksRemaining = 0;
            }
        }
    }

    private void advanceAnimations() {
        if (this.pushAnimActive) {
            this.prevPushAnimTicks = this.pushAnimTicks;
            this.pushAnimTicks++;
            if (this.pushAnimTicks >= GameConstants.SHOVE_PUSH_ANIM_TICKS) {
                this.pushAnimActive = false;
                this.pushAnimTicks = 0;
                this.prevPushAnimTicks = 0;
            }
        } else {
            this.prevPushAnimTicks = 0;
            this.pushAnimTicks = 0;
        }

        if (this.hitAnimActive) {
            this.prevHitAnimTicks = this.hitAnimTicks;
            this.hitAnimTicks++;
            if (this.hitAnimTicks >= GameConstants.SHOVE_HIT_ANIM_TICKS) {
                this.hitAnimActive = false;
                this.hitAnimTicks = 0;
                this.prevHitAnimTicks = 0;
            }
        } else {
            this.prevHitAnimTicks = 0;
            this.hitAnimTicks = 0;
        }
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("CooldownTicks", this.cooldownTicks);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.cooldownTicks = Math.max(0, tag.getInt("CooldownTicks"));
    }
}
