package com.mike5321.appletrain.block;

import com.mike5321.appletrain.blockentity.BeveragePlateBlockEntity;
import com.mike5321.appletrain.registry.ModBlockEntities;
import com.mike5321.appletrain.registry.ModDataComponents;
import com.mike5321.appletrain.registry.ModItems;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class FoodPlatterBlock extends BaseEntityBlock {
    public static final MapCodec<FoodPlatterBlock> CODEC = simpleCodec(FoodPlatterBlock::new);

    public FoodPlatterBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        BeveragePlateBlockEntity plate = new BeveragePlateBlockEntity(pos, state);
        plate.setDrink(false);
        return plate;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return this.getShapeForState(state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return this.getShapeForState(state);
    }

    protected VoxelShape getShapeForState(BlockState state) {
        return box(0, 0, 0, 16, 2, 16);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, @NotNull Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(level.getBlockEntity(pos) instanceof BeveragePlateBlockEntity blockEntity)) {
            return InteractionResult.PASS;
        }

        if (player.isCreative()) {
            ItemStack heldItem = player.getItemInHand(InteractionHand.MAIN_HAND);
            if (!heldItem.isEmpty()) {
                blockEntity.addItem(heldItem);
                return InteractionResult.SUCCESS;
            }
        }
        if (player.getItemInHand(InteractionHand.MAIN_HAND).is(ModItems.POISON_VIAL.get()) && blockEntity.getPoisoner() == null) {
            blockEntity.setPoisoner(player.getStringUUID());
            player.getItemInHand(InteractionHand.MAIN_HAND).shrink(1);
            player.playNotifySound(SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 0.5f, 1f);
            return InteractionResult.SUCCESS;
        }
        if (player.getItemInHand(InteractionHand.MAIN_HAND).isEmpty()) {
            List<ItemStack> platter = blockEntity.getStoredItems();
            if (platter.isEmpty()) {
                return InteractionResult.SUCCESS;
            }

            boolean hasPlatterItem = false;
            for (ItemStack platterItem : platter) {
                for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                    ItemStack invItem = player.getInventory().getItem(i);
                    if (invItem.getItem() == platterItem.getItem()) {
                        hasPlatterItem = true;
                        break;
                    }
                }
                if (hasPlatterItem) {
                    break;
                }
            }

            if (!hasPlatterItem) {
                ItemStack randomItem = platter.get(level.random.nextInt(platter.size())).copy();
                randomItem.setCount(1);
                randomItem.set(DataComponents.MAX_STACK_SIZE, 1);
                String poisoner = blockEntity.getPoisoner();
                if (poisoner != null) {
                    randomItem.set(ModDataComponents.POISONER.get(), poisoner);
                    blockEntity.setPoisoner(null);
                }
                player.playNotifySound(SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 1f, 1f);
                player.setItemInHand(InteractionHand.MAIN_HAND, randomItem);
            }
        }

        return InteractionResult.PASS;
    }

    @Override
    public @Nullable <T extends BlockEntity> BlockEntityTicker<T> getTicker(@NotNull Level level, BlockState state, BlockEntityType<T> type) {
        if (!level.isClientSide || !type.equals(ModBlockEntities.BEVERAGE_PLATE.get())) {
            return null;
        }
        return BeveragePlateBlockEntity::clientTick;
    }
}
