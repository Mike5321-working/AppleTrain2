package com.mike5321.appletrain.state.sync;

import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import com.mike5321.appletrain.state.player.PlayerSkinState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.train.TrainRun;
import com.mike5321.appletrain.train.TrainService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;

/**
 * Central explicit synchronization pipeline replacing Cardinal Components API's AutoSyncedComponent.
 * Dispatches world states to dimension players, private player states to self only,
 * public player states to tracking players + self, and weapon skins to all connected players.
 */
public final class StateSyncManager {
    private StateSyncManager() {
    }

    public static void syncWorldState(@NotNull Level level, @NotNull WorldStateKind kind) {
        if (!(level instanceof ServerLevel serverLevel) || serverLevel.players().isEmpty()) {
            return;
        }
        if (kind == WorldStateKind.GAME) {
            for (ServerPlayer viewer : serverLevel.players()) {
                sendGame(viewer);
            }
            return;
        }
        CompoundTag tag = serializeWorldStateForSync(serverLevel, kind);
        PacketDistributor.sendToPlayersInDimension(serverLevel, new SyncWorldStatePayload(kind, tag));
    }

    private static void sendGame(ServerPlayer viewer) {
        var game = viewer.serverLevel().getData(ModAttachments.GAME_STATE);
        CompoundTag tag = game.writeSyncTag(viewer);
        TrainRun run = TrainService.active(viewer.serverLevel());
        if (run != null && run.game() != null && !run.participant(viewer.getUUID())) {
            var map = viewer.serverLevel().getData(ModAttachments.MAP_VARIABLES);
            boolean boarding = game.getGameStatus() == GameState.GameStatus.STARTING && map.getReadyArea().contains(viewer.position());
            if (!boarding) {
                // Do not fade the screen, mute audio or switch hotbar slots for an unrelated player.
                tag.putString("GameStatus", GameState.GameStatus.INACTIVE.name());
                tag.putInt("Fade", 0);
                tag.putInt("PsychosActive", 0);
                tag.remove("LooseEndWinner");
            }
        }
        PacketDistributor.sendToPlayer(viewer, new SyncWorldStatePayload(WorldStateKind.GAME, tag));
    }

    public static void syncAllWorldStatesToPlayer(@NotNull ServerPlayer player) {
        ServerLevel serverLevel = player.serverLevel();
        for (WorldStateKind kind : WorldStateKind.values()) {
            if (kind == WorldStateKind.GAME) {
                sendGame(player);
                continue;
            }
            CompoundTag tag = serializeWorldStateForSync(serverLevel, kind);
            PacketDistributor.sendToPlayer(player, new SyncWorldStatePayload(kind, tag));
        }
    }

    public static void syncPlayerState(@NotNull Player player, @NotNull PlayerStateKind kind) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (kind == PlayerStateKind.MOOD) {
            PlayerMoodState mood = serverPlayer.getData(ModAttachments.PLAYER_MOOD);
            PacketDistributor.sendToPlayer(serverPlayer, new SyncPlayerStatePayload(
                    serverPlayer.getId(), PlayerStateKind.MOOD, mood.writeSyncTag(true)));
            PacketDistributor.sendToPlayersTrackingEntity(serverPlayer, new SyncPlayerStatePayload(
                    serverPlayer.getId(), PlayerStateKind.MOOD, mood.writeSyncTag(false)));
            return;
        }

