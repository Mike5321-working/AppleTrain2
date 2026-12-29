package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

/** One authoritative transition from display-only scenery to a walkable platform. Fail closed. */
final class StationService implements AutoCloseable {
    private ChunkLease chunks;
    private Placement building;
    private SiteCheck survey;
    private int waiting;
    private String approachError;

    private void preload(ServerLevel level, TrainRun run, TemplateSnapshot station) {
        if (chunks != null) return;
        TrainBox box = Assembly.platformAt(run.plan.origin(), station);
        chunks = new ChunkLease(level);
        survey = new SiteCheck();
        survey.add(box, station.template.name(), chunks);
        for (CarInstance car : run.cars) chunks.include(car.box(), car.template());
        approachError = null;
    }

    private static TemplateSnapshot station(TrainRun run, Itinerary.Occurrence at) {
        return at.segment().layers().stream().map(run.scenes::get)
                .filter(s -> s.template.scenery().station()).findFirst().orElseThrow();
    }

    private void arrive(ServerLevel level, TrainRun run, Itinerary.Occurrence at) {
        TemplateSnapshot snapshot = station(run, at);
        preload(level, run, snapshot);
        run.station = TrainRun.Station.BUILDING;
        run.stationId = snapshot.template.name();
        run.stationEnd = at.end();
        run.stationBox = Assembly.platformAt(run.plan.origin(), snapshot);
        run.event(VehicleState.Change.ARRIVE);
        run.platformReady.clear();
        run.doors.clear();
        waiting = 0;
        building = null;
        survey = new SiteCheck();
        survey.add(run.stationBox, run.stationId, chunks);
    }

    boolean tick(ServerLevel level, TrainRun run) {
        if (run.station == TrainRun.Station.NONE) {
            if (run.journey.speed() == 0) return false;
            Itinerary.Occurrence next = run.route.nextStation(run.journey.units());
            if (next != null && next.stop() - run.distance() < 144) {
                TemplateSnapshot snapshot = station(run, next);
                preload(level, run, snapshot);
                if (chunks.ready() && approachError == null) {
                    try {
                        if (survey.tick(level)) approachError = "";
                    } catch (IllegalArgumentException e) {
                        approachError = e.getMessage();
                        notify(level, run, "站区预检 " + approachError);
                    }
                }
            }
            long lap = run.route.lap(run.journey.units() / 72);
            int segment = run.route.segmentAt(run.journey.units() / 72);
            boolean arrived = run.journey.advance(next != null ? next.stop() : run.route.terminus());
            long current = run.route.lap(run.journey.units() / 72);
            for (long i = lap; i < current; i++) run.event(VehicleState.Change.LAP);
            if (!arrived) return current != lap || segment != run.route.segmentAt(run.journey.units() / 72);
            if (next != null) {
                arrive(level, run, next);
            } else {
                finish(level, run);
            }
            return true;
        }
        if (run.station == TrainRun.Station.BLOCKED || run.station == TrainRun.Station.OPEN) return false;
        TemplateSnapshot snapshot = run.scenes.get(run.stationId);
        preload(level, run, snapshot);
        if (!chunks.ready()) return false;
        if (run.station == TrainRun.Station.LEAVING) {
            checkVacant(level, run);
            if (!run.platform.remove(level, Placement.BUDGET)) return false;
            run.station = TrainRun.Station.NONE;
            run.event(VehicleState.Change.DEPART);
            run.platformReady.clear();
            run.doors.clear();
            run.stationId = "";
            run.stationBox = null;
            run.stationEnd = -1;
            close();
            if (run.journey.units() / 72 == run.route.terminus()) finish(level, run);
            else run.journey.setSpeed(run.resumeSpeed);
            return true;
        }
        if (run.station == TrainRun.Station.BUILDING) {
            try {
                if (building == null) {
                    if (!survey.tick(level)) return false;
                    building = new Placement();
                    building.add(snapshot, run.stationBox, 0);
                }
                survey.checkPlayers(level);
                if (!building.tick(level, run.platform)) return false;
                run.platform.verify(level, false);
                findDoors(level, run, snapshot.template.scenery().side());
                TemplateTick.apply(level, snapshot, run.stationBox);
                run.station = TrainRun.Station.WAITING;
                building = null;
                return true;
            } catch (RuntimeException ex) {
                block(level, run, ex.getMessage());
                return true;
            }
        }
        if (run.station != TrainRun.Station.WAITING) return false;
        if (++waiting < 3) return false;
        if (!run.offline.isEmpty()) {
            if (waiting % 200 == 0) notify(level, run, "正在等待离线乘客返回，车门保持关闭");
            return false;
        }
        if (!clientsReady(level, run)) {
            if (waiting % 200 == 0) notify(level, run, "正在等待乘客客户端加载站台，车门保持关闭");
            return false;
        }
        try {
            run.platform.verify(level, false);
            findDoors(level, run, snapshot.template.scenery().side());
            for (BlockPos p : run.doors) {
                SmallDoorBlockEntity door = (SmallDoorBlockEntity) level.getBlockEntity(p);
                door.setPlatformOpen(true);
                if (!door.isOpen()) throw new IllegalStateException("车门无法开启 @" + p.toShortString());
            }
            run.station = TrainRun.Station.OPEN;
            notify(level, run, "已到站 " + run.stationId + "，站台可通行");
        } catch (RuntimeException ex) {
            block(level, run, ex.getMessage());
        }
        return true;
    }

