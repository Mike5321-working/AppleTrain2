package com.mike5321.appletrain.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

public class RailingBlock extends AbstractRailingBlock {
    protected static final VoxelShape NORTH_SHAPE = Block.box(0, 0, 0, 16, 16, 2);
    protected static final VoxelShape EAST_SHAPE = Block.box(14, 0, 0, 16, 16, 16);
    protected static final VoxelShape SOUTH_SHAPE = Block.box(0, 0, 14, 16, 16, 16);
    protected static final VoxelShape WEST_SHAPE = Block.box(0, 0, 0, 2, 16, 16);

    private final Supplier<? extends Block> diagonalRailingBlock;
    private final Supplier<? extends Block> postBlock;

    public RailingBlock(Supplier<? extends Block> diagonalRailingBlock, Supplier<? extends Block> postBlock, Properties properties) {
        super(properties);
        this.diagonalRailingBlock = diagonalRailingBlock;
        this.postBlock = postBlock;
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
        return this.getShape(state, level, pos, context);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) {
            return null;
        }
        if (context.isSecondaryUseActive()) {
            return this.postBlock.get().getStateForPlacement(context);
        }
        BlockState diagonalState = this.diagonalRailingBlock.get().getStateForPlacement(context);
        return diagonalState == null ? state : diagonalState;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return null;
    }
}
