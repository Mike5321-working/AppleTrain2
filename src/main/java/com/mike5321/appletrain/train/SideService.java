package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.mike5321.appletrain.train.SideRun.Phase;

/** Coordinates an encounter without taking over the main journey clock or station logic. */
final class SideService {
    static final String CREW = "appletrain:escort";
    private final TrainData data;
    private final SidePackets packets = new SidePackets();
    private Assembly preparation;
    private SideRun staged;
    private Request request;
    private Docking drawing;
    private String problem = "";

    String problem() { return problem; }
    private ChunkLease lease;
    private SiteCheck survey;
    private Placement builder;
    private long lastNotice;
    private int missingCrew;
    private long lastTransition = -1;
    private record Request(UUID run, String name, SideRun.Port port, int car, String hatch, int error) {}

    SideService(TrainData data) { this.data = data; }

    static TrainRun live(TrainData data) {
        TrainRun run = data.active;
        if (run == null || !run.journey.accessible() || data.service.restoring || run.mode == Journey.Mode.PREVIEW
                || run.game != null && run.players.isEmpty()) {
            throw new IllegalStateException("需要已就绪的独立列车或运行中的对局");
        }
        return run;
    }

    private static void free(TrainRun run) {
        if (run.ended || run.station != TrainRun.Station.NONE) throw new IllegalStateException("已到站或在站区，禁止接驳");
    }

    boolean preparing() { return request != null; }

    void trigger(ServerLevel world, TrainPlan plan) {
        TrainRun run = live(data);
        free(run);
        if (preparing()) throw new IllegalStateException("正在准备副车");
        if (run.side != null) {
            if (run.side.phase != Phase.AWAY || !run.side.name.equals(plan.name()))
                throw new IllegalStateException("本趟仅能在副车完全离场后再次接驳同一辆车 " + run.side.name);
            recall(world, run, run.side);
            return;
        } else {
            preparation = new Assembly(world, data.service.source(world), data,
                    Docking.formation(data, plan, run.seed), Journey.Mode.PREVIEW, run.seed);
        }
        problem = "";
        request = new Request(run.id, plan.name(), null, 0, "", 0);
    }

    private void recall(ServerLevel world, TrainRun run, SideRun s) {
        if (s.phase != Phase.AWAY) throw new IllegalStateException("副车尚未离场");
        drawing = new Docking(world, run, s.name, s.cars, s.copies);
        problem = "";
        request = new Request(run.id, s.name, null, 0, "", 0);
    }

    void prepare(ServerLevel world, String name, int car, String door, int other, String hatch, int error) {
        TrainRun run = live(data);
        free(run);
        if (preparing() || run.side != null) throw new IllegalStateException("已有副车。本趟再次接近请用 side return");
        SideRun.Port port = SideRun.Port.of(run.cars, car, door);
        if (!run.body.owns(port.position())) throw new IllegalArgumentException("缺少本车侧门");
        BoardingBridge.door(world, port);
        TrainPlan plan = SideRun.layout(data, data.plan(name), run.seed, port, other, hatch);
        preparation = new Assembly(world, data.service.source(world), data, plan, Journey.Mode.PREVIEW, run.seed);
        problem = "";
        request = new Request(run.id, name, port, other, hatch, error);
    }

    void command(ServerLevel world, String action) {
        TrainRun run = live(data);
        if (preparing()) {
            if (action.equals("cancel")) { finishPreparation(); return; }
            throw new IllegalStateException("正在检查接驳位置，可取消后重试");
        }
        SideRun s = run.side;
        if (s == null) throw new IllegalStateException("请先请求副车");
        switch (action) {
            case "align" -> {
                if (s.phase != Phase.MATCHED) throw new IllegalStateException("需要并行状态");
                s.error = 0;
                s.state(Phase.APPROACH);
            }
            case "dock" -> {
                free(run);
                if (s.phase == Phase.BLOCKED) {
                    if (!s.committed) throw new IllegalStateException("未完成安装，请先撤离并重试");
                    BoardingBridge.verify(world, s);
                    s.state(Phase.WAITING);
                } else {
                    if (!s.aligned() || s.speed != run.speed()) {
                        failDock(run, s);
                        throw new IllegalStateException("尚未同速对齐 " + s.status());
                    }
                    s.dockRequested = true;
                }
            }
            case "cancel", "leave" -> {
                if (s.phase == Phase.AWAY || s.phase == Phase.DEPARTING || s.phase == Phase.REMOVING) {
                    throw new IllegalStateException("已在脱离或已离场");
                }
                if (s.model()) {
                    s.state(Phase.DEPARTING);
                    announce(world, run, "已取消接驳，副车驶离");
                } else {
                    if (s.open()) evacuate(world, run, s);
                    BoardingBridge.requireClear(world, run, s);
                    if (!s.open() || s.elapsed >= 20) pack(world, run, s);
                }
            }
            case "return" -> {
                free(run);
                if (s.randomPair) {
                    recall(world, run, s);
                    return;
                }
                BoardingBridge.door(world, s.main);
                Docking.requireGuest(s);
                checkTrack(run, s);
                s.approach();
                announce(world, run, "同一副车正在返回");
            }
            default -> throw new IllegalArgumentException("未知接驳请求");
        }
        data.service.publish(world);
    }

