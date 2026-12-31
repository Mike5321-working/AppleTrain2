package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A single private line, with its own TrainData, world state, chunk leases and recovery journal. */
final class YardTrial {
    private YardTrial() {}
    static final List<String> LINES = List.of("auto", "snow_line", "parallel");
    private static final int REJOIN_TICKS = 600;

    static void sample(ServerPlayer p, String scene) {
        if (!Workshop.allowed(p) || Yard.isolated(p.level())) throw new IllegalStateException("请由管理员在主世界试车");
        Yard.checkEntry(p);
        var level = Yard.level(p, Yard.TRIAL);
        var trial = TrainData.get(level);
        if (trial.yard.pilot != null || trial.active != null || trial.service.constructing()) {
            throw new IllegalStateException("试跑线正忙，稍后再试");
        }
        var scope = SampleRide.catalogue(scene);
        trial.service.trial(level, scope, SampleRide.plan(scope), message -> {
            if (message.startsWith("列车操作失败") && !p.hasDisconnected()) p.sendSystemMessage(Component.literal(message));
        });
        trial.yard.pilot = p.getUUID();
        trial.yard.waitingForSample = p;
        trial.yard.absentTicks = 0;
        trial.setDirty();
    }

    static void start(ServerPlayer p, YardBook.Author author, String order, String route) {
        if (!Yard.building(p.level()) || !Yard.visiting(p) || !order.matches("[123]{1,3}") || !LINES.contains(route)) {
            throw new IllegalArgumentException("在车间选择一至三节自建车和许可线路");
        }
        var level = Yard.level(p, Yard.TRIAL);
        var trial = TrainData.get(level);
        if (trial.yard.pilot != null || trial.active != null || trial.service.constructing()) {
            throw new IllegalStateException("试跑线正忙，稍后再试");
        }
        var publicData = Yard.book(p).data;
        if (!publicData.templates.containsKey("engine") || !route.equals("auto") && !publicData.routes.containsKey(route)) {
            throw new IllegalStateException("依赖未就绪，请管理员安装演示车头和线路 " + route);
        }
        var scope = new TrainData();
        scope.templates.put("engine", publicData.template("engine", true));
        if (!route.equals("auto")) {
            var line = publicData.route(route);
            scope.routes.put(route, line);
            for (String ref : line.references()) scope.templates.put(ref, publicData.template(ref, false));
        }
        List<TrainPlan.Slot> cars = new ArrayList<>();
        cars.add(new TrainPlan.Slot(List.of("engine")));
        for (int i = 0; i < order.length(); i++) {
            int num = order.charAt(i) - '0';
            var car = author.bays.get(num);
            if (car == null) throw new IllegalArgumentException("工位 " + num + " 尚未建车");
            String id = car.draft.name();
            if (!scope.prototypes.containsKey(id)) {
                try {
                    var snapshot = car.check(p.serverLevel(), id, car.draft.revision());
                    scope.prototypes.put(id, snapshot);
                    scope.templates.put(id, snapshot.template);
                } catch (YardCar.Fault e) {
                    if (num == author.selected) throw e;
                    throw new IllegalArgumentException("请先切换至工位 " + num + " 修正 " + e.getMessage());
                }
            }
            cars.add(new TrainPlan.Slot(List.of(id)));
        }
        var plan = new TrainPlan("private_" + author.number, 1, new BlockPos(0, 100, 0), cars, route.equals("auto") ? "" : route);
        UUID owner = p.getUUID();
        trial.service.trial(level, scope, plan, message -> {
            var player = level.getServer().getPlayerList().getPlayer(owner);
            if (player != null && (message.startsWith("列车") || message.startsWith("private_"))) {
                player.sendSystemMessage(Component.literal("试跑 · " + message));
            }
        });
        trial.yard.pilot = owner;
        trial.yard.absentTicks = 0;
        trial.setDirty();
    }

    static TrainRun require(ServerPlayer p) {
        if (!Yard.trial(p.level())) throw new IllegalStateException("请先试跑");
        var data = TrainData.get(p.serverLevel());
        if (!p.getUUID().equals(data.yard.pilot) || data.active == null || !data.active.journey.accessible()
                || data.service.restoring) throw new IllegalStateException("试跑副本尚未就绪");
        return data.active;
    }

