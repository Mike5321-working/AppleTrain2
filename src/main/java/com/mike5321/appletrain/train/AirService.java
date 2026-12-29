package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Locale;

import static com.mike5321.appletrain.train.AirRun.Phase;
import static com.mike5321.appletrain.train.AirRun.Target;

/** A single assisted courier per trip. Sable owns the moving body, its collisions and the inventory. */
final class AirService {
    private ChunkLease lease;

    private static void announce(ServerLevel level, TrainRun run, String message) {
        AppleTrainMod.LOGGER.info("[{}] {}", run.id, message);
        for (var p : level.players()) {
            if (run.intersects(p.getBoundingBox()) || p.hasPermissions(2)) {
                p.sendSystemMessage(Component.literal("§b空邮 §f" + message));
            }
        }
    }

    static AirRun plan(TrainRun run) {
        if (run.mode != Journey.Mode.STANDALONE || run.station != TrainRun.Station.NONE
                || run.ended || !run.route.loops() || run.route.segments().isEmpty()) {
            throw new IllegalStateException("空邮需要独立运行的无站循环线");
        }
        for (var car : run.cars) for (var marker : car.markers()) {
            if (marker.purpose() != TrainTemplate.Purpose.ROOF || marker.clearance() < 3) continue;
            BlockPos p = car.position(marker);
            if (p.getY() != car.box().max().getY() || p.getZ() != car.box().max().getZ()) continue;
            var a = new AirRun(run, p);
            if (run.side != null && run.side.envelope.bounds().intersects(a.lane.bounds())) {
                throw new IllegalArgumentException("空域与副车重叠");
            }
            for (var segment : run.route.segments()) {
                if (segment.stop() >= 0) throw new IllegalStateException("空域与站区重叠");
                for (String id : segment.layers()) {
                    TemplateSnapshot scene = run.scenes.get(id);
                    int cy = run.plan.origin().getY() - scene.template.scenery().baseY();
                    int cz = run.plan.origin().getZ() - scene.template.scenery().centerZ();
                    for (int i = 0; i < scene.states.length; i++) {
                        if (scene.states[i].isAir()) continue;
                        BlockPos spot = scene.local(i);
                        int y = cy + spot.getY(), z = cz + spot.getZ();
                        if (a.lane.contains(new BlockPos(p.getX(), y, z)) || a.bridge.contains(new BlockPos(p.getX(), y, z))) {
                            throw scene.error("南侧空域景物净空不足", spot);
                        }
                    }
                }
            }
            return a;
        }
        throw new IllegalArgumentException("缺少南缘车顶接点（ROOF、净空 3），请使用新版餐车");
    }

    void command(ServerLevel level, TrainRun run, String op) {
        var api = SableBridge.FEATURE.require();
        AirRun a = run.air;
        if (op.equals("launch")) {
            if (a != null) throw new IllegalStateException("每趟限一架空邮，请先查 compat air status");
            run.air = plan(run);
            return;
        }
        if (a == null || a.phase == Phase.AWAY) throw new IllegalStateException("没有航行中的空邮");
        switch (op) {
            case "dock" -> {
                if (a.phase != Phase.HOLD || a.target != Target.MATCH || a.stable < 10 || !api.locked(a.lock)) {
                    throw new IllegalStateException("尚未稳定对齐，先 match 再检查 status");
                }
                AirBoarding.open(level, run, a, api);
                announce(level, run, "车顶已接通 · 沿跳板进舱，右键货桶领取唯一邮包");
            }
            case "leave", "cancel", "disable" -> {
                a.departing = !op.equals("cancel");
                if (a.open()) {
                    if (a.phase == Phase.OPEN) {
                        AirBoarding.observe(level, run, a);
                        a.state(Phase.EVACUATING);
                        announce(level, run, "准备撤桥，停止登船，乘客请返回车顶");
                    }
                } else if (a.phase == Phase.PREPARING && a.ship == null) {
                    close();
                    run.air = null;
                } else if (a.departing) move(level, run, a, Target.EXIT, api);
                else throw new IllegalStateException("当前没有接通的跳板");
            }
            case "match", "pass", "trail", "climb" -> move(level, run, a, Target.valueOf(op.toUpperCase(Locale.ROOT)), api);
            default -> throw new IllegalArgumentException("未知机动指令");
        }
    }

    private static void move(ServerLevel level, TrainRun run, AirRun a, Target target, SableBridge api) {
        if (a.open() || a.deck.size() > 0 || a.body == null) throw new IllegalStateException("请先完成撤离并收回跳板");
        requireClear(level, run, a);
        api.unlock(a.lock);
        a.lock = null;
        a.stable = 0;
        a.target = target;
        a.state(Phase.FLYING);
    }

