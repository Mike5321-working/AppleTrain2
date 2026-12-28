package com.mike5321.appletrain.game.gamemode;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Discovery exploration mode: peaceful exploration aboard the train until the timer expires.
 */
public class DiscoveryGameMode extends GameMode {
    public DiscoveryGameMode(ResourceLocation identifier) {
        super(identifier, 10, 1);
    }

    @Override
    public void initializeGame(ServerLevel serverLevel, GameState gameState, List<ServerPlayer> players) {
        for (ServerPlayer player : players) {
            gameState.addRole(player, ModRoles.DISCOVERY_CIVILIAN);
        }
    }

    @Override
    public void tickServerGameLoop(ServerLevel serverLevel, GameState gameState) {
        if (!serverLevel.getData(ModAttachments.GAME_TIME).hasTime()
                && gameState.getGameStatus() == GameState.GameStatus.ACTIVE) {
            GameFunctions.stopGame(serverLevel);
        }
    }
}
