package com.mike5321.appletrain.block;

import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;

import java.util.function.Supplier;

public class TrainDoorBlock extends SmallDoorBlock {
    public TrainDoorBlock(Supplier<BlockEntityType<SmallDoorBlockEntity>> typeSupplier, Properties properties) {
        super(typeSupplier, properties);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        BlockPos lowerPos = state.getValue(HALF) == DoubleBlockHalf.LOWER ? pos : pos.below();
        if (com.mike5321.appletrain.train.TrainService.controlled(level, lowerPos)) {
            if (!level.isClientSide && !state.getValue(OPEN)) player.displayClientMessage(Component.literal("站台未开放"), true);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.getBlockEntity(lowerPos) instanceof SmallDoorBlockEntity entity) {
            if (entity.isBlasted()) {
                return InteractionResult.PASS;
            }

            if (player.isCreative() || !GameplayHooks.isTrainMoving(level) || GameplayHooks.canOpenLockedDoor(player)) {
                return open(state, level, entity, lowerPos);
            } else {
                boolean hasLockpick = player.getMainHandItem().is(ModItems.LOCKPICK.get());
                if (entity.isOpen()) {
                    return open(state, level, entity, lowerPos);
                } else if (hasLockpick) {
                    level.playSound(null, lowerPos.getX() + 0.5f, lowerPos.getY() + 1, lowerPos.getZ() + 0.5f,
                            ModSounds.ITEM_LOCKPICK_DOOR.get(), SoundSource.BLOCKS, 1f, 1f);
                    return open(state, level, entity, lowerPos);
                } else {
                    if (!level.isClientSide) {
                        level.playSound(null, lowerPos.getX() + 0.5f, lowerPos.getY() + 1, lowerPos.getZ() + 0.5f,
                                ModSounds.BLOCK_DOOR_LOCKED.get(), SoundSource.BLOCKS, 1f, 1f);
                        player.displayClientMessage(Component.translatable("tip.door.locked"), true);
                    }
                    return InteractionResult.FAIL;
                }
            }
        }
        return InteractionResult.PASS;
    }
}