    static void seat(ServerPlayer p, TrainRun run, int number) {
        var level = Yard.level(p, Yard.TRIAL);
        if (!p.getUUID().equals(TrainData.get(level).yard.pilot) || !run.journey.accessible()) {
            throw new IllegalStateException("试跑副本未开放");
        }
        var car = run.cars.get(number - 1);
        var point = car.spawns().stream().filter(s -> TemplateSnapshot.safe(level, car.box().world(s.feet()))).findFirst()
                .orElseThrow(() -> new IllegalStateException("本节没有安全出生点"));
        Yard.move(p, level, Vec3.atBottomCenterOf(car.box().world(point.feet())), point.yaw(), 0);
        Yard.giveTool(p, SampleRide.active(run)
                ? com.mike5321.appletrain.registry.ModItems.TRAIN_REMOTE.get()
                : com.mike5321.appletrain.registry.ModItems.YARD_PASS.get(), 0, true);
    }

    static void release(ServerPlayer p) {
        ServerLevel level = p.server.getLevel(Yard.TRIAL);
        if (level == null) return;
        TrainData d = TrainData.get(level);
        if (p.getUUID().equals(d.yard.pilot)) {
            d.yard.pilot = null;
            d.setDirty();
        }
    }

    static void tick(ServerLevel level, TrainData d) {
        if (d.service.restoring) return;
        var book = d.yard;
        var run = d.active;
        if (book.waitingForSample != null) {
            var passenger = book.waitingForSample;
            if (d.service.constructing() && !passenger.hasDisconnected()) return;
            book.waitingForSample = null;
            if (SampleRide.active(run) && run.journey.accessible() && !passenger.hasDisconnected()) {
                try {
                    if (!Workshop.allowed(passenger) || Yard.isolated(passenger.level()))
                        throw new IllegalStateException("试车已取消，请在主世界重试");
                    d.service.speed(level, 36);
                    Yard.enterSample(passenger, run);
                    TrainControl.reply(passenger, "Dismiss", new CompoundTag());
                    passenger.sendSystemMessage(Component.literal("窗景试车已发车。右键【行车与观景遥控器】调速或结束试车并返回。"));
                    return;
                } catch (IllegalStateException | IllegalArgumentException e) {
                    passenger.sendSystemMessage(Component.literal(TrainControl.message(e)));
                }
            }
            book.pilot = null;
            d.setDirty();
        }
        if (run == null && !d.service.constructing()) {
            if (book.pilot != null) {
                book.pilot = null;
                d.setDirty();
            }
            return;
        }
        if (run != null && run.journey.phase() == Journey.Phase.RECYCLING) return;
        ServerPlayer p = book.pilot == null ? null : level.getServer().getPlayerList().getPlayer(book.pilot);
        if (p == null && book.pilot != null && ++book.absentTicks < REJOIN_TICKS) return;
        if (p != null && Yard.visiting(p) && Yard.isolated(p.level()) && (run == null || run.journey.phase() != Journey.Phase.RECOVERY)) {
            book.absentTicks = 0;
            if (!Yard.building(p.level()) || run == null || !run.journey.accessible() || SampleRide.active(run)) return;
            try {
                seat(p, run, 2);
                TrainControl.reply(p, "Dismiss", new CompoundTag());
                p.sendSystemMessage(Component.literal("私人试跑 · 右键【私人造车通行证】调速、换车或返回工位"));
                return;
            } catch (IllegalStateException | IllegalArgumentException e) {
                p.sendSystemMessage(Component.literal(TrainControl.message(e)));
            }
        }
        if (book.pilot != null) {
            book.pilot = null;
            d.setDirty();
        }
        // An expired offline pilot will be redirected to their bay on login, never to a reused train.
        if (!level.players().isEmpty()) return;
        if (run != null) {
            run.offline.clear();
            run.savedOccupants.clear();
        }
        try {
            d.service.end(level, Journey.Mode.PREVIEW);
        } catch (IllegalStateException e) {
            if (level.getGameTime() % 200 == 0) AppleTrainMod.LOGGER.warn("Private trial recovery: {}", e.getMessage());
        }
    }
}