    private void evacuate(ServerLevel world, TrainRun run, SideRun s) {
        if (s.phase == Phase.EVACUATING) return;
        s.returning.clear();
        s.returning.addAll(s.aboard);
        for (ServerPlayer p : world.players()) if (BoardingBridge.obstructs(s, p)) s.returning.add(p.getUUID());
        s.state(Phase.EVACUATING);
        data.setDirty();
        announce(world, run, "副车准备分离，停止登车。请沿跳板回到主车");
    }

    /** Reserve a clear parallel corridor for the entire loop; a future station cannot silently replace this lane. */
    static void checkTrack(TrainRun run, SideRun s) {
        TrainBox lane = s.envelope;
        if (run.air != null && run.air.phase != AirRun.Phase.AWAY && run.air.lane.bounds().intersects(lane.bounds())) {
            throw new IllegalArgumentException("副车与空域重叠");
        }
        if (lane.length() > 112) throw new IllegalArgumentException("副线有效车长上限 112 米");
        for (CarInstance c : run.cars) if (lane.bounds().intersects(c.box().bounds())
                || s.bridge.bounds().intersects(c.box().bounds())) throw new IllegalArgumentException("两车或跳板净空重叠");
        if (run.route.segments().isEmpty()) throw new IllegalArgumentException("未绑定并行线路");
        long mileage = (long) run.distance();
        int required = lane.max().getX() - run.plan.origin().getX() + 58;
        if (!run.route.loops() && run.route.terminus() - mileage < 768) throw new IllegalArgumentException("并行段剩余不足 768 米");
        for (var segment : run.route.segments()) {
            if (!run.route.event() && !run.route.loops() && segment.end() + required < mileage) continue;
            if (segment.stop() >= 0) throw new IllegalArgumentException("并行走廊与站台重叠，请在驶离站区后请求");
            for (String id : segment.layers()) {
                TemplateSnapshot scene = run.scenes.get(id);
                if (scene == null) throw new IllegalStateException("缺少线路景物 " + id);
                int cy = run.plan.origin().getY() - scene.template.scenery().baseY();
                int cz = run.plan.origin().getZ() - scene.template.scenery().centerZ();
                for (int i = 0; i < scene.states.length; i++) {
                    if (scene.states[i].isAir()) continue;
                    BlockPos local = scene.local(i);
                    int y = local.getY() + cy, z = local.getZ() + cz;
                    if (lane.contains(new BlockPos(lane.min().getX(), y, z))
                            || s.bridge.contains(new BlockPos(s.bridge.min().getX(), y, z))) {
                        throw scene.error("副线净空被占", local);
                    }
                }
            }
        }
    }

    private void start(ServerLevel world, TrainRun run) {
        if (!preparing()) return;
        if (!run.id.equals(request.run)) { finishPreparation(); return; }
        free(run);
        if (drawing == null && staged == null) {
            if (!preparation.prepareVisitor()) return;
            var cars = preparation.begin().cars;
            var copies = preparation.vehicleCopies();
            if (request.port == null) {
                drawing = new Docking(world, run, request.name, cars, copies);
            } else {
                staged = new SideRun(request.name, run.id, cars, copies, request.port,
                        SideRun.Port.of(cars, request.car, request.hatch), request.error);
            }
            preparation.close();
            preparation = null;
        }
        try {
            if (staged == null) staged = drawing.draw(world);
            if (lease == null) {
                Docking.requireGuest(staged);
                checkTrack(run, staged);
                reserve(world, staged);
                survey = new SiteCheck();
                survey.add(staged.envelope, "副车", lease);
            }
            if (!lease.entitiesReady() || !survey.tick(world)) return;
            BoardingBridge.survey(world, staged);
        } catch (IllegalArgumentException | IllegalStateException blocked) {
            if (drawing == null || !drawing.remaining()) throw blocked;
            // Try at most one translated site per tick, without changing the saved visitor.
            close();
            staged = null;
            return;
        }
        survey = null;
        SideRun s = staged;
        if (run.grid != null) PowerService.fitVisitor(s);
        staged = null;
        finishPreparation();
        run.side = s;
        data.setDirty();
        announce(world, run, "副车 " + s.name + " 接近 · 主车 #" + s.main.number() + " " + s.main.name()
                + " ↔ NPC #" + s.guest.number() + " " + s.guest.name() + " · 开门后可登车");
    }

