package com.mike5321.appletrain.state.sync;

import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.state.ModAttachments;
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
 * Central explicit synchronization pipeline dispatching world states to dimension players,
 * private player states to self only, and public player states to tracking players + self.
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
        boolean starting = game.getGameStatus() == GameState.GameStatus.STARTING;
        boolean outsideTrain = run != null && run.game() != null && !run.participant(viewer.getUUID());
        if ((starting && run == null) || outsideTrain) {
            var map = viewer.serverLevel().getData(ModAttachments.MAP_VARIABLES);
            boolean boarding = starting && game.boarding().invited(viewer.getUUID())
                    && map.getReadyArea().contains(viewer.position());
            if (!boarding) {
                // Do not fade the screen, mute audio or switch hotbar slots for an unrelated player.
                tag.putString("GameStatus", GameState.GameStatus.INACTIVE.name());
                tag.putInt("Fade", 0);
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

        CompoundTag selfTag = serializePlayerStateForSync(serverPlayer, kind, true);
        PacketDistributor.sendToPlayer(serverPlayer, new SyncPlayerStatePayload(serverPlayer.getId(), kind, selfTag));
        if (!kind.isPrivateOnly()) {
            CompoundTag publicTag = serializePlayerStateForSync(serverPlayer, kind, false);
            SyncPlayerStatePayload publicPayload = new SyncPlayerStatePayload(serverPlayer.getId(), kind, publicTag);
            int rangeBlocks = Math.max(64, (serverPlayer.server.getPlayerList().getViewDistance() + 1) * 16);
            double maxDistSq = (double) rangeBlocks * (double) rangeBlocks;
            for (ServerPlayer viewer : serverPlayer.serverLevel().players()) {
                if (viewer != serverPlayer && viewer.distanceToSqr(serverPlayer) <= maxDistSq) {
                    PacketDistributor.sendToPlayer(viewer, publicPayload);
                }
            }
        }
    }

    public static void syncPlayerStateToSelf(@NotNull ServerPlayer serverPlayer, @NotNull PlayerStateKind kind) {
        CompoundTag tag = serializePlayerStateForSync(serverPlayer, kind, true);
        PacketDistributor.sendToPlayer(serverPlayer, new SyncPlayerStatePayload(serverPlayer.getId(), kind, tag));
    }

    public static void syncAllSelfStates(@NotNull ServerPlayer player) {
        for (PlayerStateKind kind : PlayerStateKind.values()) {
            CompoundTag tag = serializePlayerStateForSync(player, kind, true);
            PacketDistributor.sendToPlayer(player, new SyncPlayerStatePayload(player.getId(), kind, tag));
        }
    }

    public static void syncPublicPlayerStatesToViewer(@NotNull ServerPlayer target, @NotNull ServerPlayer viewer) {
        for (PlayerStateKind kind : PlayerStateKind.values()) {
            if (kind.isPrivateOnly()) {
                continue;
            }
            CompoundTag tag = serializePlayerStateForSync(target, kind, false);
            PacketDistributor.sendToPlayer(viewer, new SyncPlayerStatePayload(target.getId(), kind, tag));
        }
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

        // Sync public states bidirectionally for players in the same dimension.
        for (ServerPlayer other : joiningPlayer.serverLevel().players()) {
            if (other != joiningPlayer) {
                syncPublicPlayerStatesToViewer(other, joiningPlayer);
                syncPublicPlayerStatesToViewer(joiningPlayer, other);
            }
        }
    }

    private static SyncServerConfigPayload createServerConfigPayload() {
        return new SyncServerConfigPayload(ServerConfig.isEnforceGameplayRestrictions());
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
        };
    }

    public static CompoundTag serializePlayerStateForSync(@NotNull ServerPlayer player, @NotNull PlayerStateKind kind, boolean includePrivate) {
        var provider = player.registryAccess();
        return switch (kind) {
            case POISON -> player.getData(ModAttachments.PLAYER_POISON).writeSyncTag();
            case NOTE -> player.getData(ModAttachments.PLAYER_NOTE).serializeNBT(provider);
            case PLAYER_VARS -> player.getData(ModAttachments.PLAYER_VARS).writeSyncTag();
            case STORY -> includePrivate ? player.level().getData(ModAttachments.JOURNEY).liveView(player) : new CompoundTag();
            case DOWNED -> player.getData(ModAttachments.PLAYER_DOWNED).writeSyncTag();
        };
    }
}
