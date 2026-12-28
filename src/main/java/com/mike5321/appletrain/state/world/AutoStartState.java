package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces Wathe's AutoStartComponent.
 * Counts down automatically once enough players are inside the ready area.
 */
public class AutoStartState implements INBTSerializable<CompoundTag> {
    private final Level level;
    private int startTime = 0;
    private int time = 0;

    public AutoStartState(Level level) {
        this.level = level;
    }

    public void sync() {
        StateSyncManager.syncWorldState(this.level, WorldStateKind.AUTO_START);
    }

    public void reset() {
        this.setTime(this.startTime);
    }

    public void tick() {
        GameState gameState = this.level.getData(ModAttachments.GAME_STATE);
        if (gameState.isRunning()) {
            return;
        }
        if (this.startTime <= 0 && this.time <= 0) {
            return;
        }

        GameMode gameMode = gameState.getGameMode();
        if (GameplayHooks.getReadyPlayerCount(this.level) >= gameMode.minPlayerCount) {
            if (this.time-- <= 0 && this.level instanceof ServerLevel serverLevel) {
                if (gameState.getGameStatus() == GameState.GameStatus.INACTIVE) {
                    GameplayHooks.startGame(
                            serverLevel,
                            gameMode,
                            gameState.getMapEffect(),
                            GameConstants.getInTicks(gameMode.defaultStartTime, 0)
                    );
                    return;
                }
            }
            if (!this.level.isClientSide && this.time % 20 == 0) {
                this.sync();
            }
        } else if (!this.level.isClientSide && this.level.getGameTime() % 20 == 0) {
            if (this.time != this.startTime) {
                this.setTime(this.startTime);
            }
        }
    }

    public boolean isAutoStartActive() {
        return this.startTime > 0;
    }

    public boolean hasTime() {
        return this.time > 0;
    }

    public int getTime() {
        return this.time;
    }

    public int getStartTime() {
        return this.startTime;
    }

    public void addTime(int deltaTicks) {
        this.setTime(this.time + deltaTicks);
    }

    public void setStartTime(int startTime) {
        this.startTime = Math.max(0, startTime);
        this.time = this.startTime;
        this.sync();
    }

    public void setTime(int time) {
        this.time = Math.max(0, time);
        this.sync();
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("startTime", this.startTime);
        tag.putInt("time", this.time);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.startTime = tag.getInt("startTime");
        this.time = tag.getInt("time");
    }
}
