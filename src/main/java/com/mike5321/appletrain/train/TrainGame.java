package com.mike5321.appletrain.train;

import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.compat.VoiceChatCompat;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.TrainState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Adapter from the existing game lifecycle. No role assignment or inventory mutation before boarding passes. */
public final class TrainGame {
    private TrainGame() {}

    public static boolean selected(ServerLevel level) {
        if (level != level.getServer().overworld()) return false;
        TrainData data = TrainData.get(level);
        return data.active != null ? data.active.game != null : !data.selected.isEmpty();
    }

    static void cancel(ServerLevel level, String message) {
        GameState game = level.getData(ModAttachments.GAME_STATE);
        game.cancelPendingMapReset();
        game.setGameStatus(GameState.GameStatus.INACTIVE);
        game.setFade(0);
        level.getData(ModAttachments.AUTO_START).reset();
        for (ServerPlayer p : GameFunctions.getReadyPlayerList(level)) p.sendSystemMessage(Component.literal(message));
    }

    static List<TrainTemplate.Spawn> checkBoarding(ServerLevel level, TrainRun run) {
        if (level.getData(ModAttachments.GAME_STATE).getGameMode() == ModGameModes.JOURNEY
                && run.route.terminus() == Long.MAX_VALUE) {
            throw new IllegalStateException("个人旅程需要有终点的线路，请选用固定线路再发车");
        }
        int count = GameFunctions.getReadyPlayerCount(level);
        if (count < level.getData(ModAttachments.GAME_STATE).getGameMode().minPlayerCount) {
            throw new IllegalStateException("准备区人数不足 " + count);
        }
        var areas = level.getData(ModAttachments.MAP_VARIABLES);
        BlockPos lobby = BlockPos.containing(areas.getSpawnPos().pos);
        if (run.contains(lobby) || !level.isInWorldBounds(lobby) || !level.getWorldBorder().isWithinBounds(lobby)
                || !TemplateSnapshot.safe(level, lobby)) {
            throw new IllegalStateException("大厅返回点不安全或位于列车内 @" + lobby.toShortString());
        }
        Map<BlockPos, TrainTemplate.Spawn> safe = new LinkedHashMap<>();
        List<TrainTemplate.Spawn> adjacent = new ArrayList<>();
        for (CarInstance car : run.cars) {
            for (TrainTemplate.Spawn spawn : car.spawns()) {
                BlockPos feet = car.box().world(spawn.feet());
                if (!TemplateSnapshot.safe(level, feet)) throw new IllegalStateException("出生点已无法使用 " + feet.toShortString());
                safe.put(feet, new TrainTemplate.Spawn(feet, spawn.yaw()));
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos next = feet.relative(side);
                    if (car.box().contains(next) && TemplateSnapshot.safe(level, next)) {
                        adjacent.add(new TrainTemplate.Spawn(next, spawn.yaw()));
                    }
                }
            }
        }
        if (safe.size() < count) for (var spawn : adjacent) safe.putIfAbsent(spawn.feet(), spawn);
        if (safe.size() < count) throw new IllegalStateException("安全出生点不足 " + safe.size() + "/" + count);
        List<TrainTemplate.Spawn> list = new ArrayList<>(safe.values());
        Collections.shuffle(list, new Random(run.seed));
        return list;
    }

    public static boolean board(ServerLevel level, TrainRun run, List<ServerPlayer> ready) {
        if (run.game == null || !run.players.isEmpty()) return false;
        if (run.journey.phase() != Journey.Phase.READY) {
            cancel(level, "列车不处于可上车状态，请检查运行区");
            return false;
        }
        List<TrainTemplate.Spawn> positions;
        try {
            run.body.verify(level, false);
            positions = checkBoarding(level, run);
        } catch (IllegalStateException error) {
            cancel(level, error.getMessage());
            TrainService.get(level).retire(level, run);
            return false;
        }
        for (int i = 0; i < ready.size(); i++) {
            ServerPlayer player = ready.get(i);
            TrainTemplate.Spawn spawn = positions.get(i);
            Vec3 dest = Vec3.atBottomCenterOf(spawn.feet());
            run.players.add(player.getUUID());
            player.setGameMode(GameType.ADVENTURE);
            Workshop.teleport(player, level, dest, spawn.yaw(), 0);
        }
        for (ServerPlayer p : level.players()) spectateIfNeeded(p, run);
        TrainData.get(level).setDirty();
        return true;
    }

    /** A builder returning from the workshop outside the arena is not enrolled as a player. */
    public static void spectateIfNeeded(ServerPlayer player, TrainRun run) {
        if (run.game == null || run.players.contains(player.getUUID()) || player.isCreative()) return;
        ServerLevel level = player.serverLevel();
        var areas = level.getData(ModAttachments.MAP_VARIABLES);
        if (!run.observer(player.getUUID()) && !areas.getReadyArea().contains(player.position())
                && !areas.getPlayArea().contains(player.position())) return;
        if (run.spectators.putIfAbsent(player.getUUID(), player.gameMode.getGameModeForPlayer()) == null || !player.isSpectator()) {
            player.setGameMode(GameType.SPECTATOR);
            var target = areas.getSpectatorSpawnPos();
            Workshop.teleport(player, level, target.pos, target.yaw, target.pitch);
            VoiceChatCompat.addPlayer(player.getUUID());
            TrainData.get(level).setDirty();
        }
    }

    public static void distribute(ServerLevel level, TrainRun run, List<ServerPlayer> ready) {
        List<String> rooms = run.cars.stream().flatMap(car -> car.rooms().stream()).toList();
        if (!rooms.isEmpty()) {
            for (int i = 0; i < ready.size(); i++) {
                ServerPlayer player = ready.get(i);
                String room = rooms.get(i % rooms.size());
                if (run.keys.putIfAbsent(player.getUUID(), room) == null) {
                    HarpyExpressTrainMapEffect.giveRoom(player, room, 0);
                }
            }
        }
        TrainService.get(level).speed(level, 130);
    }

    public static List<ServerPlayer> participants(ServerLevel level) {
        TrainRun run = TrainService.active(level);
        return run == null ? level.players() : level.getPlayers(p -> run.players.contains(p.getUUID()));
    }

    static void returnObserver(ServerPlayer player, GameType previousMode) {
        var lobby = player.serverLevel().getData(ModAttachments.MAP_VARIABLES).getSpawnPos();
        player.setCamera(player);
        Workshop.teleport(player, player.serverLevel(), lobby.pos, lobby.yaw, lobby.pitch);
        player.setGameMode(previousMode);
        VoiceChatCompat.resetPlayer(player.getUUID());
    }

    public static void finish(ServerLevel level, TrainRun run) {
        TrainData data = TrainData.get(level);
        for (UUID id : run.players) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player == null || player.serverLevel() != level) data.pendingLobby.add(id);
            else GameFunctions.resetPlayer(player);
            run.offline.remove(id);
            run.savedOccupants.remove(id);
        }
        run.spectators.forEach((id, mode) -> {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player == null || player.serverLevel() != level) data.pendingObservers.put(id, mode);
            else returnObserver(player, mode);
            run.offline.remove(id);
            run.savedOccupants.remove(id);
        });
        TrainState train = level.getData(ModAttachments.TRAIN_STATE);
        train.setSnow(false);
        train.setFog(false);
        train.setHud(false);
        data.service.retire(level, run);
    }
}
