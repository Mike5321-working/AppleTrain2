package com.mike5321.appletrain.block;

import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.registry.ModProperties;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;

public abstract class TrainButtonBlock extends ButtonBlock {
    public static final BooleanProperty ACTIVE = ModProperties.ACTIVE;

    public TrainButtonBlock(Properties properties) {
        super(BlockSetType.IRON, 20, properties);
        this.registerDefaultState(super.defaultBlockState().setValue(ACTIVE, true));
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState placementState = super.getStateForPlacement(context);
        if (placementState != null) {
            return placementState.setValue(ACTIVE, true);
        }
        return null;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(ACTIVE);
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return state.getValue(POWERED) && state.getValue(ACTIVE) ? 15 : 0;
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return state.getValue(POWERED) && state.getValue(ACTIVE) && getConnectedDirection(state) == side ? 15 : 0;
    }

    @Override
    public void press(BlockState state, Level level, BlockPos pos, @Nullable Player player) {
        if (state.getValue(ACTIVE)) {
            if (!level.isClientSide) {
                for (BlockPos blockPos : BlockPos.withinManhattan(pos, 1, 1, 1)) {
                    if (blockPos.equals(pos)) {
                        continue;
                    }
                    if (this.tryOpenDoors(level, blockPos)) {
                        break;
                    }
                }
            }
        } else {
            level.playSound(player, pos, ModSounds.BLOCK_BUTTON_TOGGLE_NO_POWER.get(), SoundSource.BLOCKS, 0.1f, 1f);
        }
        super.press(state, level, pos, player);
    }

    private boolean tryOpenDoors(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof SmallDoorBlockEntity entity) {
            if (entity.isJammed()) {
                if (!level.isClientSide) {
                    level.playSound(null, entity.getBlockPos().getX() + 0.5f, entity.getBlockPos().getY() + 1, entity.getBlockPos().getZ() + 0.5f,
                            ModSounds.BLOCK_DOOR_LOCKED.get(), SoundSource.BLOCKS, 1f, 1f);
                }
                return false;
            }
            entity.toggle(false);
            return true;
        }
        return false;
    }

    @Override
    protected void playSound(@Nullable Player player, LevelAccessor level, BlockPos pos, boolean hitByArrow) {
        level.playSound(player, pos, this.getSound(hitByArrow), SoundSource.BLOCKS, 0.5f, hitByArrow ? 1.0f : 1.5f);
    }

    @Override
    protected SoundEvent getSound(boolean isOn) {
        return ModSounds.BLOCK_SPACE_BUTTON_TOGGLE.get();
    }
}
