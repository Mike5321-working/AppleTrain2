package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.entity.FirecrackerEntity;
import com.mike5321.appletrain.entity.GrenadeEntity;
import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import com.mike5321.appletrain.entity.SeatEntity;
import com.mike5321.appletrain.scenery.SceneryWorldService;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Function;

/** Server thread only. Owns all temporary chunk tickets, pending jobs and network queues for this save. */
public final class TrainService {
    private static final String OWNER = "appletrain:train_run";
    private final TrainData data;
    final TrainNetwork network = new TrainNetwork();
    final SideService side;
    private final StationService stations = new StationService();
    private @Nullable ChunkLease inspection;
    private boolean verified;
    private @Nullable TrainBox demoSite;
    private @Nullable Assembly assembly;
    private @Nullable DemoTrain demo;
    private @Nullable Journey.Mode pending;
    private long pendingScenerySeed;
    private boolean checking;
    boolean restoring;
    private Consumer<String> output = AppleTrainMod.LOGGER::info;
    private VehicleState.Traction traction = VehicleState.Traction.MANUAL;

    private final Function<ServerLevel, ServerLevel> workshop;

    TrainService(TrainData data, Function<ServerLevel, ServerLevel> workshop) {
        this.data = data;
        this.workshop = workshop;
        this.side = new SideService(data);
    }

    public static TrainService get(ServerLevel level) { return TrainData.get(level).service; }

    public static @Nullable TrainRun active(ServerLevel level) {
        return level.dimension() == Level.OVERWORLD ? TrainData.get(level).active : null;
    }

