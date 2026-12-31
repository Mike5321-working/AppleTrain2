package com.mike5321.appletrain.compat.voice;

import com.mike5321.appletrain.block.DoorPartBlock;
import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.compat.voice.VoiceFilter.Path;
import com.mike5321.appletrain.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Main-thread geometry snapshot shared by all speakers for one listener update. */
public final class VoiceOcclusion {
    private static final double REACH = 3.0;
    private static final Path WALL = new Path(.26, 550, 0);
    private static final Path THICK_WALL = new Path(.095, 350, 0);
    private static final Path STEEL = new Path(.36, 780, .025);
    private static final Path WOOD = new Path(.49, 1250, .055);
    private static final Path GLASS = new Path(.60, 1950, .085);
    private static final Path OPEN_CORNER = new Path(.84, 4500, .32);

    private record Door(BlockPos lower, Vec3 center, Vec3 normal, Path panel) {}

    private final BlockGetter level;
    private final Vec3 ear;
    private final List<Door> doors = new ArrayList<>();

    public VoiceOcclusion(BlockGetter level, Vec3 ear) {
        this.level = level;
        this.ear = ear;
        BlockPos head = BlockPos.containing(ear);
        // One horizontal slice is enough for either half of a two-block doorway.
        for (BlockPos pos : BlockPos.betweenClosed(head.offset(-3, 0, -3), head.offset(3, 0, 3))) {
            BlockState state = level.getBlockState(pos);
            if (!isDoor(state)) {
                continue;
            }
            Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            Vec3 normal = Vec3.atLowerCornerOf(facing.getNormal());
            Vec3 center = new Vec3(pos.getX() + .5, ear.y, pos.getZ() + .5);
            // Vanilla doors sit at one edge of the cell. Sliding train doors sit in its middle.
            if (state.getBlock() instanceof DoorBlock) {
                center = center.subtract(normal.scale(6.5 / 16));
            }
            if (ear.distanceToSqr(center) <= REACH * REACH) {
                BlockPos lower = lowerHalf(state, pos);
                if (trace(ear, center, lower) == Path.CLEAR) {
                    doors.add(new Door(lower, center, normal, material(state)));
                }
            }
        }
    }

    public Path to(Vec3 mouth) {
        Path best = trace(ear, mouth, null);
        if (best == Path.CLEAR) {
            return best;
        }
        // A direct ray can hit the cabin wall even when standing at the door.
        // Only allow a detour if the speaker also has a clear path to this opening.
        for (Door door : doors) {
            Vec3 center = door.center();
            if (ear.subtract(center).dot(door.normal()) * mouth.subtract(center).dot(door.normal()) >= 0
                    || trace(mouth, center, door.lower()) != Path.CLEAR) {
                continue;
            }
            double distance = ear.distanceTo(center);
            double extra = Math.max(0, distance + mouth.distanceTo(center) - ear.distanceTo(mouth));
            double proximity = Math.max(0, 1 - distance / REACH);
            Path panel = door.panel();
            Path via = panel == Path.CLEAR ? OPEN_CORNER : nearDoor(panel, proximity);
            // SVC already attenuates by straight-line distance. Charge only the extra path length.
            double gain = via.gain() / (1 + .14 * extra);
            if (gain > best.gain()) {
                best = new Path(gain, via.cutoffHz(), via.leak());
            }
        }
        return best;
    }

    private static Path nearDoor(Path panel, double proximity) {
        return new Path(panel.gain() * (1 + .32 * proximity),
                panel.cutoffHz() * (1 + .48 * proximity), panel.leak() * (1 + 3 * proximity));
    }

    private static boolean isDoor(BlockState state) {
        return state.getBlock() instanceof DoorPartBlock || state.getBlock() instanceof DoorBlock;
    }

    private static BlockPos lowerHalf(BlockState state, BlockPos pos) {
        return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
                ? pos.below() : pos.immutable();
    }

    private static Path material(BlockState state) {
        if (state.getValue(BlockStateProperties.OPEN)) {
            return Path.CLEAR;
        }
        if (state.is(ModBlocks.SMALL_GLASS_DOOR.get())) {
            return GLASS;
        }
        if (state.is(ModBlocks.SMALL_WOOD_DOOR.get()) || state.is(BlockTags.WOODEN_DOORS)) {
            return WOOD;
        }
        if (state.getBlock() instanceof TrainDoorBlock || state.is(Blocks.IRON_DOOR)
                || state.is(ModBlocks.METAL_SHEET_DOOR.get()) || state.is(ModBlocks.COCKPIT_DOOR.get())
                || state.is(BlockTags.DOORS)) {
            return STEEL;
        }
        return WOOD;
    }

    private Path trace(Vec3 from, Vec3 to, BlockPos ignoredDoor) {
        // Test collision shapes so a thin carriage panel only blocks rays crossing its face.
        // The two halves of a door must never count as two walls.
        class Ray {
            Path result = Path.CLEAR;
            BlockPos lastDoor;

            Path visit(BlockPos pos) {
                BlockState state = level.getBlockState(pos);
                if (state.isAir()) {
                    return null;
                }
                boolean door = isDoor(state);
                if (door && state.getValue(BlockStateProperties.OPEN)) {
                    return null;
                }
                if (state.getCollisionShape(level, pos).clip(from, to, pos) == null) {
                    return null;
                }
                if (door) {
                    BlockPos lower = lowerHalf(state, pos);
                    if (lower.equals(ignoredDoor) || lower.equals(lastDoor)) {
                        return null;
                    }
                    lastDoor = lower;
                }
                if (result != Path.CLEAR) {
                    return THICK_WALL;
                }
                result = door ? material(state) : WALL;
                return null;
            }
        }
        return BlockGetter.traverseBlocks(from, to, new Ray(), Ray::visit, ray -> ray.result);
    }
}