        CompoundTag tag = serializePlayerStateForSync(serverPlayer, kind, true);
        SyncPlayerStatePayload payload = new SyncPlayerStatePayload(serverPlayer.getId(), kind, tag);
        if (kind.isPrivateOnly()) {
            PacketDistributor.sendToPlayer(serverPlayer, payload);
        } else {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(serverPlayer, payload);
        }
    }

    public static void syncAllSelfStates(@NotNull ServerPlayer player) {
        for (PlayerStateKind kind : PlayerStateKind.values()) {
            CompoundTag tag = serializePlayerStateForSync(player, kind, true);
            PacketDistributor.sendToPlayer(player, new SyncPlayerStatePayload(player.getId(), kind, tag));
        }
        PlayerSkinState skinState = player.getData(ModAttachments.PLAYER_SKIN);
        PacketDistributor.sendToPlayer(player, new SyncPlayerSkinsPayload(player.getUUID(), skinState.getAllSkins()));
    }

    public static void syncPublicPlayerStatesToViewer(@NotNull ServerPlayer target, @NotNull ServerPlayer viewer) {
        for (PlayerStateKind kind : PlayerStateKind.values()) {
            if (kind.isPrivateOnly()) {
                continue;
            }
            CompoundTag tag = serializePlayerStateForSync(target, kind, false);
            PacketDistributor.sendToPlayer(viewer, new SyncPlayerStatePayload(target.getId(), kind, tag));
        }
        PlayerSkinState skinState = target.getData(ModAttachments.PLAYER_SKIN);
        PacketDistributor.sendToPlayer(viewer, new SyncPlayerSkinsPayload(target.getUUID(), skinState.getAllSkins()));
    }

    public static void syncPlayerSkins(@NotNull Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        PlayerSkinState skinState = serverPlayer.getData(ModAttachments.PLAYER_SKIN);
        PacketDistributor.sendToAllPlayers(new SyncPlayerSkinsPayload(serverPlayer.getUUID(), skinState.getAllSkins()));
    }

    public static void syncServerConfigToPlayer(@NotNull ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, createServerConfigPayload());
    }

    public static void syncServerConfigToAll(@NotNull MinecraftServer server) {
        if (server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        PacketDistributor.sendToAllPlayers(createServerConfigPayload());
    }

    public static void syncAllToPlayerOnJoin(@NotNull ServerPlayer joiningPlayer) {
        syncServerConfigToPlayer(joiningPlayer);
        syncAllWorldStatesToPlayer(joiningPlayer);
        syncAllSelfStates(joiningPlayer);

        MinecraftServer server = joiningPlayer.server;
        // Broadcast joining player's skins to everyone else and send all existing players' skins to joining player.
        PlayerSkinState joiningSkins = joiningPlayer.getData(ModAttachments.PLAYER_SKIN);
        SyncPlayerSkinsPayload joiningSkinsPayload = new SyncPlayerSkinsPayload(joiningPlayer.getUUID(), joiningSkins.getAllSkins());
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (other == joiningPlayer) {
                continue;
            }
            PacketDistributor.sendToPlayer(other, joiningSkinsPayload);
            PlayerSkinState otherSkins = other.getData(ModAttachments.PLAYER_SKIN);
            PacketDistributor.sendToPlayer(joiningPlayer, new SyncPlayerSkinsPayload(other.getUUID(), otherSkins.getAllSkins()));
        }

        // Sync public states bidirectionally for players in the same dimension.
        for (ServerPlayer other : joiningPlayer.serverLevel().players()) {
            if (other != joiningPlayer) {
                syncPublicPlayerStatesToViewer(other, joiningPlayer);
                syncPublicPlayerStatesToViewer(joiningPlayer, other);
            }
        }
    }

    private static SyncServerConfigPayload createServerConfigPayload() {
        return new SyncServerConfigPayload(
                ServerConfig.isEnforceGameplayRestrictions(),
                ServerConfig.isAllowFreeWeaponSkins()
        );
    }

    public static CompoundTag serializeWorldStateForSync(@NotNull ServerLevel level, @NotNull WorldStateKind kind) {
        var provider = level.registryAccess();
        return switch (kind) {
            case GAME -> level.getData(ModAttachments.GAME_STATE).writeSyncTag(null);
            case TRAIN -> level.getData(ModAttachments.TRAIN_STATE).writeSyncTag(provider);
            case MAP_VARIABLES -> level.getData(ModAttachments.MAP_VARIABLES).serializeNBT(provider);
            case BLACKOUT -> level.getData(ModAttachments.BLACKOUT_STATE).writeSyncTag();
            case GAME_TIME -> level.getData(ModAttachments.GAME_TIME).serializeNBT(provider);
            case AUTO_START -> level.getData(ModAttachments.AUTO_START).serializeNBT(provider);
            case ROUND_END -> level.getData(ModAttachments.ROUND_END).serializeNBT(provider);
        };
    }

    public static CompoundTag serializePlayerStateForSync(@NotNull ServerPlayer player, @NotNull PlayerStateKind kind, boolean includePrivate) {
        var provider = player.registryAccess();
        return switch (kind) {
            case MOOD -> player.getData(ModAttachments.PLAYER_MOOD).writeSyncTag(includePrivate);
            case SHOP -> player.getData(ModAttachments.PLAYER_SHOP).serializeNBT(provider);
            case POISON -> player.getData(ModAttachments.PLAYER_POISON).writeSyncTag();
            case PSYCHO -> player.getData(ModAttachments.PLAYER_PSYCHO).serializeNBT(provider);
            case NOTE -> player.getData(ModAttachments.PLAYER_NOTE).serializeNBT(provider);
            case PLAYER_VARS -> player.getData(ModAttachments.PLAYER_VARS).serializeNBT(provider);
        };
    }
}
