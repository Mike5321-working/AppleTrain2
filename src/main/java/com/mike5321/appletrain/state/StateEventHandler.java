package com.mike5321.appletrain.state;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.api.event.AllowPlayerOpenLockedDoorEvent;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import com.mike5321.appletrain.state.saved.LegacyCcaImporter;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.util.ClientHooks;
import com.mike5321.appletrain.train.TrainGame;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import com.mike5321.appletrain.train.Workshop;
import com.mike5321.appletrain.train.Yard;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Common event handler driving world/player state ticking, join/dimension/respawn/tracking sync,
 * legacy Wathe CCA world import, server config resync, and full {@link GameplayHooks} binding.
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
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onLevelLoad);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onLevelTickPost);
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

    private static void onLevelLoad(final LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel serverLevel && !Workshop.is(serverLevel) && !Yard.isolated(serverLevel)) {
            LegacyCcaImporter.tryImportOnLevelLoad(serverLevel);
        }
    }

    private static void onLevelTickPost(final LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            // LevelTickEvent.Post also fires during /tick freeze. Advance only on actual world ticks.
            if (Workshop.is(serverLevel) || Yard.building(serverLevel) || !serverLevel.tickRateManager().runsNormally()) return;
            TrainService.tick(serverLevel);
            if (TrainService.restoring(serverLevel) || Yard.trial(serverLevel)) return;
            serverLevel.getData(ModAttachments.GAME_STATE).serverTick();
            serverLevel.getData(ModAttachments.TRAIN_STATE).serverTick();
            serverLevel.getData(ModAttachments.BLACKOUT_STATE).serverTick();
            serverLevel.getData(ModAttachments.GAME_TIME).tick();
            if (!TrainService.occupied(serverLevel)) serverLevel.getData(ModAttachments.AUTO_START).tick();
        }
    }

    private static void onPlayerTickPost(final PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player instanceof ServerPlayer p) Yard.enforce(p);
        if (Yard.isolated(player.level())) return;
        if (Workshop.is(player.level())) {
            if (player instanceof ServerPlayer serverPlayer) Workshop.enforce(serverPlayer);
            return;
        }
        if (TrainService.relaxed(player) || !player.level().tickRateManager().runsNormally()) return;
        if (player.level().isClientSide) {
            player.getData(ModAttachments.PLAYER_MOOD).clientTick();
            player.getData(ModAttachments.PLAYER_POISON).clientTick();
            player.getData(ModAttachments.PLAYER_PSYCHO).clientTick();
        } else {
            player.getData(ModAttachments.PLAYER_MOOD).serverTick();
            player.getData(ModAttachments.PLAYER_POISON).serverTick();
            player.getData(ModAttachments.PLAYER_PSYCHO).serverTick();
        }
    }

    private static void onPlayerLoggedIn(final PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            Yard.reconnect(serverPlayer);
            Workshop.enforce(serverPlayer);
            TrainService.join(serverPlayer);
            ServerLevel serverLevel = serverPlayer.serverLevel();
            TrainRun run = TrainService.active(serverLevel);
            if (Workshop.is(serverLevel) || Yard.isolated(serverLevel) || run != null && (!run.participant(serverPlayer.getUUID()) || run.observer(serverPlayer.getUUID()))) {
                if (run != null && serverLevel.getData(ModAttachments.GAME_STATE).isRunning()) {
                    TrainGame.spectateIfNeeded(serverPlayer, run);
                }
                StateSyncManager.syncAllToPlayerOnJoin(serverPlayer);
                return;
            }
            GameState gameState = serverLevel.getData(ModAttachments.GAME_STATE);
            PlayerPsychoState psycho = serverPlayer.getData(ModAttachments.PLAYER_PSYCHO);

            if (!gameState.isRunning()) {
                // Player reconnected after a round ended: sanitize stale psycho/poison without altering world count
                if (psycho.getPsychoTicks() > 0) {
                    psycho.clearWithoutDecrementingWorldCount();
                }
                if (serverPlayer.getData(ModAttachments.PLAYER_POISON).poisonTicks > -1) {
                    serverPlayer.getData(ModAttachments.PLAYER_POISON).reset();
                }
                com.mike5321.appletrain.compat.VoiceChatCompat.resetPlayer(serverPlayer.getUUID());
            } else if (gameState.getRole(serverPlayer) == null) {
                // Late joiner (or reconnect into a new round they aren't part of): clean stale state & spectate
                if (GameFunctions.isPlayerAliveAndSurvival(serverPlayer)) {
                    serverPlayer.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                    serverPlayer.getInventory().clearContent();
                    serverPlayer.getData(ModAttachments.PLAYER_MOOD).reset();
                    serverPlayer.getData(ModAttachments.PLAYER_SHOP).reset();
                    serverPlayer.getData(ModAttachments.PLAYER_POISON).reset();
                    psycho.clearWithoutDecrementingWorldCount();
                    serverPlayer.getData(ModAttachments.PLAYER_VARS).reset();
                    serverPlayer.getData(ModAttachments.PLAYER_NOTE).reset();
                    var specPos = serverLevel.getData(ModAttachments.MAP_VARIABLES).getSpectatorSpawnPos();
                    serverPlayer.teleportTo(serverLevel, specPos.pos.x, specPos.pos.y, specPos.pos.z, specPos.yaw, specPos.pitch);
                }
                if (serverPlayer.isSpectator()) {
                    com.mike5321.appletrain.compat.VoiceChatCompat.addPlayer(serverPlayer.getUUID());
                }
            } else {
                if (psycho.getPsychoTicks() > 0) {
                    // Mid-round reconnect of an active psycho participant: restore world psycho count & snap bat slot
                    gameState.setPsychosActive(gameState.getPsychosActive() + 1);
                    if (GameFunctions.isPlayerAliveAndSurvival(serverPlayer)) {
                        psycho.selectBatHotbarSlot();
                    }
                }
                if (serverPlayer.isSpectator()) {
                    com.mike5321.appletrain.compat.VoiceChatCompat.addPlayer(serverPlayer.getUUID());
                }
            }

            StateSyncManager.syncAllToPlayerOnJoin(serverPlayer);
        }
    }

    private static void onPlayerLoggedOut(final PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            TrainService.disconnect(serverPlayer);
            PlayerPsychoState psycho = serverPlayer.getData(ModAttachments.PLAYER_PSYCHO);
            if (psycho.getPsychoTicks() > 0) {
                GameState gameState = serverPlayer.serverLevel().getData(ModAttachments.GAME_STATE);
                gameState.setPsychosActive(gameState.getPsychosActive() - 1);
            }
        }
    }

    private static void onPlayerChangedDimension(final PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            Yard.enforce(serverPlayer);
            Workshop.enforce(serverPlayer);
            TrainService.join(serverPlayer);
            StateSyncManager.syncAllWorldStatesToPlayer(serverPlayer);
            StateSyncManager.syncAllSelfStates(serverPlayer);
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
            StateSyncManager.syncPlayerSkins(serverPlayer);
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
        public boolean tryResetTrain(@NotNull ServerLevel level) {
            return GameFunctions.tryResetTrain(level);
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
        public void onPlayerDrankCocktail(@NotNull Player player) {
            player.getData(ModAttachments.PLAYER_MOOD).drinkCocktail();
        }

        @Override
        public int getPsychoTicks(@NotNull Player player) {
            return player.getData(ModAttachments.PLAYER_PSYCHO).getPsychoTicks();
        }

        @Override
        public void toggleCreativePsycho(@NotNull Player player) {
            if (!player.level().isClientSide) {
                PlayerPsychoState psycho = player.getData(ModAttachments.PLAYER_PSYCHO);
                if (psycho.getPsychoTicks() > 0) {
                    psycho.stopPsycho();
                    psycho.sync();
                } else {
                    psycho.startPsycho();
                }
            }
        }

        @Override
        public @NotNull String getWeaponSkinName(@NotNull ItemStack stack) {
            String ownerRaw = stack.get(ModDataComponents.OWNER.get());
            if (ownerRaw == null || ownerRaw.isEmpty()) {
                return "default";
            }
            UUID ownerUuid;
            try {
                ownerUuid = UUID.fromString(ownerRaw);
            } catch (IllegalArgumentException ignored) {
                return "default";
            }
            String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();

            String clientSkin = ClientHooks.getClientWeaponSkin(ownerUuid, itemPath);
            if (clientSkin != null) {
                return clientSkin;
            }
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                ServerPlayer owner = server.getPlayerList().getPlayer(ownerUuid);
                if (owner != null) {
                    return owner.getData(ModAttachments.PLAYER_SKIN).getSkin(itemPath);
                }
            }
            return "default";
        }

        @Override
        public void setWeaponSkinName(@NotNull Player player, @NotNull ItemStack stack, @NotNull String skinName) {
            String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            if (player.level().isClientSide) {
                if (!ClientHooks.isAllowFreeWeaponSkins()) {
                    return;
                }
                ClientHooks.sendSetWeaponSkin(itemPath, skinName);
            } else {
                if (!ServerConfig.isAllowFreeWeaponSkins()) {
                    return;
                }
                player.getData(ModAttachments.PLAYER_SKIN).setSkin(itemPath, skinName);
            }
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
