package com.mike5321.appletrain.api;

import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Base abstraction for playable game modes (Murder, Discovery, Loose Ends, Secret Murder).
 */
public abstract class GameMode {
    public final ResourceLocation identifier;
    public final int defaultStartTime;
    public final int minPlayerCount;

    /**
     * @param identifier       the game mode identifier
     * @param defaultStartTime default timer length at round start, in minutes
     * @param minPlayerCount   minimum number of ready players required to start
     */
    public GameMode(ResourceLocation identifier, int defaultStartTime, int minPlayerCount) {
        this.identifier = identifier;
        this.defaultStartTime = defaultStartTime;
        this.minPlayerCount = minPlayerCount;
    }

    public void tickCommonGameLoop() {
    }

    public void tickClientGameLoop() {
    }

    public abstract void tickServerGameLoop(ServerLevel serverLevel, GameState gameState);

    public abstract void initializeGame(ServerLevel serverLevel, GameState gameState, List<ServerPlayer> players);

    public void finalizeGame(ServerLevel serverLevel, GameState gameState) {
    }
}
