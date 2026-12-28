package com.mike5321.appletrain.state;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.state.player.PlayerNoteState;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import com.mike5321.appletrain.state.saved.LegacyCcaImporter;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.util.ClientHooks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Common event handler driving world/player state ticking, join/dimension/respawn/tracking sync,
 * legacy Wathe CCA world import, server config resync, and Phase 2 {@link GameplayHooks} binding.
 */
public final class StateEventHandler {
    private StateEventHandler() {
    }

    public static void register(IEventBus modEventBus) {
        GameplayHooks.setHandler(new Phase2GameplayHandler());

        modEventBus.addListener(StateEventHandler::onConfigReloading);

        NeoForge.EVENT_BUS.addListener(StateEventHandler::onLevelLoad);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onLevelTickPost);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onPlayerTickPost);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(StateEventHandler::onStartTracking);
    }

    private static void onConfigReloading(final ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == ServerConfig.SPEC) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                server.execute(() -> StateSyncManager.syncServerConfigToAll(server));
            }
        }
    }

    private static void onLevelLoad(final LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            LegacyCcaImporter.tryImportOnLevelLoad(serverLevel);
        }
    }

    private static void onLevelTickPost(final LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            serverLevel.getData(ModAttachments.GAME_STATE).serverTick();
            serverLevel.getData(ModAttachments.TRAIN_STATE).serverTick();
            serverLevel.getData(ModAttachments.BLACKOUT_STATE).serverTick();
            serverLevel.getData(ModAttachments.GAME_TIME).tick();
            serverLevel.getData(ModAttachments.AUTO_START).tick();
        }
    }

    private static void onPlayerTickPost(final PlayerTickEvent.Post event) {
        Player player = event.getEntity();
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
            StateSyncManager.syncAllToPlayerOnJoin(serverPlayer);
        }
    }

    private static void onPlayerChangedDimension(final PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            StateSyncManager.syncAllWorldStatesToPlayer(serverPlayer);
            StateSyncManager.syncAllSelfStates(serverPlayer);
            for (ServerPlayer other : serverPlayer.serverLevel().players()) {
                if (other != serverPlayer) {
                    StateSyncManager.syncPublicPlayerStatesToViewer(other, serverPlayer);
                }
            }
        }
    }

    private static void onPlayerRespawn(final PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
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
     * Phase 2 GameplayHooks implementation backed by real NeoForge Data Attachments.
     * Phase 3 will subclass/replace this with full GameFunctions round logic and custom NeoForge events.
     */
    public static class Phase2GameplayHandler implements GameplayHooks.Handler {
        @Override
        public boolean isTrainMoving(@NotNull Level level) {
            return level.getData(ModAttachments.TRAIN_STATE).getSpeed() > 0;
        }

        @Override
        public boolean isGameRunning(@NotNull Level level) {
            return level.getData(ModAttachments.GAME_STATE).isRunning();
        }

        @Override
        public int getReadyPlayerCount(@NotNull Level level) {
            AABB readyArea = level.getData(ModAttachments.MAP_VARIABLES).getReadyArea();
            int count = 0;
            for (Player player : level.players()) {
                if (readyArea.contains(player.position())) {
                    count++;
                }
            }
            return count;
        }

        @Override
        public void startGame(@NotNull ServerLevel level, @NotNull GameMode gameMode, @NotNull MapEffect mapEffect, int timeTicks) {
            GameState game = level.getData(ModAttachments.GAME_STATE);
            if (gameMode == ModGameModes.MURDER && level.random.nextFloat() <= game.getSecretMurderRoundChance()) {
                gameMode = ModGameModes.SECRET_MURDER;
            }
            int playerCount = this.getReadyPlayerCount(level);
            game.setGameMode(gameMode);
            game.setMapEffect(mapEffect);
            level.getData(ModAttachments.GAME_TIME).setResetTime(timeTicks);

            if (playerCount >= gameMode.minPlayerCount) {
                game.setGameStatus(GameState.GameStatus.STARTING);
            } else {
                for (ServerPlayer player : level.players()) {
                    player.displayClientMessage(Component.translatable("game.start_error.not_enough_players", gameMode.minPlayerCount), true);
                }
            }
        }

        @Override
        public void stopGame(@NotNull ServerLevel level) {
            level.getData(ModAttachments.GAME_STATE).setGameStatus(GameState.GameStatus.STOPPING);
        }

        @Override
        public void initializeGame(@NotNull ServerLevel level) {
            GameState game = level.getData(ModAttachments.GAME_STATE);
            level.getData(ModAttachments.GAME_TIME).reset();
            game.setGameStatus(GameState.GameStatus.ACTIVE);
        }

        @Override
        public void finalizeGame(@NotNull ServerLevel level) {
            GameState game = level.getData(ModAttachments.GAME_STATE);
            level.getData(ModAttachments.BLACKOUT_STATE).reset();
            level.getData(ModAttachments.TRAIN_STATE).setSpeed(0);
            level.getData(ModAttachments.GAME_TIME).reset();
            game.clearRoleMap();
            game.setGameStatus(GameState.GameStatus.INACTIVE);
            level.getData(ModAttachments.TRAIN_STATE).setTime(0);
        }

        @Override
        public void limitPlayerToBox(@NotNull ServerPlayer player, @NotNull AABB box) {
            Vec3 pos = player.position();
            if (!box.contains(pos)) {
                double x = Math.min(Math.max(pos.x, box.minX), box.maxX);
                double y = Math.min(Math.max(pos.y, box.minY), box.maxY);
                double z = Math.min(Math.max(pos.z, box.minZ), box.maxZ);
                player.teleportTo(x, y, z);
            }
        }

        @Override
        public boolean tryStartGameFromHorn(@NotNull ServerLevel level, @NotNull Player player) {
            GameState gameState = level.getData(ModAttachments.GAME_STATE);
            if (gameState.isRunning()) {
                return false;
            }
            GameMode mode = gameState.getGameMode();
            this.startGame(level, mode, gameState.getMapEffect(), GameConstants.getInTicks(mode.defaultStartTime, 0));
            return true;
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

            // Prefer client synced skin cache when available on client, otherwise query server player attachment.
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
            if (!ServerConfig.isAllowFreeWeaponSkins()) {
                return;
            }
            String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            if (player.level().isClientSide) {
                ClientHooks.sendSetWeaponSkin(itemPath, skinName);
            } else {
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
