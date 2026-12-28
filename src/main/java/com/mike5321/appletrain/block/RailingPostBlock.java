package com.mike5321.appletrain.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

public class RailingPostBlock extends AbstractRailingBlock {
    public static final MapCodec<RailingPostBlock> CODEC = simpleCodec(RailingPostBlock::new);

    protected static final VoxelShape NORTH_SHAPE = Block.box(0, 0, 0, 2, 16, 2);
    protected static final VoxelShape EAST_SHAPE = Block.box(14, 0, 0, 16, 16, 2);
    protected static final VoxelShape SOUTH_SHAPE = Block.box(14, 0, 14, 16, 16, 16);
    protected static final VoxelShape WEST_SHAPE = Block.box(0, 0, 14, 2, 16, 16);
    protected static final VoxelShape NORTH_COLLISION_SHAPE = Block.box(0, 0, 0, 2, 24, 2);
    protected static final VoxelShape EAST_COLLISION_SHAPE = Block.box(14, 0, 0, 16, 24, 2);
    protected static final VoxelShape SOUTH_COLLISION_SHAPE = Block.box(14, 0, 14, 16, 24, 16);
    protected static final VoxelShape WEST_COLLISION_SHAPE = Block.box(0, 0, 14, 2, 24, 16);

    public RailingPostBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case NORTH -> NORTH_SHAPE;
            case EAST -> EAST_SHAPE;
            case SOUTH -> SOUTH_SHAPE;
            default -> WEST_SHAPE;
        };
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case NORTH -> NORTH_COLLISION_SHAPE;
            case EAST -> EAST_COLLISION_SHAPE;
            case SOUTH -> SOUTH_COLLISION_SHAPE;
            default -> WEST_COLLISION_SHAPE;
        };
    }

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) {
            return null;
        }
        return state.setValue(FACING, Direction.fromYRot(context.getRotation() + 45d));
    }
}
