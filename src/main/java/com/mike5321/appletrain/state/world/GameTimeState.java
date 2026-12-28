package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces Wathe's GameTimeComponent.
 * Tracks round countdown timer and resyncs to clients periodically every 400 ticks.
 */
public class GameTimeState implements INBTSerializable<CompoundTag> {
    private final Level level;
    private int resetTime = 0;
    private int time = 0;

    public GameTimeState(Level level) {
        this.level = level;
    }

    public void sync() {
        StateSyncManager.syncWorldState(this.level, WorldStateKind.GAME_TIME);
    }

    public void reset() {
        this.setTime(this.resetTime);
    }

    public void tick() {
        if (!this.level.getData(ModAttachments.GAME_STATE).isRunning()) {
            return;
        }
        if (this.time <= 0) {
            return;
        }
        this.time--;
        if (!this.level.isClientSide && this.time % 400 == 0) {
            this.sync();
        }
    }

    public boolean hasTime() {
        return this.time > 0;
    }

    public int getTime() {
        return this.time;
    }

    public int getResetTime() {
        return this.resetTime;
    }

    public void addTime(int deltaTicks) {
        int maxTimer = GameConstants.getInTicks(5, 0);
        if (this.time <= maxTimer) {
            this.setTime(Math.min(this.time + deltaTicks, maxTimer));
        }
    }

    public void setResetTime(int resetTime) {
        this.resetTime = Math.max(0, resetTime);
        this.sync();
    }

    public void setTime(int time) {
        this.time = Math.max(0, time);
        this.sync();
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("resetTime", this.resetTime);
        tag.putInt("time", this.time);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.resetTime = tag.getInt("resetTime");
        this.time = tag.getInt("time");
    }
}
