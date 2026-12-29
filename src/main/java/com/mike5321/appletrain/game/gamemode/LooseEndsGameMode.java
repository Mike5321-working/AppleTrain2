package com.mike5321.appletrain.game.gamemode;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.ModRoles;
import com.mike5321.appletrain.api.RoleAnnouncementTexts;
import com.mike5321.appletrain.api.WinStatus;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.network.AnnounceWelcomePayload;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * Loose Ends free-for-all mode: every player spawns with a crowbar, derringer, and knife.
 */
public class LooseEndsGameMode extends GameMode {
    public LooseEndsGameMode(ResourceLocation identifier) {
        super(identifier, 60, 2);
    }

    @Override
    public void initializeGame(ServerLevel serverLevel, GameState gameState, List<ServerPlayer> players) {
        for (ServerPlayer player : players) {
            player.getInventory().clearContent();

            ItemStack derringer = new ItemStack(ModItems.DERRINGER.get());
            ItemStack knife = new ItemStack(ModItems.KNIFE.get());

            int cooldown = GameConstants.getInTicks(1, 0);
            ItemCooldowns cooldowns = player.getCooldowns();
            cooldowns.addCooldown(ModItems.DERRINGER.get(), cooldown);
            cooldowns.addCooldown(ModItems.KNIFE.get(), cooldown);

            player.addItem(new ItemStack(ModItems.CROWBAR.get()));
            player.addItem(derringer);
            player.addItem(knife);

            gameState.addRole(player, ModRoles.LOOSE_END);

            PacketDistributor.sendToPlayer(player, new AnnounceWelcomePayload(
                    RoleAnnouncementTexts.indexOf(RoleAnnouncementTexts.LOOSE_END),
                    -1,
                    -1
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
        for (ServerPlayer player : TrainGame.participants(serverLevel)) {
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
            serverLevel.getData(ModAttachments.ROUND_END).setRoundEndData(TrainGame.participants(serverLevel), winStatus);
            GameFunctions.stopGame(serverLevel);
        }
    }
}
