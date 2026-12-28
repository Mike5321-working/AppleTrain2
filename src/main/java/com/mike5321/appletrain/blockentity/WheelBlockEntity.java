package com.mike5321.appletrain.blockentity;

import com.mike5321.appletrain.block.WheelBlock;
import com.mike5321.appletrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

public class WheelBlockEntity extends BlockEntity {
    public WheelBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public static WheelBlockEntity create(BlockPos pos, BlockState state) {
        return new WheelBlockEntity(ModBlockEntities.WHEEL.get(), pos, state);
    }

    public float getYaw() {
        return 180 - this.getFacing().toYRot();
    }

    public Direction getFacing() {
        return this.getBlockState().getValue(WheelBlock.FACING);
    }
}