    private void finishPreparation() {
        if (staged != null) {
            staged = null;
            close();
        }
        if (preparation != null) preparation.close();
        preparation = null;
        request = null;
        drawing = null;
    }

    private void reserve(ServerLevel world, SideRun s) {
        if (lease != null) return;
        lease = new ChunkLease(world);
        lease.include(s.envelope, "副车");
        lease.include(s.bridge, "跳板");
        lease.include(new TrainBox(s.envelope.min().west(s.envelope.length() + 98), s.envelope.max().east(52)), "副线进出");
        lease.include(new TrainBox(s.main.position(), s.main.position()), "主车接点");
    }

    private void begin(ServerLevel world, TrainRun run, SideRun s) {
        if (!s.aligned() || s.speed != run.speed()) throw new IllegalStateException("同速锁定中断");
        Docking.requireGuest(s);
        if (survey == null) {
            survey = new SiteCheck();
            survey.add(s.envelope, "副车", lease);
        }
        if (!survey.tick(world)) return;
        BoardingBridge.survey(world, s);
        survey = null;
        builder = new Placement();
        for (int i = 0; i < s.cars.size(); i++) {
            // Room keys in a visiting train have their own namespace.
            builder.add(s.copies.get(i), s.cars.get(i).box(), 0);
        }
        s.dockRequested = false;
        s.committed = false;
        s.state(Phase.BUILDING);
        announce(world, run, "两车已同速锁定 · 正在铺设副车和跳板");
    }

    void skip(BlockPos pos) { if (builder != null) builder.skip(pos); }

    void checkDoorway(ServerLevel level, TrainRun run, SideRun s) {
        if (s.phase != Phase.OPEN) return;
        try { BoardingBridge.verify(level, s); }
        catch (IllegalStateException failure) {
            evacuate(level, run, s);
            warn(level, run, s, failure.getMessage());
        }
    }

    private void build(ServerLevel world, SideRun s) {
        SiteCheck.checkPlayers(world, s.envelope, "副车");
        if (builder == null) throw new IllegalStateException("副车拼装被中断，请撤离重试");
        if (!builder.tick(world, s.body)) return;
        s.body.verify(world, false);
        for (int i = 0; i < s.cars.size(); i++) {
            var copy = s.copies.get(i);
            TrainBox region = s.cars.get(i).box();
            for (int j = 0; j < copy.states.length; j++) {
                BlockPos pos = region.world(copy.local(j));
                if (copy.states[j].isAir() && !world.isEmptyBlock(pos)) throw new IllegalStateException("副车内有外来方块 @" + pos.toShortString());
            }
            TemplateTick.apply(world, copy, region);
        }
        BoardingBridge.build(world, s);
        s.committed = true;
        builder = null;
        s.state(Phase.WAITING);
    }

    /** After the last passenger has gone, commit every inventory exactly once before removing a single block. */
    private void pack(ServerLevel world, TrainRun run, SideRun s) {
        BoardingBridge.requireClear(world, run, s);
        s.body.verify(world, true);
        s.deck.verify(world, true);
        BoardingBridge.close(world, s);
        if (s.committed) {
            for (int i = 0; i < s.cars.size(); i++) {
                TrainBox dest = s.cars.get(i).box();
                TemplateSnapshot copy = s.copies.get(i);
                for (int j = 0; j < copy.states.length; j++) {
                    BlockPos pos = dest.world(copy.local(j));
                    if (!s.body.owns(pos)) continue;
                    var be = world.getBlockEntity(pos);
                    copy.states[j] = world.getBlockState(pos);
                    if (be == null) copy.entities.remove(j);
                    else copy.entities.put(j, be.saveWithoutMetadata(world.registryAccess()));
                }
                copy.ticks = TemplateTick.capture(world, copy, dest);
            }
            run.vehicle.record(s.main.address(run.vehicle), s.main.name(), VehicleState.Change.DOCK_CLOSED);
            s.vehicle.record(s.guest.address(s.vehicle), s.guest.name(), VehicleState.Change.DOCK_CLOSED);
            s.visual++;
        }
        s.committed = false;
        s.dockRequested = false;
        s.aboard.clear();
        s.returning.clear();
        builder = null;
        s.state(Phase.REMOVING);
        data.setDirty();
    }

