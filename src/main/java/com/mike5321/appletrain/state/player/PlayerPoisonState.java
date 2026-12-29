package com.mike5321.appletrain.state.player;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.state.sync.PlayerStateKind;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Replaces Wathe's PlayerPoisonComponent.
 * Synced to tracking players and self.
 */
public class PlayerPoisonState implements INBTSerializable<CompoundTag> {
    public static final int CLAMP_MIN_TICKS = 800;
    public static final int CLAMP_MAX_TICKS = 1400;

    private final Player player;
    public int poisonTicks = -1;
    private int initialPoisonTicks = 0;
    private int poisonPulseCooldown = 0;
    public float pulseProgress = 0f;
    public boolean pulsing = false;
    public @Nullable UUID poisoner;

    public PlayerPoisonState(Player player) {
        this.player = player;
    }

    public void sync() {
        StateSyncManager.syncPlayerState(this.player, PlayerStateKind.POISON);
    }

    public void reset() {
        this.poisonTicks = -1;
        this.poisonPulseCooldown = 0;
        this.initialPoisonTicks = 0;
        this.pulseProgress = 0f;
        this.pulsing = false;
        this.poisoner = null;
        this.sync();
    }

    public void clientTick() {
        if (this.poisonTicks > -1) {
            this.poisonTicks--;
        }
        if (this.poisonTicks > 0 && this.player.isLocalPlayer()) {
            int ticksSinceStart = this.initialPoisonTicks - this.poisonTicks;
            if (ticksSinceStart < 200) {
                return;
            }

            int minCooldown = 10;
            int maxCooldown = 60;
            int dynamicCooldown = minCooldown + (int) ((maxCooldown - minCooldown) * ((float) this.poisonTicks / CLAMP_MAX_TICKS));

            if (this.poisonPulseCooldown <= 0) {
                this.poisonPulseCooldown = dynamicCooldown;
                this.pulsing = true;

                float minVolume = 0.5f;
                float maxVolume = 1f;
                float volume = minVolume + (maxVolume - minVolume) * (1f - ((float) this.poisonTicks / CLAMP_MAX_TICKS));

                this.player.playNotifySound(SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, volume, 1f);
            } else {
                this.poisonPulseCooldown--;
            }
        } else {
            this.poisonPulseCooldown = 0;
        }
    }

    public void serverTick() {
        if (this.poisonTicks > 0) {
            this.poisonTicks--;
            if (this.poisonTicks == 0) {
                this.poisonTicks = -1;
                Player killer = this.poisoner == null ? null : this.player.level().getPlayerByUUID(this.poisoner);
                GameplayHooks.killPlayer(this.player, true, killer, GameConstants.DeathReasons.POISON);
                this.poisoner = null;
                this.initialPoisonTicks = 0;
                this.sync();
            }
        }
    }

    public void setPoisonTicks(int ticks, @Nullable UUID poisoner) {
        this.poisoner = poisoner;
        this.poisonTicks = ticks;
        if (this.initialPoisonTicks == 0) {
            this.initialPoisonTicks = ticks;
        }
        this.sync();
    }

    public int getInitialPoisonTicks() {
        return this.initialPoisonTicks;
    }

    public CompoundTag writeSyncTag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("poisonTicks", this.poisonTicks);
        tag.putInt("initialPoisonTicks", this.initialPoisonTicks);
        return tag;
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = writeSyncTag();
        if (this.poisoner != null) {
            tag.putUUID("poisoner", this.poisoner);
        }
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.poisoner = tag.hasUUID("poisoner") ? tag.getUUID("poisoner") : null;
        this.poisonTicks = tag.contains("poisonTicks") ? tag.getInt("poisonTicks") : -1;
        this.initialPoisonTicks = tag.contains("initialPoisonTicks") ? tag.getInt("initialPoisonTicks") : 0;
        if (this.poisonTicks <= 0) {
            this.pulsing = false;
            this.pulseProgress = 0f;
            this.poisonPulseCooldown = 0;
        }
    }
}
