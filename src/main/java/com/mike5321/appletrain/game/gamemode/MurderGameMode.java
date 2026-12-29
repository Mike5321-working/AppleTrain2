package com.mike5321.appletrain.game.gamemode;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.RoleAnnouncementTexts;
import com.mike5321.appletrain.api.WinStatus;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.network.AnnounceWelcomePayload;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.saved.RoleWeightSavedData;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.UUID;

/**
 * Standard Harpy Express murder mystery mode: Civilians + Vigilantes vs Killers.
 */
public class MurderGameMode extends GameMode {
    public MurderGameMode(ResourceLocation identifier) {
        super(identifier, 10, 6);
    }

    private static int assignRolesAndGetKillerCount(@NotNull ServerLevel level, @NotNull List<ServerPlayer> players, @NotNull GameState gameState) {
        // Assign civilian base role, overwritten for chosen killers and vigilantes
        for (ServerPlayer player : players) {
            gameState.addRole(player, ModRoles.CIVILIAN);
        }

        RoleWeightSavedData roleSelector = RoleWeightSavedData.get(level);
        int killerCount = (int) Math.floor((double) players.size() / Math.max(1, gameState.getKillerDividend()));
        if (players.size() >= 2 && killerCount < 1) {
            killerCount = 1;
        }
        int vigilanteCount = (int) Math.floor((double) players.size() / Math.max(1, gameState.getVigilanteDividend()));
        int totalKillers = roleSelector.assignKillers(level, gameState, players, killerCount);
        roleSelector.assignVigilantes(level, gameState, players, vigilanteCount);
        return totalKillers;
    }

    @Override
    public void initializeGame(ServerLevel serverLevel, GameState gameState, List<ServerPlayer> players) {
        int killerCount = assignRolesAndGetKillerCount(serverLevel, players, gameState);

        for (ServerPlayer player : players) {
            RoleAnnouncementTexts.RoleAnnouncementText roleText;
            if (gameState.isRole(player, ModRoles.KILLER)) {
                roleText = RoleAnnouncementTexts.KILLER;
            } else if (gameState.isRole(player, ModRoles.VIGILANTE)) {
                roleText = RoleAnnouncementTexts.VIGILANTE;
            } else {
                roleText = RoleAnnouncementTexts.CIVILIAN;
            }
            PacketDistributor.sendToPlayer(player, new AnnounceWelcomePayload(
                    RoleAnnouncementTexts.indexOf(roleText),
                    killerCount,
                    players.size() - killerCount
            ));
        }
    }

    @Override
    public void tickServerGameLoop(ServerLevel serverLevel, GameState gameState) {
        WinStatus winStatus = WinStatus.NONE;

        // Check if out of time
        if (!serverLevel.getData(ModAttachments.GAME_TIME).hasTime()) {
            winStatus = WinStatus.TIME;
        }

        boolean civilianAlive = false;
        for (ServerPlayer player : TrainGame.participants(serverLevel)) {
            // Passive killer income
            if (gameState.canUseKillerFeatures(player)) {
                Integer balanceToAdd = GameConstants.PASSIVE_MONEY_TICKER.apply(serverLevel.getGameTime());
                if (balanceToAdd > 0) {
                    player.getData(ModAttachments.PLAYER_SHOP).addToBalance(balanceToAdd);
                }
            }

            // Check if any innocent civilians remain alive
            if (gameState.isInnocent(player) && !GameFunctions.isPlayerEliminated(player)) {
                civilianAlive = true;
            }
        }

        // Killer win condition: all civilians eliminated
        if (!civilianAlive) {
            winStatus = WinStatus.KILLERS;
        }

        // Passenger win condition: all killers eliminated
        if (winStatus == WinStatus.NONE) {
            winStatus = WinStatus.PASSENGERS;
            for (UUID killerUuid : gameState.getAllKillerTeamPlayers()) {
                if (!GameFunctions.isPlayerEliminated(serverLevel.getPlayerByUUID(killerUuid))) {
                    winStatus = WinStatus.NONE;
                    break;
                }
            }
        }

        // End round and snapshot scoreboard data
        if (winStatus != WinStatus.NONE && gameState.getGameStatus() == GameState.GameStatus.ACTIVE) {
            serverLevel.getData(ModAttachments.ROUND_END).setRoundEndData(TrainGame.participants(serverLevel), winStatus);
            GameFunctions.stopGame(serverLevel);
        }
    }
}
