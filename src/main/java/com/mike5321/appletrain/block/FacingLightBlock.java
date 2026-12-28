package com.mike5321.appletrain.block;

import com.mike5321.appletrain.registry.ModProperties;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;

public abstract class FacingLightBlock extends DirectionalBlock {
    public static final BooleanProperty ACTIVE = ModProperties.ACTIVE;

    public FacingLightBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(super.defaultBlockState()
                .setValue(FACING, Direction.DOWN)
                .setValue(ACTIVE, true));
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getClickedFace())
                .setValue(ACTIVE, true);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ACTIVE);
    }
}
