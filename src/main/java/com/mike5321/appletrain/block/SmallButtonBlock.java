package com.mike5321.appletrain.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public class SmallButtonBlock extends TrainButtonBlock {
    protected static final VoxelShape NORTH_SHAPE = Block.box(6, 6, 14, 10, 10, 16);
    protected static final VoxelShape NORTH_PRESSED_SHAPE = Block.box(6, 6, 15, 10, 10, 16);
    protected static final VoxelShape EAST_SHAPE = Block.box(0, 6, 6, 2, 10, 10);
    protected static final VoxelShape EAST_PRESSED_SHAPE = Block.box(0, 6, 6, 1, 10, 10);
    protected static final VoxelShape SOUTH_SHAPE = Block.box(6, 6, 0, 10, 10, 2);
    protected static final VoxelShape SOUTH_PRESSED_SHAPE = Block.box(6, 6, 0, 10, 10, 1);
    protected static final VoxelShape WEST_SHAPE = Block.box(14, 6, 6, 16, 10, 10);
    protected static final VoxelShape WEST_PRESSED_SHAPE = Block.box(15, 6, 6, 16, 10, 10);
    protected static final VoxelShape FLOOR_X_SHAPE = Block.box(6, 0, 6, 10, 2, 10);
    protected static final VoxelShape FLOOR_X_PRESSED_SHAPE = Block.box(6, 0, 6, 10, 1, 10);
    protected static final VoxelShape FLOOR_Z_SHAPE = Block.box(6, 0, 6, 10, 2, 10);
    protected static final VoxelShape FLOOR_Z_PRESSED_SHAPE = Block.box(6, 0, 6, 10, 1, 10);
    protected static final VoxelShape CEILING_X_SHAPE = Block.box(6, 14, 6, 10, 16, 10);
    protected static final VoxelShape CEILING_X_PRESSED_SHAPE = Block.box(6, 15, 6, 10, 16, 10);
    protected static final VoxelShape CEILING_Z_SHAPE = Block.box(6, 14, 6, 10, 16, 10);
    protected static final VoxelShape CEILING_Z_PRESSED_SHAPE = Block.box(6, 15, 6, 10, 16, 10);

    public SmallButtonBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        boolean pressed = state.getValue(POWERED);
        Direction facing = state.getValue(FACING);
        AttachFace face = state.getValue(FACE);
        boolean xAxis = facing.getAxis() == Direction.Axis.X;
        return switch (face) {
            case CEILING ->
                    xAxis ? (pressed ? CEILING_X_PRESSED_SHAPE : CEILING_X_SHAPE) : (pressed ? CEILING_Z_PRESSED_SHAPE : CEILING_Z_SHAPE);
            case WALL -> switch (facing) {
                case NORTH -> pressed ? NORTH_PRESSED_SHAPE : NORTH_SHAPE;
                case EAST -> pressed ? EAST_PRESSED_SHAPE : EAST_SHAPE;
                case SOUTH -> pressed ? SOUTH_PRESSED_SHAPE : SOUTH_SHAPE;
                default -> pressed ? WEST_PRESSED_SHAPE : WEST_SHAPE;
            };
            case FLOOR ->
                    xAxis ? (pressed ? FLOOR_X_PRESSED_SHAPE : FLOOR_X_SHAPE) : (pressed ? FLOOR_Z_PRESSED_SHAPE : FLOOR_Z_SHAPE);
        };
    }
}