    private static void finish(ServerLevel level, TrainRun run) {
        if (run.ended) return;
        run.ended = true;
        run.event(VehicleState.Change.TERMINUS);
        notify(level, run, "已到达终点 " + run.route.name());
    }

    private static void findDoors(ServerLevel level, TrainRun run, Direction side) {
        run.doors.clear();
        for (CarInstance car : run.cars) {
            TrainBox box = car.box();
            int z = side == Direction.NORTH ? box.min().getZ() : box.max().getZ();
            for (BlockPos p : BlockPos.betweenClosed(box.min().getX(), box.min().getY(), z, box.max().getX(), box.max().getY(), z)) {
                BlockState state = level.getBlockState(p);
                if (state.getBlock() instanceof TrainDoorBlock && state.getValue(SmallDoorBlock.FACING) == side
                        && state.getValue(SmallDoorBlock.HALF) == DoubleBlockHalf.LOWER
                        && level.getBlockEntity(p) instanceof SmallDoorBlockEntity door && !door.isBlasted() && !door.isJammed()
                        && run.stationBox.contains(p.relative(side)) && run.platform.owns(p.relative(side).below())
                        && TemplateSnapshot.safe(level, p.relative(side)) && TemplateSnapshot.safe(level, p.relative(side.getOpposite()))) {
                    run.doors.add(p.immutable());
                }
            }
        }
        if (run.doors.isEmpty()) throw new IllegalStateException("站台没有对齐且通畅的侧门");
    }

    private static boolean clientsReady(ServerLevel level, TrainRun run) {
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !run.intersects(p.getBoundingBox().inflate(3))) continue;
            if (!run.platformReady.contains(p.getUUID())) return false;
            BlockPos closest = run.doors.stream().min(java.util.Comparator.comparingDouble(pos -> pos.distToCenterSqr(p.position()))).orElseThrow();
            BlockPos landing = run.stationBox.contains(closest.north()) ? closest.north() : closest.south();
            if (!sent(p, new ChunkPos(closest)) || !sent(p, new ChunkPos(landing))) return false;
        }
        return true;
    }

    private static boolean sent(ServerPlayer player, ChunkPos chunk) {
        return player.getChunkTrackingView().contains(chunk) && !player.connection.chunkSender.isPending(chunk.toLong());
    }

    private static void block(ServerLevel level, TrainRun run, String reason) {
        closeDoors(level, run);
        run.station = TrainRun.Station.BLOCKED;
        run.problem = reason;
        notify(level, run, "站台保持关闭 " + reason);
    }

    static void closeDoors(ServerLevel level, TrainRun run) {
        for (BlockPos p : run.doors) {
            if (level.getBlockEntity(p) instanceof SmallDoorBlockEntity door) door.setPlatformOpen(false);
        }
    }

    static void checkVacant(ServerLevel level, TrainRun run) {
        if (!run.offline.isEmpty()) throw new IllegalStateException("有离线乘客未返回 " + run.offline);
        if (run.stationBox == null) return;
        AABB platform = run.stationBox.bounds().inflate(0, 2, 0);
        for (var player : level.players()) {
            if (platform.intersects(player.getBoundingBox()) || run.doors.stream().anyMatch(p -> new AABB(p).expandTowards(0, 1, 0).intersects(player.getBoundingBox()))) {
                throw new IllegalStateException("站台或门口还有乘客 " + player.getName().getString());
            }
        }
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, platform.inflate(1, 0, 1), ItemEntity::isAlive)) {
            if (platform.intersects(item.getBoundingBox()) || run.doors.stream()
                    .anyMatch(p -> new AABB(p).expandTowards(0, 1, 0).intersects(item.getBoundingBox()))) {
                throw new IllegalStateException("站台或门口有掉落物，请先取回");
            }
        }
    }

    void depart(ServerLevel level, TrainRun run, int speed) {
        checkVacant(level, run);
        if (run.station != TrainRun.Station.OPEN && run.station != TrainRun.Station.BLOCKED) throw new IllegalStateException("站台切换中");
        run.platform.verify(level, true);
        closeDoors(level, run);
        for (BlockPos p : run.doors) {
            if (!(level.getBlockEntity(p) instanceof SmallDoorBlockEntity door) || door.isOpen()) {
                throw new IllegalStateException("外门未关好 @" + p.toShortString());
            }
        }
        run.resumeSpeed = speed;
        run.station = TrainRun.Station.LEAVING;
        run.problem = "";
    }

    private static void notify(ServerLevel level, TrainRun run, String message) {
        AppleTrainMod.LOGGER.info("[{}] {}", run.id, message);
        for (ServerPlayer p : level.players()) {
            if (p.hasPermissions(2) || run.intersects(p.getBoundingBox())) p.sendSystemMessage(Component.literal(message));
        }
    }

    @Override public void close() {
        if (chunks != null) chunks.close();
        chunks = null;
        survey = null;
        building = null;
        waiting = 0;
        approachError = null;
    }
}
