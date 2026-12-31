package com.mike5321.appletrain.game;

import com.mike5321.appletrain.block.DoorPartBlock;
import com.mike5321.appletrain.block.PanelStripesBlock;
import com.mike5321.appletrain.state.ModAttachments;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayDeque;

/**
 * Bounded approximation of heat carried by connected air. Each face crossed loses one unit.
 * An open doorway mixes in cold air, so only residual warmth reaches the corridor.
 * All passengers share one field, rebuilt at each sample to follow moving doors.
 */
public final class HeatField {
    public static final int SOURCE_HEAT = 12;
    public static final int RESIDUAL_HEAT = 4;
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final int SEALED = (1 << DIRECTIONS.length) - 1;
    private static final int DOORWAY = 1 << DIRECTIONS.length;

    private final ServerLevel level;
    private final Long2IntOpenHashMap barriers = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap heat = new Long2IntOpenHashMap();
    private final ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
    private boolean enabled;

    private HeatField(ServerLevel level) {
        this.level = level;
        barriers.defaultReturnValue(-1);
    }

    public static HeatField sample(ServerLevel level, AABB area) {
        HeatField field = new HeatField(level);
        level.getData(ModAttachments.HEAT_SOURCES).forEach((pos, source) -> {
            if (!area.contains(pos.getCenter())) {
                return;
            }
            // An unloaded carriage must not switch off the cold system for other carriages.
            field.enabled = true;
            if (source.matches(level, pos)) {
                BlockPos outlet = source.outlet(pos);
                int mask = field.barriersAt(outlet);
                if (source.face() == null || (mask & bit(source.face().getOpposite())) == 0) {
                    field.offer(outlet, mask, SOURCE_HEAT);
                }
            }
        });
        field.spread();
        return field;
    }

    public boolean enabled() {
        return enabled;
    }

    public int at(BlockPos pos) {
        return heat.get(pos.asLong());
    }

    public int at(Player player) {
        return Math.max(at(BlockPos.containing(player.getEyePosition())),
                at(BlockPos.containing(player.getBoundingBox().getCenter())));
    }

    private void offer(BlockPos pos, int mask, int strength) {
        if (mask == SEALED) {
            return;
        }
        int value = mask == DOORWAY ? Math.min(strength, RESIDUAL_HEAT) : strength;
        if (value > at(pos)) {
            heat.put(pos.asLong(), value);
            if (value > 1) {
                frontier.addLast(pos);
            }
        }
    }

    private void spread() {
        while (!frontier.isEmpty()) {
            BlockPos pos = frontier.removeFirst();
            int remaining = at(pos) - 1;
            int mask = barriersAt(pos);
            for (Direction dir : DIRECTIONS) {
                if ((mask & bit(dir)) != 0) {
                    continue;
                }
                BlockPos next = pos.relative(dir);
                if (at(next) >= remaining) {
                    continue;
                }
                int neighbor = barriersAt(next);
                if ((neighbor & bit(dir.getOpposite())) == 0) {
                    offer(next, neighbor, remaining);
                }
            }
        }
    }

    private static int bit(Direction dir) {
        return 1 << dir.ordinal();
    }

    private int barriersAt(BlockPos pos) {
        int cached = barriers.get(pos.asLong());
        if (cached == -1) {
            cached = readBarriers(pos);
            barriers.put(pos.asLong(), cached);
        }
        return cached;
    }

    private int readBarriers(BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) {
            return SEALED;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return 0;
        }
        Block block = state.getBlock();
        if (block instanceof DoorPartBlock || block instanceof DoorBlock || block instanceof TrapDoorBlock) {
            return state.getValue(BlockStateProperties.OPEN) ? DOORWAY : SEALED;
        }
        // Thin vanilla panes run through the middle of a cell, not along its boundary.
        if (block instanceof PanelStripesBlock || (block instanceof IronBarsBlock && !state.is(Blocks.IRON_BARS))) {
            return SEALED;
        }
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return 0;
        }
        if (Block.isShapeFullBlock(shape)) {
            return SEALED;
        }
        // A panel can seal a single side without blocking air along the wall.
        int mask = 0;
        for (Direction direction : DIRECTIONS) {
            if (Block.isFaceFull(shape, direction)) {
                mask |= bit(direction);
            }
        }
        return mask;
    }
}