    private static void failDock(TrainRun run, SideRun s) {
        run.vehicle.record(s.main.address(run.vehicle), s.main.name(), VehicleState.Change.DOCK_FAILED);
        s.vehicle.record(s.guest.address(s.vehicle), s.guest.name(), VehicleState.Change.DOCK_FAILED);
    }

    private void announce(ServerLevel world, TrainRun run, String info) {
        AppleTrainMod.LOGGER.info("[{}] {}", run.id, info);
        for (ServerPlayer p : world.players()) if (p.hasPermissions(2) || run.intersects(p.getBoundingBox())) {
            p.sendSystemMessage(Component.literal("§6[接驳] §f" + info));
        }
        lastNotice = world.getGameTime();
    }

    private void warn(ServerLevel world, TrainRun run, SideRun s, String warning) {
        if (!warning.equals(s.warning) || world.getGameTime() - lastNotice >= 120) announce(world, run, warning);
        s.warning = warning;
        data.setDirty();
    }

    private static boolean clearAt(TemplateSnapshot copy, BlockPos feet) {
        TrainBox box = copy.template.box();
        if (!box.contains(box.world(feet.above())) || !box.contains(box.world(feet.below()))) return false;
        return copy.states[copy.index(feet)].isAir() && copy.states[copy.index(feet.above())].isAir()
                && !copy.states[copy.index(feet.below())].isAir();
    }

    private static boolean ours(Entity entity, SideRun s) {
        return entity instanceof Villager && entity.getPersistentData().hasUUID(CREW)
                && s.vehicle.id().equals(entity.getPersistentData().getUUID(CREW));
    }

    private void crew(ServerLevel world, SideRun s) {
        Entity current = world.getEntity(s.crew);
        if (current != null && !ours(current, s)) throw new IllegalStateException("乘务员标识冲突");
        if (s.phase == Phase.AWAY || s.health <= 0) {
            if (current != null) current.discard();
            missingCrew = 0;
            return;
        }
        TemplateSnapshot copy = s.copies.get(s.crewSlot);
        int span = Math.max(0, copy.template.box().length() - 7) * 12;
        double step = s.walking < span ? 1.0 / 12 : -1.0 / 12;
        if (span > 0) {
            Vec3 next = s.crewAt.add(step, 0, 0);
            BlockPos feet = BlockPos.containing(next.add(Math.copySign(.35, step), 0, 0));
            if (clearAt(copy, feet)) {
                s.crewAt = next;
                s.walking = (s.walking + 1) % (2 * span);
            } else s.walking = step > 0 ? span : 0;
        }
        Vec3 pos = s.crewPosition();
        float yaw = step < 0 ? 90 : -90;
        if (current == null) {
            // Let saved entities finish joining the chunk before recreating a missing actor.
            if (++missingCrew < 10) return;
            Villager actor = Objects.requireNonNull(EntityType.VILLAGER.create(world));
            actor.setUUID(s.crew);
            actor.getPersistentData().putUUID(CREW, s.vehicle.id());
            actor.setNoAi(true);
            actor.setNoGravity(true);
            actor.setPersistenceRequired();
            actor.setInvulnerable(true);
            actor.setCustomName(Component.literal("副车乘务员"));
            actor.moveTo(pos.x, pos.y, pos.z, yaw, 0);
            if (!world.addFreshEntity(actor)) throw new IllegalStateException("乘务员加载失败");
            current = actor;
        }
        missingCrew = 0;
        Villager actor = (Villager) current;
        actor.setHealth(s.health);
        actor.setDeltaMovement(Vec3.ZERO);
        actor.moveTo(pos.x, pos.y, pos.z, yaw, 0);
        actor.setYBodyRot(yaw);
        actor.setYHeadRot(yaw);
    }