    public static boolean occupied(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) return true;
        TrainData data = TrainData.get(level);
        return !data.available() || data.active != null || data.service.restoring || data.service.assembly != null || data.service.demo != null;
    }

    public static boolean relaxed(Player player) {
        return Workshop.is(player.level()) || player.level().getData(ModAttachments.TRAIN_STATE).modular() && !inRound(player);
    }

    public static boolean restoring(ServerLevel level) {
        return level.dimension() == Level.OVERWORLD && get(level).restoring;
    }

    public static boolean inRound(Player player) {
        if (Workshop.is(player.level())) return false;
        GameState game = player.level().getData(ModAttachments.GAME_STATE);
        if (!game.isRunning()) return false;
        if (player.level() instanceof ServerLevel level) {
            TrainRun run = active(level);
            return run == null || run.game != null && run.participant(player.getUUID());
        }
        return game.getRole(player) != null || player.isSpectator();
    }

    public void setTraction(VehicleState.Traction adapter) {
        traction = java.util.Objects.requireNonNull(adapter);
    }

    private void idle(ServerLevel world) {
        if (world.dimension() != Level.OVERWORLD || !data.available()) throw new IllegalStateException("只能在可用的主世界运行");
        if (demo != null || assembly != null || data.active != null || restoring) throw new IllegalStateException("已有列车或准备任务占用运行区");
        if (data.unfinishedDemo != null) throw new IllegalStateException("工地有未回收的演示建筑，请先核实后执行 demo rollback");
        if (world.getData(ModAttachments.GAME_STATE).getGameStatus() != GameState.GameStatus.INACTIVE) {
            throw new IllegalStateException("已有对局");
        }
    }

    boolean buildingDemo() { return demo != null || restoring && data.unfinishedDemo != null; }

    void createDemo(ServerLevel level, BlockPos site, BlockPos origin, Consumer<String> output) {
        createDemo(level, site, origin, output, false);
    }

    void createDemo(ServerLevel level, BlockPos site, BlockPos origin, Consumer<String> output, boolean expand) {
        idle(level);
        demo = new DemoTrain(workshop.apply(level), data, site, origin, expand);
        this.output = output;
    }

    void retryDemoRollback(Consumer<String> output) {
        if (data.unfinishedDemo == null || demo != null || assembly != null || restoring || data.active != null) {
            throw new IllegalStateException("没有可重试的演示建筑回收记录");
        }
        this.output = output;
        restoring = true;
    }

    void prepare(ServerLevel level, String plan, Journey.Mode mode, boolean check, long seed, Consumer<String> output) {
        idle(level);
        TrainPlan selectedPlan = data.plan(plan);
        assembly = new Assembly(level, workshop.apply(level), data, selectedPlan, mode, seed);
        pending = mode;
        pendingScenerySeed = (mode == Journey.Mode.GAME || seed == 0L)
                ? SceneryWorldService.nextRandomSeed(level)
                : seed;
        checking = check;
        this.output = output;
        // For a match, send luggage before touching scenery and use the actual assembled envelope once.
        if (!check && mode != Journey.Mode.GAME) {
            SceneryWorldService.beginForModularPlan(level, data, selectedPlan, pendingScenerySeed);
        }
        output.accept((check ? "检查 " : "准备 ") + plan + "，正在加载区块");
    }

    boolean constructing() { return assembly != null; }

    public boolean preparingGame() { return pending == Journey.Mode.GAME && assembly != null; }

    ServerLevel source(ServerLevel level) { return workshop.apply(level); }

    void preview(ServerLevel level, TrainPlan plan, @Nullable RoutePlan line, long seed,
                 java.util.Map<Integer, String> picks, Consumer<String> output) {
        idle(level);
        assembly = new Assembly(level, source(level), data, plan, Journey.Mode.PREVIEW, seed, line, picks);
        pending = Journey.Mode.PREVIEW;
        pendingScenerySeed = SceneryWorldService.nextRandomSeed(level);
        checking = false;
        this.output = output;
        SceneryWorldService.beginForModularPlan(level, data, plan, pendingScenerySeed);
        output.accept("正在准备草稿预览 " + plan.name());
    }

    public void prepareGame(ServerLevel level) {
        long seed = SceneryWorldService.nextRandomSeed(level);
        prepare(level, data.selected, Journey.Mode.GAME, false, seed, message -> {
            AppleTrainMod.LOGGER.info("[AppleTrain] {}", message);
            for (ServerPlayer player : level.players()) {
                if (player.hasPermissions(2)) player.sendSystemMessage(Component.literal(message));
            }
        });
    }

    public static void tick(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) return;
        TrainData data = TrainData.get(level);
        if (!data.available()) return;
        data.editor.tick(level);
        TrainService service = data.service;
        try {
            service.update(level);
        } catch (RuntimeException failure) {
            service.failed(level, failure);
        }
    }

    private void update(ServerLevel level) {
        if (restoring) {
            restore(level);
            return;
        }
        if (demo != null) {
            if (demo.tick()) {
                output.accept(demo.completion());
                demo.close();
                demo = null;
                output = AppleTrainMod.LOGGER::info;
            }
            return;
        }
        if (assembly != null) {
            if (!checking && (pending != Journey.Mode.GAME || data.active != null)) {
                SceneryWorldService.tickGeneration(level);
            }
            if (!assembly.prepare(output)) return;
            if (checking) {
                output.accept("检查通过");
                finishJob();
                return;
            }
            if (data.active == null) {
                data.active = assembly.begin();
                data.active.vehicle.onChange(data::setDirty);
                SceneryWorldService.beginForModularRun(level, data.active, pendingScenerySeed);
                publish(level);
            }
            data.setDirty();
            if (!assembly.place(data.active)) return;
            if (!SceneryWorldService.tickGeneration(level)) return;
            TrainRun run = data.active;
            if (run.mode == Journey.Mode.GAME) TrainGame.checkBoarding(level, run);
            run.journey.ready();
            output.accept("列车就绪 " + run.plan.name() + " · " + run.id + " @" + run.plan.origin().toShortString());
            finishJob();
            publish(level);
            return;
        }
        TrainRun run = data.active;
        if (run == null) return;
        if (!run.pendingBreaks.isEmpty()) {
            for (BlockPos pos : run.pendingBreaks) if (level.getBlockState(pos).isAir()) run.releaseBlock(pos);
            run.pendingBreaks.clear();
        }
        if (run.journey.phase() == Journey.Phase.RECYCLING) {
            recycle(level, run);
            return;
        }
        if (!run.journey.accessible()) return;
        int old = run.journey.speed();
        int before = run.platform.size();
        boolean changed = stations.tick(level, run);
        side.tick(level, run);
        if (old > 0 || changed || before != run.platform.size()) data.setDirty();
        if (changed || old != run.journey.speed() || before == 0 && run.platform.size() > 0 || level.getGameTime() % 20 == 0) {
            publish(level);
        }
        network.tick(level, run);
    }

    private void failed(ServerLevel level, RuntimeException failure) {
        String message = "列车操作失败 " + failure.getMessage();
        if (failure instanceof IllegalArgumentException || failure instanceof IllegalStateException) {
            AppleTrainMod.LOGGER.warn("{}", message);
        } else {
            AppleTrainMod.LOGGER.error(message, failure);
        }
        output.accept(message);
        boolean rollbackDemo = demo != null && data.unfinishedDemo != null;
        if (demo != null) {
            demo.close();
            demo = null;
        } else if (data.unfinishedDemo != null) {
            output.accept("演示建筑已保留，请核实现场后使用 demo rollback 重试");
        }
        boolean rollback = assembly != null;
        boolean game = pending == Journey.Mode.GAME;
        finishJob();
        closeInspection();
        stations.close();
        restoring = rollbackDemo;
        if (game) {
            SceneryWorldService.stopSession(level);
            TrainGame.cancel(level, message);
        }
        TrainRun run = data.active;
        if (run != null) {
            run.problem = message;
            run.journey.retire(!rollback);
            publish(level);
            for (ServerPlayer player : level.players()) if (player.hasPermissions(2)) player.sendSystemMessage(Component.literal(message));
        }
    }

    private void finishJob() {
        if (assembly != null) assembly.close();
        assembly = null;
        pending = null;
        checking = false;
        output = AppleTrainMod.LOGGER::info;
    }

    private void closeInspection() {
        if (inspection != null) inspection.close();
        inspection = null;
        verified = false;
        demoSite = null;
    }

    private boolean loaded(ServerLevel level, TrainRun run) {
        if (inspection == null) {
            inspection = new ChunkLease(level);
            for (CarInstance car : run.cars) inspection.include(car.box(), car.template());
            if (run.stationBox != null) inspection.include(run.stationBox, run.stationId);
            side.loaded(inspection, run.side);
        }
        return inspection.ready();
    }

    /** The catalogue is published only on completion. A partial demo has no templates to delete. */
    private void undoDemo(ServerLevel level, BlockJournal journal) {
        ServerLevel source = workshop.apply(level);
        if (journal.size() > 0) {
            if (inspection == null) {
                inspection = new ChunkLease(source);
                demoSite = journal.extent();
                inspection.include(demoSite, "demo");
            }
            if (!inspection.ready()) return;
            SiteCheck.checkPlayers(source, demoSite, "demo");
            if (!verified) {
                journal.verify(source, true);
                verified = true;
            }
            data.setDirty();
            if (!journal.remove(source, Placement.BUDGET)) return;
        }
        data.unfinishedDemo = null;
        data.setDirty();
        closeInspection();
        restoring = false;
        output.accept("已回收上次中断的演示建筑");
        output = AppleTrainMod.LOGGER::info;
    }

    private void restore(ServerLevel level) {
        if (data.unfinishedDemo != null) {
            undoDemo(level, data.unfinishedDemo);
            return;
        }
        TrainRun run = data.active;
        if (run == null) { restoring = false; return; }
        if (!loaded(level, run)) return;
        Journey.Phase phase = run.journey.phase();
        boolean interrupted = phase == Journey.Phase.PREPARING || phase == Journey.Phase.RECYCLING;
        run.body.verify(level, interrupted);
        run.platform.verify(level, run.station == TrainRun.Station.LEAVING || interrupted);
        if (!interrupted) side.restore(level, run);
        if (interrupted) {
            run.journey.retire(false);
        } else if (run.station == TrainRun.Station.BUILDING || run.station == TrainRun.Station.LEAVING) {
            run.station = TrainRun.Station.BLOCKED;
            StationService.closeDoors(level, run);
            run.problem = "站区切换被中断，检查现场后使用 speed 续行或 end 回收";
        } else if (run.station == TrainRun.Station.OPEN) {
            StationService.closeDoors(level, run);
            run.station = TrainRun.Station.WAITING;
        }
        if (run.mode == Journey.Mode.GAME && level.getData(ModAttachments.GAME_STATE).getGameStatus() == GameState.GameStatus.INACTIVE
                && !interrupted) {
            run.journey.retire(true);
            run.problem = "未找到对应对局，请核对后回收";
        }
        restoring = false;
        closeInspection();
        publish(level);
    }

    public void speed(ServerLevel level, int requested) {
        TrainRun run = data.active;
        if (restoring || run == null || !run.journey.accessible()) throw new IllegalStateException("没有就绪的列车");
        // Changing READY to STOPPED/RUNNING during the start fade would prevent boarding.
        if (run.game != null && run.players.isEmpty()) throw new IllegalStateException("正在等待玩家上车，对局开始后才能调速");
        if (run.ended && requested > 0) throw new IllegalStateException("已到终点，请结束后重新发车");
        if (requested < 0 || requested > Journey.MAX_SPEED) throw new IllegalArgumentException("车速范围为 0–" + Journey.MAX_SPEED);
        int speed = Math.max(0, Math.min(requested, traction.permittedSpeed(run.vehicle.id(), requested)));
        if (run.station == TrainRun.Station.LEAVING) run.resumeSpeed = speed;
        else if (speed > 0 && run.station != TrainRun.Station.NONE) stations.depart(level, run, speed);
        else run.journey.setSpeed(speed);
        if (requested > 0) run.cruiseSpeed = requested;
        publish(level);
    }

    String switchZone(ServerLevel level, String id) {
        TrainRun run = data.active;
        if (restoring || run == null || !run.journey.accessible() || run.ended) throw new IllegalStateException("没有可切换的行程");
        long distance = run.journey.units() / 72;
        Itinerary next = run.route.switchTo(id, distance);
        if (next != run.route) {
            if (!next.loops() && run.side != null && run.side.phase != SideRun.Phase.AWAY) {
                throw new IllegalStateException("请先结束接驳，再驶向终点");
            }
            run.route = next;
            publish(level);
        }
        long at = next.visits().getLast().at();
        return at > distance ? "将在 " + at + " m 进入 " + id : "已在 " + id;
    }

    void end(ServerLevel level, Journey.Mode mode) {
        if (restoring) throw new IllegalStateException("正在核对存档");
        if (pending == mode && assembly != null && data.active == null) {
            finishJob();
            return;
        }
        TrainRun run = data.active;
        if (run == null || run.mode != mode) throw new IllegalStateException("当前没有对应列车 " + mode);
        requireVacant(level, run);
        if (pending == mode) finishJob();
        retire(level, run);
    }

    static void requireVacant(ServerLevel level, TrainRun run) {
        StationService.checkVacant(level, run);
        if (run.side != null) BoardingBridge.requireClear(level, run, run.side);
        for (ServerPlayer player : level.players()) {
            if (run.intersects(player.getBoundingBox())) throw new IllegalStateException("车内仍有乘客 " + player.getName().getString());
        }
    }

    void retire(ServerLevel level, TrainRun run) {
        if (run != data.active) throw new IllegalStateException("列车已更换");
        run.journey.retire(false);
        stations.close();
        publish(level);
    }

    public boolean cancelGame(ServerLevel level) {
        return cancelGame(level, "已取消发车");
    }

    public boolean cancelGame(ServerLevel level, String message) {
        if (pending != Journey.Mode.GAME && (data.active == null || data.active.mode != Journey.Mode.GAME)) return false;
        if (assembly != null) finishJob();
        if (data.active != null) retire(level, data.active);
        SceneryWorldService.stopSession(level);
        TrainGame.cancel(level, message);
        return true;
    }

    private void recycle(ServerLevel level, TrainRun run) {
        if (!loaded(level, run)) return;
        requireVacant(level, run);
        if (!verified) {
            run.platform.verify(level, true);
            run.body.verify(level, true);
            verified = true;
        }
        if (!side.cleanup(level, run)) { data.setDirty(); return; }
        if (run.platform.size() > 0) {
            if (!run.platform.remove(level, Placement.BUDGET)) { data.setDirty(); return; }
        }
        if (!run.body.remove(level, Placement.BUDGET)) { data.setDirty(); return; }
        java.util.List<Entity> discard = new java.util.ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if ((entity instanceof SeatEntity || run.mode == Journey.Mode.GAME && isRoundEntity(entity))
                    && entity.getPersistentData().hasUUID(OWNER) && run.id.equals(entity.getPersistentData().getUUID(OWNER))) {
                discard.add(entity);
            }
        }
        for (Entity entity : discard) {
            entity.discard();
        }
        closeInspection();
        network.clear();
        data.active = null;
        publish(level);
        AppleTrainMod.LOGGER.info("Reclaimed train {}", run.id);
    }

    private static boolean isRoundEntity(Entity e) {
        return e instanceof PlayerBodyEntity || e instanceof GrenadeEntity || e instanceof FirecrackerEntity
                || e instanceof NoteEntity || e instanceof ItemEntity;
    }

    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.loadedFromDisk()) return;
        Entity entity = event.getEntity();
        if (!(entity instanceof SeatEntity) && !isRoundEntity(entity)) return;
        TrainRun run = active(level);
        if (run != null && run.journey.accessible() && run.intersects(entity.getBoundingBox())) {
            if (!(entity instanceof SeatEntity)) {
                if (run.mode != Journey.Mode.GAME || !level.getData(ModAttachments.GAME_STATE).isRunning()) return;
                if (entity instanceof ItemEntity item && item.getOwner() instanceof Player player && !run.players.contains(player.getUUID())) return;
            }
            entity.getPersistentData().putUUID(OWNER, run.id);
        }
    }

    void publish(ServerLevel level) {
        data.setDirty();
        level.getData(ModAttachments.TRAIN_STATE).publish(data.active == null ? null : data.active.view(level));
    }

    /** PlayerList.saveAll runs before the final world save, even without a logout event. */
    public static void recordPlayerSave(ServerPlayer player) {
        TrainData data = TrainData.get(player.serverLevel());
        TrainRun run = data.active;
        if (run == null) return;
        boolean aboard = player.level().dimension() == Level.OVERWORLD && run.intersects(player.getBoundingBox());
        if (aboard ? run.savedOccupants.add(player.getUUID()) : run.savedOccupants.remove(player.getUUID())) {
            data.setDirty();
        }
    }

    public static void disconnect(ServerPlayer player) {
        TrainData.get(player.serverLevel()).editor.disconnect(player.getUUID());
        TrainData data = TrainData.get(player.serverLevel());
        data.selections.remove(player.getUUID());
        data.service.network.forget(player.getUUID());
        data.service.side.forget(player.getUUID());
        TrainRun run = active(player.serverLevel());
        if (run != null) {
            run.platformReady.remove(player.getUUID());
            if (run.intersects(player.getBoundingBox())) {
                run.offline.add(player.getUUID());
                data.setDirty();
            }
        }
    }

    public static void join(ServerPlayer player) {
        TrainData data = TrainData.get(player.serverLevel());
        data.service.network.forget(player.getUUID());
        data.service.side.forget(player.getUUID());
        if (data.active != null && data.active.offline.remove(player.getUUID())) {
            data.setDirty();
        }
        if (player.level().dimension() != Level.OVERWORLD) return;
        var previous = data.pendingObservers.remove(player.getUUID());
        if (previous != null) {
            TrainGame.returnObserver(player, previous);
            data.setDirty();
        }
        if (data.pendingLobby.remove(player.getUUID())) {
            com.mike5321.appletrain.game.GameFunctions.resetPlayer(player);
            data.setDirty();
        }
    }

    public static boolean controlled(Level level, BlockPos lower) {
        if (level instanceof ServerLevel server) {
            TrainRun run = active(server);
            return run != null && (run.carAt(lower) != null || run.side != null && run.side.contains(lower));
        }
        TrainView view = level.getData(ModAttachments.TRAIN_STATE).view();
        return view != null && (view.contains(lower) || view.openDoors().contains(lower));
    }
}