    private void assemble(ServerLevel level, TrainRun run, AirRun a, SableBridge api) {
        SiteCheck site = new SiteCheck();
        site.add(a.lane, "南侧空域", lease);
        site.add(a.bridge, "顶接跳板", lease);
        if (!site.tick(level)) throw new IllegalStateException("空域过大");
        if (!run.body.matches(level, a.roof)) throw new IllegalStateException("车顶接点损坏");
        var start = BlockPos.containing(a.point(Target.EXIT));
        var parts = AirHull.build();
        var initial = new BlockJournal();
        var blocks = new ArrayList<BlockPos>();
        try {
            for (var entry : parts.entrySet()) {
                var p = start.offset(entry.getKey());
                initial.write(level, p, entry.getValue(), null, 0);
                blocks.add(p);
            }
            a.body = api.launch(level, start, blocks, AirHull.bounds(start));
            a.ship = api.id(a.body);
            a.plot = api.plot(a.body, Vec3.atCenterOf(start));
            if (!(level.getBlockEntity(a.plot.offset(AirHull.CARGO)) instanceof BarrelBlockEntity barrel)) {
                throw new IllegalStateException("找不到吊舱货桶 · 龙骨 " + a.plot.toShortString());
            }
            barrel.setItem(0, new ItemStack(Items.AMETHYST_SHARD));
            barrel.setChanged();
            a.indexWindows(level);
            a.state(Phase.FLYING);
            AppleTrainMod.LOGGER.info("[{}] Courier {} at {}", run.id, a.ship, a.plot);
            announce(level, run, "飞行器从后上方接近，锁定前请留在车顶");
        } catch (RuntimeException failure) {
            if (a.body != null) api.remove(level, a.body);
            initial.remove(level, Integer.MAX_VALUE);
            throw failure;
        }
    }

    static void rejoin(ServerPlayer p, TrainRun run) {
        var a = run.air;
        if (a == null || !a.present() || !a.overlaps(p.getBoundingBox())) return;
        if (a.open() && a.body != null && a.lock != null && a.frame.aligned(a.destination())) {
            a.aboard.add(p.getUUID());
            return;
        }
        // Even a recorded UUID cannot keep a missing mod or an unloaded physics plot under a player.
        // Move the player to the same car before the first unsupported fall, retaining their inventory.
        var level = p.serverLevel();
        var car = run.carAt(a.roof);
        var landing = a.roof.above();
        if (!run.body.matches(level, a.roof) || !TemplateSnapshot.safe(level, landing)) {
            landing = car.spawns().stream().map(s -> car.box().world(s.feet()))
                    .filter(pos -> TemplateSnapshot.safe(level, pos)).findFirst().orElse(null);
        }
        if (landing != null) {
            Workshop.teleport(p, level, Vec3.atBottomCenterOf(landing), p.getYRot(), 0);
            p.sendSystemMessage(Component.literal("空邮尚未恢复锁定，已返回主车"));
        }
    }

    private void close() {
        if (lease != null) lease.close();
        lease = null;
    }

    static void loaded(ChunkLease chunks, AirRun a) {
        if (a == null || a.phase == Phase.AWAY) return;
        chunks.include(a.lane, "飞行区");
        chunks.include(a.bridge, "车顶跳板");
        chunks.include(new TrainBox(a.roof, a.roof), "屋顶接点");
    }

    static void requireClear(ServerLevel level, TrainRun run, AirRun a) {
        if (!a.present()) return;
        BoardingBridge.requireClear(level, run, a.bounds().minmax(a.bridge.bounds()), e -> a.overlaps(e.getBoundingBox()));
    }

    private void depart(ServerLevel level, TrainRun run, AirRun a, SableBridge api) {
        requireClear(level, run, a);
        api.unlock(a.lock);
        api.remove(level, a.body);
        a.lock = a.body = null;
        a.stable = 0;
        a.state(Phase.AWAY);
        close();
        announce(level, run, "空邮已离场");
    }

