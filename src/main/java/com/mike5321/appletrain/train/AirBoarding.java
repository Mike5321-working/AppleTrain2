package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Fixed world gangway to a constrained sub-level. Open the gate last, close it first. */
final class AirBoarding {
    private AirBoarding() {}

    private static void gate(ServerLevel level, AirRun a, boolean open) {
        BlockPos port = a.plot.offset(AirHull.HATCH);
        for (BlockPos pos : List.of(port, port.above())) {
            var state = level.getBlockState(pos);
            if (open && !state.is(AirHull.GATE) || !open && !state.isAir() && !state.is(AirHull.GATE)) {
                throw new IllegalStateException("吊舱门被替换 @" + pos.toShortString());
            }
        }
        for (BlockPos pos : List.of(port, port.above())) {
            var next = open ? Blocks.AIR : AirHull.GATE;
            if (!level.getBlockState(pos).is(next) && !level.setBlock(pos, next.defaultBlockState(), BlockJournal.FLAGS)) {
                throw new IllegalStateException("舱门切换失败");
            }
        }
    }

    static void verify(ServerLevel level, TrainRun run, AirRun a) {
        if (a.deck.size() != 10 || !run.body.matches(level, a.roof) || !TemplateSnapshot.safe(level, a.roof.above())
                || !TemplateSnapshot.safe(level, a.roof.above().south()) || !TemplateSnapshot.safe(level, a.roof.above().south(2))
                || !TemplateSnapshot.safe(level, a.plot.offset(AirHull.HATCH))
                || !TemplateSnapshot.safe(level, a.plot.offset(AirHull.HATCH).south())) {
            throw new IllegalStateException("车顶、跳板或吊舱落脚点异常");
        }
        a.deck.verify(level, false);
    }

    private static VehicleState.Address port(TrainRun run, AirRun a) {
        var car = run.carAt(a.roof);
        return run.vehicle.address(car.id(), car.box().local(a.roof));
    }

    private static String name(TrainRun run, AirRun a) {
        var car = run.carAt(a.roof);
        return car.markers().stream().filter(m -> m.purpose() == TrainTemplate.Purpose.ROOF && car.position(m).equals(a.roof))
                .findFirst().orElseThrow(() -> new IllegalStateException("车顶接点已失效")).name();
    }

    private static VehicleState.Address gate(AirRun a) {
        return a.vehicle.address(a.gondola.id(), a.gondola.box().local(AirHull.HATCH));
    }

    static void open(ServerLevel level, TrainRun run, AirRun a, SableBridge api) {
        a.frame = api.sample(a.body, a.plot);
        Vec3 offset = a.frame.world(new Vec3(0, 1, -3)).subtract(Vec3.atCenterOf(a.roof.south(3).above()));
        var alignment = new VehicleState.Alignment(offset, a.frame.velocity(), a.frame.aligned(a.point(AirRun.Target.MATCH)), true);
        var access = new VehicleState.Access(VehicleState.Representation.WORLD, true, api.locked(a.lock), a.stable >= 10);
        connect(level, run, a, alignment, access);
    }

    static void connect(ServerLevel level, TrainRun run, AirRun a, VehicleState.Alignment alignment, VehicleState.Access access) {
        Vec3 offset = alignment.offset();
        if (!alignment.safe() || !access.mayBoard()) throw new IllegalStateException("舱门尚未锁定 " + offset);
        AirService.requireClear(level, run, a);
        for (BlockPos p : a.bridge.positions()) {
            if (!level.isEmptyBlock(p) || level.getBlockEntity(p) != null) throw new IllegalStateException("顶接跳板受阻 @" + p.toShortString());
        }
        try {
            BoardingBridge.plank(level, a.deck, a.roof.south());
            BoardingBridge.plank(level, a.deck, a.roof.south(2));
            gate(level, a, true);
            verify(level, run, a);
            a.vehicle.dock(gate(a), "hatch", alignment, access);
            run.vehicle.dock(port(run, a), name(run, a), alignment, access);
        } catch (RuntimeException failure) {
            try { gate(level, a, false); }
            finally { a.deck.remove(level, 10); }
            throw failure;
        }
        a.state(AirRun.Phase.OPEN);
    }

    static void close(ServerLevel level, TrainRun run, AirRun a) {
        a.deck.verify(level, true);
        gate(level, a, false);
        a.deck.remove(level, 10);
        run.vehicle.record(port(run, a), name(run, a), VehicleState.Change.DOCK_CLOSED);
        a.vehicle.record(gate(a), "hatch", VehicleState.Change.DOCK_CLOSED);
        a.aboard.clear();
        a.state(AirRun.Phase.HOLD);
    }

    static void observe(ServerLevel level, TrainRun run, AirRun a) {
        for (var p : level.players()) {
            if (!a.overlaps(p.getBoundingBox())) a.aboard.remove(p.getUUID());
            else if (a.phase == AirRun.Phase.OPEN) a.aboard.add(p.getUUID());
            else if (!a.aboard.contains(p.getUUID()) && run.body.matches(level, a.roof)
                    && TemplateSnapshot.safe(level, a.roof.above())) {
                Workshop.teleport(p, level, Vec3.atBottomCenterOf(a.roof.above()), p.getYRot(), p.getXRot());
            }
        }
    }

    static void receive(ServerPlayer p, AirRun a, BlockPos pos) {
        if (a.phase != AirRun.Phase.OPEN || a.stable < 10 || p.isSpectator() || !p.isAlive()
                || !a.plot.offset(AirHull.CARGO).equals(pos) || !a.overlaps(p.getBoundingBox())) return;
        ServerLevel level = p.serverLevel();
        Vec3 barrelAt = a.frame.world(Vec3.atLowerCornerOf(AirHull.CARGO));
        if (Math.min(p.getEyePosition().distanceTo(barrelAt), p.getEyePosition().distanceTo(Vec3.atCenterOf(pos)))
                > p.blockInteractionRange() + 1) return;
        String response = "空邮已取走或货物缺失";
        if (!a.delivered && level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel
                && barrel.getItem(0).is(Items.AMETHYST_SHARD) && barrel.getItem(0).getCount() == 1) {
            if (p.getInventory().getFreeSlot() < 0 && p.getInventory().getSlotWithRemainingSpace(barrel.getItem(0)) < 0) {
                p.displayClientMessage(Component.literal("背包已满，邮包留在货桶中"), true);
                return;
            }
            var parcel = barrel.removeItem(0, 1);
            if (p.getInventory().add(parcel)) {
                a.delivered = true;
                p.containerMenu.broadcastChanges();
                TrainData.get(level).setDirty();
                response = "收到空邮 · 紫水晶碎片 ×1";
            } else {
                barrel.setItem(0, parcel);
                response = "背包已满，邮包已放回";
            }
            barrel.setChanged();
        }
        p.displayClientMessage(Component.literal(response), true);
    }
}
