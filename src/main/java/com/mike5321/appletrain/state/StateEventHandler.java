package com.mike5321.appletrain.state;

import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.api.event.AllowPlayerOpenLockedDoorEvent;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.game.ColdSystem;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import com.mike5321.appletrain.train.Workshop;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Common event handler driving world/player state ticking, join/dimension/respawn/tracking sync,
 * server config resync, and full {@link GameplayHooks} binding.
 */
public final class StateEventHandler {
    private StateEventHandler() {
    }

    public static void register(IEventBus modEventBus) {
        GameplayHooks.setHandler(new GameplayHandler());
        Workshop.register();
        NeoForge.EVENT_BUS.addListener(TrainService::onEntityJoin);

        modEventBus.addListener(StateEventHandler::onConfigLoading);
        modEventBus.addListener(StateEventHandler::onConfigReloading);

        NeoForge.EVENT_BUS.addListener(StateEventHandler::onServerStarted);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onLevelTickPost);
        NeoForge.EVENT_BUS.addListener(ColdSystem::onHeal);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ColdSystem::onExposureDamage);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onPlayerTickPost);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.SaveToFile event) -> {
            if (event.getEntity() instanceof ServerPlayer player) TrainService.recordPlayerSave(player);
        });
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onStartTracking);
    }

    private static void onConfigLoading(final ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == ServerConfig.SPEC) {
            applyDedicatedViewDistance(ServerLifecycleHooks.getCurrentServer());
        }
    }

    private static void onConfigReloading(final ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == ServerConfig.SPEC) {
            ServerConfig.clearRuntimeOverrides();
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                server.execute(() -> {
                    applyDedicatedViewDistance(server);
                    StateSyncManager.syncServerConfigToAll(server);
                });
            }
        }
    }

    private static void onServerStarted(final ServerStartedEvent event) {
        applyDedicatedViewDistance(event.getServer());
    }

    private static void applyDedicatedViewDistance(@Nullable MinecraftServer server) {
        if (server instanceof DedicatedServer dedicatedServer) {
            int desired = ServerConfig.isForceServerViewDistance()
                    ? 32
                    : dedicatedServer.getProperties().viewDistance;
            if (dedicatedServer.getPlayerList().getViewDistance() != desired) {
                dedicatedServer.getPlayerList().setViewDistance(desired);
            }
        }
    }

    private static void onLevelTickPost(final LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            // LevelTickEvent.Post also fires during /tick freeze. Advance only on actual world ticks.
            if (!serverLevel.tickRateManager().runsNormally()) return;
            serverLevel.getData(ModAttachments.TELEPHONES).tick();
            serverLevel.getData(ModAttachments.TRUNKS).tick();
            com.mike5321.appletrain.game.gift.PlayerGiftService.tick(serverLevel);
            com.mike5321.appletrain.game.view.PlayerViewService.tick(serverLevel);
            boolean sampleHeat = serverLevel.getGameTime() % ColdExposure.SAMPLE_TICKS == 0;
            if (sampleHeat) ColdSystem.previewEditors(serverLevel);
            if (Workshop.is(serverLevel)) return;
            TrainService.tick(serverLevel);
            if (TrainService.restoring(serverLevel)) return;
            serverLevel.getData(ModAttachments.GAME_STATE).serverTick();
            serverLevel.getData(ModAttachments.TRAIN_STATE).serverTick();
            serverLevel.getData(ModAttachments.BLACKOUT_STATE).serverTick();
            serverLevel.getData(ModAttachments.GAME_TIME).tick();
            if (!TrainService.occupied(serverLevel)) serverLevel.getData(ModAttachments.AUTO_START).tick();
            if (sampleHeat) ColdSystem.sample(serverLevel);
        }
    }

    private static void onPlayerTickPost(final PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        PassengerInventory.reconcile(player);
        if (Workshop.is(player.level())) {
            if (player instanceof ServerPlayer serverPlayer) Workshop.enforce(serverPlayer);
            return;
        }
        if (!player.level().tickRateManager().runsNormally()) return;
        // Downed & shove poses are public. A viewer usually lacks the remote player's role,
        // so relaxed() cannot determine whether their animation should advance.
        if (player.level().isClientSide && player.hasData(ModAttachments.PLAYER_DOWNED)) {
            player.getData(ModAttachments.PLAYER_DOWNED).clientTick();
        }
        if (player.level().isClientSide && player.hasData(ModAttachments.PLAYER_SHOVE)) {
            player.getData(ModAttachments.PLAYER_SHOVE).clientTick(player.isLocalPlayer());
        }
        if (TrainService.relaxed(player)) return;
        if (player.level().isClientSide) {
            player.getData(ModAttachments.PLAYER_POISON).clientTick();
        } else {
            player.getData(ModAttachments.PLAYER_POISON).serverTick();
            player.getData(ModAttachments.PLAYER_DOWNED).serverTick();
            player.getData(ModAttachments.PLAYER_SHOVE).serverTick();
        }
    }

    private static void onPlayerLoggedIn(final PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            Workshop.enforce(serverPlayer);
            TrainService.join(serverPlayer);
            ServerLevel serverLevel = serverPlayer.serverLevel();
            TrainRun run = TrainService.active(serverLevel);
            if (Workshop.is(serverLevel) || run != null && (!run.participant(serverPlayer.getUUID()) || run.observer(serverPlayer.getUUID()))) {
                if (run != null && serverLevel.getData(ModAttachments.GAME_STATE).isRunning()) {
                    TrainGame.spectateIfNeeded(serverPlayer, run);
                }
                syncJoiningPlayer(serverPlayer);
                return;
            }
            GameState gameState = serverLevel.getData(ModAttachments.GAME_STATE);

            if (!gameState.isRunning()) {
                // Player reconnected after a round ended: sanitize stale poison, downed & shove state
                if (serverPlayer.getData(ModAttachments.PLAYER_POISON).poisonTicks > -1) {
                    serverPlayer.getData(ModAttachments.PLAYER_POISON).reset();
                }
                serverPlayer.getData(ModAttachments.PLAYER_DOWNED).reset();
                serverPlayer.getData(ModAttachments.PLAYER_SHOVE).reset();
                com.mike5321.appletrain.compat.VoiceChatCompat.resetPlayer(serverPlayer.getUUID());
            } else if (gameState.getRole(serverPlayer) == null) {
                // Late joiner (or reconnect into a new round they aren't part of): clean stale state & spectate
                if (GameFunctions.isPlayerAliveAndSurvival(serverPlayer)) {
                    serverPlayer.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                    com.mike5321.appletrain.item.HostBookItem.clearForLobby(serverPlayer);
                    serverPlayer.getData(ModAttachments.PLAYER_POISON).reset();
                    serverPlayer.getData(ModAttachments.PLAYER_VARS).reset();
                    serverPlayer.getData(ModAttachments.PLAYER_NOTE).reset();
                    serverPlayer.getData(ModAttachments.PLAYER_DOWNED).reset();
                    serverPlayer.getData(ModAttachments.PLAYER_SHOVE).reset();
                    var specPos = serverLevel.getData(ModAttachments.MAP_VARIABLES).getSpectatorSpawnPos();
                    serverPlayer.teleportTo(serverLevel, specPos.pos.x, specPos.pos.y, specPos.pos.z, specPos.yaw, specPos.pitch);
                }
                if (serverPlayer.isSpectator()) {
                    com.mike5321.appletrain.compat.VoiceChatCompat.addPlayer(serverPlayer.getUUID());
                }
            } else if (serverPlayer.isSpectator()) {
                serverPlayer.getData(ModAttachments.PLAYER_DOWNED).reset();
                serverPlayer.getData(ModAttachments.PLAYER_SHOVE).reset();
                com.mike5321.appletrain.compat.VoiceChatCompat.addPlayer(serverPlayer.getUUID());
            }

            if (gameState.getGameMode() == ModGameModes.BAIYU) {
                serverLevel.getData(ModAttachments.JOURNEY).reconcile(serverPlayer);
            }
            syncJoiningPlayer(serverPlayer);
        }
    }

    private static void syncJoiningPlayer(ServerPlayer player) {
        StateSyncManager.syncAllToPlayerOnJoin(player);
        com.mike5321.appletrain.game.gift.PlayerGiftService.syncPlayer(player, "");
        com.mike5321.appletrain.game.view.PlayerViewService.syncPlayer(player, "");
        // Before modular dispatch, returning passengers are not yet train participants.
        ServerLevel level = player.serverLevel();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        if (game.getGameStatus() == GameState.GameStatus.STARTING
                && level.getData(ModAttachments.MAP_VARIABLES).getReadyArea().contains(player.position())) {
            game.boarding().open(player);
        }
    }

    private static void onPlayerLoggedOut(final PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            if (serverPlayer.serverLevel().getData(ModAttachments.GAME_STATE).getGameMode() == ModGameModes.BAIYU) {
                serverPlayer.serverLevel().getData(ModAttachments.JOURNEY).leave(serverPlayer);
            }
            com.mike5321.appletrain.game.gift.PlayerGiftService.onPlayerLeave(serverPlayer);
            com.mike5321.appletrain.game.view.PlayerViewService.onPlayerLeave(serverPlayer);
            serverPlayer.serverLevel().getData(ModAttachments.TELEPHONES).leave(serverPlayer);
            serverPlayer.serverLevel().getData(ModAttachments.TRUNKS).leave(serverPlayer);
            serverPlayer.getData(ModAttachments.PLAYER_DOWNED).releaseAllInteractions();
            TrainService.disconnect(serverPlayer);
        }
    }

    private static void onPlayerChangedDimension(final PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            ServerLevel previous = serverPlayer.server.getLevel(event.getFrom());
            if (previous != null) {
                previous.getData(ModAttachments.TELEPHONES).leave(serverPlayer);
                previous.getData(ModAttachments.TRUNKS).leave(serverPlayer);
                com.mike5321.appletrain.game.gift.PlayerGiftService.onPlayerLeave(previous, serverPlayer.getUUID());
                com.mike5321.appletrain.game.view.PlayerViewService.onPlayerLeave(previous, serverPlayer.getUUID());
            }
            Workshop.enforce(serverPlayer);
            TrainService.join(serverPlayer);
            StateSyncManager.syncAllWorldStatesToPlayer(serverPlayer);
            StateSyncManager.syncAllSelfStates(serverPlayer);
            com.mike5321.appletrain.game.gift.PlayerGiftService.syncPlayer(serverPlayer, "");
            com.mike5321.appletrain.game.view.PlayerViewService.syncPlayer(serverPlayer, "");
            for (ServerPlayer other : serverPlayer.serverLevel().players()) {
                if (other != serverPlayer) {
                    StateSyncManager.syncPublicPlayerStatesToViewer(other, serverPlayer);
                    StateSyncManager.syncPublicPlayerStatesToViewer(serverPlayer, other);
                }
            }
        }
    }

    private static void onPlayerRespawn(final PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            StateSyncManager.syncServerConfigToPlayer(serverPlayer);
            StateSyncManager.syncAllWorldStatesToPlayer(serverPlayer);
            StateSyncManager.syncAllSelfStates(serverPlayer);
        }
    }

    private static void onStartTracking(final PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target
                && event.getEntity() instanceof ServerPlayer viewer) {
            StateSyncManager.syncPublicPlayerStatesToViewer(target, viewer);
        }
    }

    /**
     * Full GameplayHooks implementation backed by {@link GameFunctions}, Data Attachments,
     * and custom NeoForge extension events.
     */
    public static class GameplayHandler implements GameplayHooks.Handler {
        @Override
        public boolean isTrainMoving(@NotNull Level level) {
            return level.getData(ModAttachments.TRAIN_STATE).getSpeed() > 0;
        }

        @Override
        public boolean isGameRunning(@NotNull Level level) {
            return level.getData(ModAttachments.GAME_STATE).isRunning();
        }

        @Override
        public boolean canOpenLockedDoor(@NotNull Player player) {
            return AllowPlayerOpenLockedDoorEvent.check(player);
        }

        @Override
        public boolean isPlayerAliveAndSurvival(@Nullable Player player) {
            return GameFunctions.isPlayerAliveAndSurvival(player);
        }

        @Override
        public boolean isPlayerSpectatingOrCreative(@Nullable Player player) {
            return GameFunctions.isPlayerSpectatingOrCreative(player);
        }

        @Override
        public boolean isPlayerEliminated(@Nullable Player player) {
            return GameFunctions.isPlayerEliminated(player);
        }

        @Override
        public int getReadyPlayerCount(@NotNull Level level) {
            return GameFunctions.getReadyPlayerCount(level);
        }

        @Override
        public void startGame(@NotNull ServerLevel level, @NotNull GameMode gameMode, @NotNull MapEffect mapEffect, int timeTicks) {
            GameFunctions.startGame(level, gameMode, mapEffect, timeTicks);
        }

        @Override
        public void stopGame(@NotNull ServerLevel level) {
            GameFunctions.stopGame(level);
        }

        @Override
        public void initializeGame(@NotNull ServerLevel level) {
            GameFunctions.initializeGame(level);
        }

        @Override
        public void finalizeGame(@NotNull ServerLevel level) {
            GameFunctions.finalizeGame(level);
        }

        @Override
        public void resetPlayer(@NotNull ServerPlayer player) {
            GameFunctions.resetPlayer(player);
        }

        @Override
        public void limitPlayerToBox(@NotNull ServerPlayer player, @NotNull AABB box) {
            GameFunctions.limitPlayerToBox(player, box);
        }

        @Override
        public boolean tryStartGameFromHorn(@NotNull ServerLevel level, @NotNull Player player) {
            GameState gameState = level.getData(ModAttachments.GAME_STATE);
            if (gameState.getGameStatus() != GameState.GameStatus.INACTIVE || TrainService.occupied(level)) {
                return false;
            }
            GameMode mode = gameState.getGameMode();
            return GameFunctions.startGame(level, mode, gameState.getMapEffect(), GameConstants.getInTicks(mode.defaultStartTime, 0));
        }

        @Override
        public void killPlayer(@NotNull Player victim, boolean spawnBody, @Nullable Player killer, @NotNull ResourceLocation reason) {
            GameFunctions.killPlayer(victim, spawnBody, killer, reason);
        }

        @Override
        public String[] getPlayerNoteLines(@NotNull Player player) {
            PlayerNoteState note = player.getData(ModAttachments.PLAYER_NOTE);
            return note.getLines();
        }

        @Override
        public boolean isPlayerNoteSet(@NotNull Player player) {
            return player.getData(ModAttachments.PLAYER_NOTE).isWritten();
        }

        @Override
        public int getItemCooldownTicks(@NotNull Item item) {
            return GameConstants.ITEM_COOLDOWNS.getOrDefault(item, 0);
        }
    }
}
