package com.mike5321.appletrain.train;

import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.registry.ModProperties;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import static com.mike5321.appletrain.train.PowerDispatch.Type;

final class PowerEffects {
    private PowerEffects() {}

    static void sense(ServerLevel level, PowerGrid grid, BlockJournal owned, boolean blackout) {
        grid.refresh(blackout, i -> {
            BlockPos pos = grid.nodes.get(i).pos();
            return !owned.owns(pos) || (level.hasChunkAt(pos) ? !owned.matches(level, pos) : grid.missing.contains(i));
        });
    }

    static void tick(ServerLevel level, TrainRun run) {
        var grid = run.grid;
        if (grid == null) return;
        boolean blackout = level.getData(ModAttachments.BLACKOUT_STATE).isBlackoutActive();
        sense(level, grid, run.body, blackout);
        apply(level, grid, run.body, run.drive);
        grid.tickBattery();
        if (run.side != null && run.side.grid != null && run.side.phase != SideRun.Phase.AWAY) {
            var s = run.side;
            if (s.open()) {
                sense(level, s.grid, s.body, false);
                apply(level, s.grid, s.body, null);
            } else {
                s.grid.refresh(false, i -> {
                    var n = s.grid.nodes.get(i);
                    return s.copies.get(n.car().number() - 1).getBlockState(n.marker().pos()).isAir();
                });
            }
            s.grid.tickBattery();
        }
    }

    private static void apply(ServerLevel level, PowerGrid grid, BlockJournal owned, CreateDrive drive) {
        for (int i = 0; i < grid.nodes.size(); i++) {
            var n = grid.nodes.get(i);
            BlockPos p = n.pos();
            if (!level.hasChunkAt(p)) continue;
            boolean on = grid.result.output()[i] > 0;
            switch (n.type()) {
                case LAMP -> {
                    if (level.getGameTime() % 4 != 0) continue;
                    if (n.marker().name().equals("lamp")) {
                        // With a single lamp marker, the neon pillars along that ceiling rail are one circuit.
                        for (int x = n.car().box().min().getX(); x <= n.car().box().max().getX(); x++) {
                            BlockPos lamp = new BlockPos(x, p.getY(), p.getZ());
                            if (owned.owns(lamp) && level.hasChunkAt(lamp) && level.getBlockState(lamp).is(ModBlocks.NEON_PILLAR.get())) {
                                lit(level, lamp, on);
                            }
                        }
                    }
                    if (owned.owns(p)) lit(level, p, on);
                }
                case CRANE -> {
                    if (drive != null && drive.start.equals(p.offset(-2, 0, 4))) {
                        on = drive.rotate(level, on);
                        if (!on) grid.hoist = "";
                    }
                    if (owned.owns(p.above()) && level.getBlockState(p.above()).getBlock() instanceof CopperBulbBlock) lit(level, p.above(), on);
                    if (on && level.getGameTime() % 40 == 0) transfer(level, grid, owned, n);
                }
                case MEDICAL, CAMERA, HEAT -> {
                    if (owned.owns(p)) lit(level, p, on);
                }
                default -> {}
            }
        }
    }

    static boolean allowLight(PowerGrid grid, BlockPos pos) {
        if (grid == null) return true;
        for (int i = 0; i < grid.nodes.size(); i++) {
            PowerGrid.Node n = grid.nodes.get(i);
            if (n.type() != Type.LAMP || !n.car().box().contains(pos)) continue;
            BlockPos origin = n.pos();
            if (origin.equals(pos) || n.marker().name().equals("lamp") && pos.getY() == origin.getY() && pos.getZ() == origin.getZ()) {
                return grid.allocation[i] > 0 && !grid.faults.contains(i) && !grid.missing.contains(i) && !grid.outage
                        && !grid.vehicle.has(n.address(grid.vehicle), n.marker().name(), VehicleState.Change.DISCONNECT);
            }
        }
        return true;
    }

    private static void lit(ServerLevel level, BlockPos pos, boolean on) {
        var state = level.getBlockState(pos);
        if (!state.hasProperty(BlockStateProperties.LIT) || state.getValue(BlockStateProperties.LIT) == on
                || state.hasProperty(ModProperties.ACTIVE) && !state.getValue(ModProperties.ACTIVE)) return;
        if (!(state.getBlock() instanceof CopperBulbBlock) && !state.hasProperty(ModProperties.ACTIVE)) return;
        level.setBlock(pos, state.setValue(BlockStateProperties.LIT, on), Block.UPDATE_CLIENTS);
    }

    /** Move one actual item only after finding a compatible destination. No virtual cargo counter is spendable. */
    private static void transfer(ServerLevel level, PowerGrid grid, BlockJournal owned, PowerGrid.Node n) {
        BlockPos input = n.pos(), output = input.east();
        if (!n.car().box().contains(output) || !level.hasChunkAt(output) || !owned.matches(level, input) || !owned.matches(level, output)
                || !(level.getBlockEntity(input) instanceof BarrelBlockEntity from)
                || !(level.getBlockEntity(output) instanceof BarrelBlockEntity to)) {
            grid.hoist = "缺少同厢相邻货桶";
            return;
        }
        for (int i = 0; i < from.getContainerSize(); i++) {
            ItemStack item = from.getItem(i);
            if (item.isEmpty()) continue;
            for (int j = 0; j < to.getContainerSize(); j++) {
                ItemStack slot = to.getItem(j);
                if (!slot.isEmpty() && (!ItemStack.isSameItemSameComponents(slot, item)
                        || slot.getCount() >= Math.min(slot.getMaxStackSize(), to.getMaxStackSize()))) continue;
                ItemStack moved = from.removeItem(i, 1);
                if (moved.isEmpty()) return;
                if (slot.isEmpty()) to.setItem(j, moved);
                else slot.grow(1);
                from.setChanged();
                to.setChanged();
                grid.moved++;
                grid.hoist = "转运中";
                return;
            }
            grid.hoist = "卸货桶已满";
            return;
        }
        grid.hoist = "等待来货";
    }
}
