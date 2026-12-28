package com.mike5321.appletrain.block;

import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

public abstract class ToggleableFacingLightBlock extends FacingLightBlock {
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    public ToggleableFacingLightBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(super.defaultBlockState().setValue(LIT, false));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.isSecondaryUseActive()) {
            boolean lit = state.getValue(LIT);
            level.setBlock(pos, state.setValue(LIT, !lit), Block.UPDATE_ALL);
            level.playSound(null, pos, ModSounds.BLOCK_LIGHT_TOGGLE.get(), SoundSource.BLOCKS, 0.5f, lit ? 1f : 1.2f);
            if (!state.getValue(ACTIVE)) {
                level.playSound(player, pos, ModSounds.BLOCK_BUTTON_TOGGLE_NO_POWER.get(), SoundSource.BLOCKS, 0.1f, 1f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
        super.createBlockStateDefinition(builder);
    }
}