    private void progress(ServerLevel world, TrainRun run, SideRun s) {
        reserve(world, s);
        if (!lease.entitiesReady()) return;
        s.advance(run);
        crew(world, s);
        switch (s.phase) {
            case MATCHED -> {
                if (s.dockRequested) begin(world, run, s);
            }
            case BUILDING -> build(world, s);
            case WAITING -> {
                if (s.elapsed > 400) throw new IllegalStateException("等待客户端接收实体区域超时，确认后重新 dock");
                if (s.elapsed >= 8 && packets.ready(world, s)) {
                    BoardingBridge.open(world, run, s);
                    announce(world, run, "两侧门已开 · 可通行");
                }
            }
            case OPEN -> {
                BoardingBridge.observe(world, s);
                if (s.elapsed % 10 == 0) BoardingBridge.verify(world, s);
            }
            case EVACUATING -> {
                BoardingBridge.observe(world, s);
                if (s.elapsed >= 20 && s.elapsed % 5 == 0) pack(world, run, s);
            }
            case REMOVING -> {
                BoardingBridge.requireClear(world, run, s);
                if (s.deck.remove(world, Placement.BUDGET) && s.body.remove(world, Placement.BUDGET)) {
                    s.state(Phase.DEPARTING);
                    announce(world, run, "跳板已收回，副车超越主车驶离");
                }
            }
            case AWAY -> close();
            default -> {}
        }
    }

    void tick(ServerLevel world, TrainRun run) {
        try {
            start(world, run);
            SideRun s = run.side;
            if (s == null) return;
            if (s.phase != Phase.AWAY) {
                data.setDirty();
                progress(world, run, s);
            }
        } catch (RuntimeException failure) {
            finishPreparation();
            String message = TrainControl.message(failure);
            SideRun s = run.side;
            if (s == null || s.phase == Phase.AWAY) {
                problem = "请求副车失败 · " + message;
                announce(world, run, problem);
                return;
            }
            if (s.phase == Phase.OPEN) evacuate(world, run, s);
            if (s.phase != Phase.EVACUATING && s.phase != Phase.REMOVING && s.phase != Phase.BLOCKED) {
                s.dockRequested = false;
                survey = null;
                if (s.physical()) {
                    BoardingBridge.close(world, s);
                    s.state(Phase.BLOCKED);
                }
                failDock(run, s);
            }
            warn(world, run, s, message);
        }
        SideRun s = run.side;
        if (s == null) return;
        boolean changed = lastTransition != s.generation;
        if (changed) {
            lastTransition = s.generation;
            data.service.publish(world);
        }
        if (changed || s.phase != Phase.AWAY) packets.tick(world, run, s, changed);
    }

    void forget(UUID id) {
        packets.forget(id);
        if (data.active != null && data.active.side != null) data.active.side.ready.remove(id);
    }

    void loaded(ChunkLease inspection, SideRun s) {
        if (s == null || s.phase == Phase.AWAY) return;
        inspection.include(s.envelope, "副车");
        inspection.include(s.bridge, "跳板");
        BlockPos pos = BlockPos.containing(s.crewPosition());
        inspection.include(new TrainBox(pos.west(2), pos.east(2)), "乘务员");
    }

    void restore(ServerLevel world, TrainRun run) {
        SideRun s = run.side;
        if (s == null || s.phase == Phase.AWAY) return;
        s.generation++;
        if (!s.physical()) return;
        s.body.verify(world, true);
        s.deck.verify(world, true);
        if (s.phase == Phase.BUILDING) {
            s.state(Phase.BLOCKED);
            s.warning = "副车组装中断，请用 side cancel 安全收回后重试";
        } else if (s.open()) {
            // Keep an already open crossing passable for saved occupants, including disconnected players.
            try {
                BoardingBridge.verify(world, s);
                BoardingBridge.door(world, s.main).setPlatformOpen(true);
                BoardingBridge.door(world, s.guest).setPlatformOpen(true);
            } catch (IllegalStateException unsafe) {
                evacuate(world, run, s);
                warn(world, run, s, unsafe.getMessage());
            }
        } else if (s.phase == Phase.WAITING) {
            BoardingBridge.close(world, s);
            s.state(Phase.WAITING);
        }
    }

    boolean cleanup(ServerLevel world, TrainRun run) {
        finishPreparation();
        SideRun s = run.side;
        if (s != null) {
            Entity actor = world.getEntity(s.crew);
            if (ours(actor, s)) actor.discard();
            if (s.physical()) {
                BoardingBridge.requireClear(world, run, s);
                s.deck.verify(world, true);
                s.body.verify(world, true);
                BoardingBridge.close(world, s);
                if (!s.deck.remove(world, Placement.BUDGET) || !s.body.remove(world, Placement.BUDGET)) return false;
            }
        }
        close();
        problem = "";
        packets.clear();
        lastTransition = -1;
        missingCrew = 0;
        return true;
    }

    private void close() {
        if (lease != null) lease.close();
        lease = null;
        builder = null;
        survey = null;
    }
}
