package com.mike5321.appletrain.train;

import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/** Both airlocks and the deck must be safe at the same time. Never retract under a passenger. */
final class BoardingBridge {
    private BoardingBridge() {}

    static SmallDoorBlockEntity door(ServerLevel level, SideRun.Port p) {
        BlockPos pos = p.position();
        if (!level.getBlockState(pos.below()).is(ModBlocks.DOCKING_BLOCK.get())) {
            throw new IllegalStateException("请在 #" + p.number() + " 侧门 " + p.name() + " 正下方安装车厢对接方块 @" + pos.below().toShortString());
        }
        var state = level.getBlockState(pos);
        var upper = level.getBlockState(pos.above());
        if (!(state.getBlock() instanceof TrainDoorBlock) || state.getValue(SmallDoorBlock.HALF) != DoubleBlockHalf.LOWER
                || state.getValue(SmallDoorBlock.FACING) != p.facing() || !upper.is(state.getBlock())
                || upper.getValue(SmallDoorBlock.HALF) != DoubleBlockHalf.UPPER || upper.getValue(SmallDoorBlock.FACING) != p.facing()
                || !(level.getBlockEntity(pos) instanceof SmallDoorBlockEntity door)
                || level.isEmptyBlock(pos.above(2)) || door.isBlasted() || door.isJammed() || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                || !TemplateSnapshot.safe(level, pos.relative(p.facing().getOpposite()))) {
            throw new IllegalStateException("侧门、支撑或落脚点不安全 #" + p.number() + " " + p.name() + " @" + pos.toShortString());
        }
        return door;
    }

    static void survey(ServerLevel level, SideRun side) {
        door(level, side.main);
        for (BlockPos p : side.bridge.positions()) {
            if (!level.isEmptyBlock(p) || level.getBlockEntity(p) != null) throw new IllegalStateException("桥位受阻 @" + p.toShortString());
        }
        SiteCheck.checkPlayers(level, side.bridge, "跳板");
    }

    static void build(ServerLevel level, SideRun side) {
        survey(level, side);
        door(level, side.guest);
        for (int n = 1; n <= SideRun.GAP; n++) {
            BlockPos center = side.main.position().relative(side.main.facing(), n).below();
            plank(level, side.deck, center);
        }
        verify(level, side);
    }

    static void plank(ServerLevel level, BlockJournal deck, BlockPos center) {
        for (int dx = -1; dx <= 1; dx++) {
            BlockPos p = center.offset(dx, 0, 0);
            deck.write(level, p, (dx == 0 ? Blocks.STRIPPED_SPRUCE_LOG : Blocks.WAXED_CUT_COPPER).defaultBlockState(), null, 0);
            if (dx != 0) deck.write(level, p.above(), Blocks.DARK_OAK_FENCE.defaultBlockState(), null, 0);
        }
    }

    static void verify(ServerLevel level, SideRun side) {
        if (side.deck.size() != 5 * SideRun.GAP || side.offset != 0) throw new IllegalStateException("桥面或门位已变化");
        side.deck.verify(level, false);
        door(level, side.main);
        door(level, side.guest);
        for (int n = 1; n <= SideRun.GAP; n++) {
            BlockPos p = side.main.position().relative(side.main.facing(), n);
            if (!TemplateSnapshot.safe(level, p)) throw new IllegalStateException("过桥通道受阻 @" + p.toShortString());
        }
    }

    static void open(ServerLevel level, TrainRun run, SideRun side) {
        verify(level, side);
        SmallDoorBlockEntity a = door(level, side.main), b = door(level, side.guest);
        a.setPlatformOpen(true);
        b.setPlatformOpen(true);
        if (!a.isOpen() || !b.isOpen()) {
            close(level, side);
            throw new IllegalStateException("侧门开启失败");
        }
        var aligned = new VehicleState.Alignment(Vec3.ZERO, Vec3.ZERO, true, true);
        var access = new VehicleState.Access(VehicleState.Representation.WORLD, true, true, true);
        run.vehicle.dock(side.main.address(run.vehicle), side.main.name(), aligned, access);
        side.vehicle.dock(side.guest.address(side.vehicle), side.guest.name(), aligned, access);
        side.state(SideRun.Phase.OPEN);
    }

    static void close(ServerLevel level, SideRun side) {
        for (var port : List.of(side.main, side.guest)) {
            if (level.getBlockEntity(port.position()) instanceof SmallDoorBlockEntity door) door.setPlatformOpen(false);
        }
    }

    static boolean atDoor(SideRun side, AABB box) {
        return new AABB(side.main.position()).expandTowards(0, 1, 0).intersects(box)
                || new AABB(side.guest.position()).expandTowards(0, 1, 0).intersects(box);
    }

    static boolean obstructs(SideRun side, Entity entity) {
        return side.overlaps(entity.getBoundingBox()) || atDoor(side, entity.getBoundingBox());
    }

    static void requireClear(ServerLevel level, TrainRun run, SideRun side) {
        if (!side.physical()) return;
        requireClear(level, run, side.envelope.bounds().minmax(side.bridge.bounds()), e -> obstructs(side, e));
    }

    static void requireClear(ServerLevel level, TrainRun run, AABB area, java.util.function.Predicate<Entity> obstructs) {
        if (!run.offline.isEmpty()) throw new IllegalStateException("有离线乘客未返回 " + run.offline);
        for (Entity e : level.getEntities((Entity) null, area.inflate(2, 3, 2),
                entity -> (entity instanceof Player || entity instanceof PlayerBodyEntity || entity instanceof ItemEntity)
                        && entity.isAlive() && obstructs.test(entity))) {
            throw new IllegalStateException("暂缓撤桥 " + e.getName().getString() + " @" + e.blockPosition().toShortString());
        }
    }

    static void observe(ServerLevel level, SideRun side) {
        for (ServerPlayer player : level.players()) {
            UUID id = player.getUUID();
            boolean visiting = obstructs(side, player);
            if (side.phase == SideRun.Phase.OPEN) {
                if (visiting) side.aboard.add(id);
                else side.aboard.remove(id);
            } else if (side.phase == SideRun.Phase.EVACUATING) {
                if (!visiting) side.returning.remove(id);
                else if (!side.returning.contains(id)) {
                    BlockPos safe = side.main.position().relative(side.main.facing().getOpposite());
                    if (TemplateSnapshot.safe(level, safe)) {
                        Workshop.teleport(player, level, Vec3.atBottomCenterOf(safe), player.getYRot(), player.getXRot());
                    }
                }
            }
        }
    }
}