    private void progress(ServerLevel level, TrainRun run, AirRun a, SableBridge api) {
        a.elapsed++;
        if (lease == null) {
            lease = new ChunkLease(level);
            loaded(lease, a);
        }
        if (!lease.entitiesReady()) return;
        if (a.phase == Phase.PREPARING) {
            assemble(level, run, a, api);
            return;
        }
        if (a.body == null) {
            a.body = api.lookup(level, a.ship);
            if (a.body == null) throw new IllegalStateException("等候原飞行器区块加载，不生成副本");
            a.indexWindows(level);
            if (a.open()) {
                for (var p : level.players()) if (a.overlaps(p.getBoundingBox())) a.aboard.add(p.getUUID());
            }
        }
        a.frame = api.sample(a.body, a.plot);
        if (a.phase == Phase.FLYING) {
            Vec3 delta = a.destination().subtract(a.frame.keel());
            if (delta.length() < .26) {
                if (a.target == Target.EXIT) {
                    depart(level, run, a, api);
                    return;
                }
                a.lock = api.lock(level, a.body, a.plot, a.destination());
                a.state(Phase.HOLD);
            } else {
                // Vertical trim opposes gravity over the next physics step. No simulated train speed here.
                api.guide(a.body, delta.scale(Math.min(5, 6.0 / delta.length())).add(0, .35, 0));
                if (a.elapsed > 500) throw new IllegalStateException("飞行器未能到达目标，请检查实物空域");
            }
            return;
        }
        if (!api.locked(a.lock)) {
            a.stable = 0;
            a.lock = api.lock(level, a.body, a.plot, a.destination());
            return;
        }
        boolean safe = a.frame.aligned(a.destination());
        a.stable = safe ? Math.min(20, a.stable + 1) : 0;
        if (a.stable == 10 && a.phase == Phase.HOLD) {
            announce(level, run, switch (a.target) {
                case MATCH -> "已和车顶同速锁定，可以申请接通";
                case PASS -> "已超前 16 米";
                case TRAIL -> "跟随中 · 后方 18 米";
                case CLIMB -> "悬停中 · 高出接点 10 米";
                case EXIT -> "正在离场";
            });
        }
        if (!safe && a.elapsed > 20) throw new IllegalStateException("约束偏移，停止接应");
        if (!a.open()) return;
        AirBoarding.observe(level, run, a);
        if (a.phase == Phase.OPEN) {
            if (a.elapsed % 10 == 0) AirBoarding.verify(level, run, a);
        } else if (a.elapsed >= 20 && a.elapsed % 5 == 0) {
            requireClear(level, run, a);
            AirBoarding.close(level, run, a);
            announce(level, run, "顶接跳板已收回");
            if (a.departing) move(level, run, a, Target.EXIT, api);
        }
    }

    /** Keep the external UUID for a later restore, but never leave an open gangway to an absent plot. */
    private void suspend(ServerLevel level, TrainRun run, AirRun a) {
        a.warning = SableBridge.FEATURE.status();
        if (a.deck.size() == 0 || level.getGameTime() % 10 != 0) return;
        if (lease == null) {
            lease = new ChunkLease(level);
            loaded(lease, a);
        }
        if (!lease.entitiesReady()) return;
        for (var player : level.players()) rejoin(player, run);
        requireClear(level, run, a);
        a.deck.verify(level, true);
        a.deck.remove(level, 10);
        a.state(Phase.EVACUATING);
        a.departing = true;
        close();
        announce(level, run, "外部载具不可用，已回收空置跳板");
    }

    void tick(ServerLevel level, TrainRun run, TrainData data) {
        AirRun a = run.air;
        if (a == null || a.phase == Phase.AWAY) return;
        var api = SableBridge.FEATURE.api();
        data.setDirty();
        try {
            if (api == null) suspend(level, run, a);
            else progress(level, run, a, api);
        } catch (RuntimeException | LinkageError problem) {
            String warning = problem instanceof IllegalStateException || problem instanceof IllegalArgumentException
                    ? String.valueOf(problem.getMessage()) : ExternalMods.reason(problem);
            if (a.phase == Phase.PREPARING) {
                close();
                run.air = null;
            }
            if (a.phase == Phase.OPEN) {
                a.departing = false;
                a.state(Phase.EVACUATING);
            }
            if (api != null && !warning.equals(a.warning) && (a.lastWarning == 0 || level.getGameTime() - a.lastWarning >= 40)) {
                a.lastWarning = level.getGameTime();
                announce(level, run, warning);
            }
            a.warning = api == null ? SableBridge.FEATURE.status() + " · " + warning : warning;
        }
    }

    void cleanup(ServerLevel level, TrainRun run) {
        AirRun a = run.air;
        if (a == null || !a.present()) { close(); return; }
        requireClear(level, run, a);
        var api = SableBridge.FEATURE.api();
        if (api != null && a.body == null) {
            a.body = api.lookup(level, a.ship);
            if (a.body == null) throw new IllegalStateException("请等待原飞行器区块加载再回收");
        }
        if (a.deck.size() > 0) {
            if (api != null) AirBoarding.close(level, run, a);
            else a.deck.remove(level, 10);
        }
        if (api != null) depart(level, run, a, api);
        else close();
    }
}
