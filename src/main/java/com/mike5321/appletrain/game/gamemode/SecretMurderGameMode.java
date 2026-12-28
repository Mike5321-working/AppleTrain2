package com.mike5321.appletrain.game.gamemode;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.RoleAnnouncementTexts;
import com.mike5321.appletrain.api.WinStatus;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.network.AnnounceWelcomePayload;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Secret Murder mode: every player is secretly assigned SECRET_KILLER and fights until one survives.
 */
public class SecretMurderGameMode extends GameMode {
    public SecretMurderGameMode(ResourceLocation identifier) {
        super(identifier, 10, 6);
    }

    private static int assignRolesAndGetFakeKillerCount(@NotNull List<ServerPlayer> players, @NotNull GameState gameState) {
        for (ServerPlayer player : players) {
            gameState.addRole(player, ModRoles.SECRET_KILLER);
            player.getData(ModAttachments.PLAYER_SHOP).setBalance(GameConstants.MONEY_START);
        }
        return (int) Math.floor((double) players.size() / gameState.getKillerDividend());
    }

    @Override
    public void initializeGame(ServerLevel serverLevel, GameState gameState, List<ServerPlayer> players) {
        int fakeKillerCount = assignRolesAndGetFakeKillerCount(players, gameState);

        for (ServerPlayer player : players) {
            PacketDistributor.sendToPlayer(player, new AnnounceWelcomePayload(
                    RoleAnnouncementTexts.indexOf(RoleAnnouncementTexts.KILLER),
                    fakeKillerCount,
                    players.size() - fakeKillerCount
            ));
        }
    }

    @Override
    public void tickServerGameLoop(ServerLevel serverLevel, GameState gameState) {
        WinStatus winStatus = WinStatus.NONE;

        if (!serverLevel.getData(ModAttachments.GAME_TIME).hasTime()) {
            winStatus = WinStatus.TIME;
        }

        int playersLeft = 0;
        Player lastPlayer = null;
        for (ServerPlayer player : serverLevel.players()) {
            if (GameFunctions.isPlayerAliveAndSurvival(player)) {
                playersLeft++;
                lastPlayer = player;
            }
        }

        if (playersLeft <= 0 && gameState.getGameStatus() == GameState.GameStatus.ACTIVE) {
            GameFunctions.stopGame(serverLevel);
            return;
        }

        if (playersLeft == 1 && lastPlayer != null) {
            gameState.setLooseEndWinner(lastPlayer.getUUID());
            winStatus = WinStatus.LOOSE_END;
        }

        if (winStatus != WinStatus.NONE && gameState.getGameStatus() == GameState.GameStatus.ACTIVE) {
            serverLevel.getData(ModAttachments.ROUND_END).setRoundEndData(serverLevel.players(), winStatus);
            GameFunctions.stopGame(serverLevel);
        }
    }
}
