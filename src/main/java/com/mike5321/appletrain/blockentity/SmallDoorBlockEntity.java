package com.mike5321.appletrain.blockentity;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

public class SmallDoorBlockEntity extends DoorBlockEntity {
    public SmallDoorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public static SmallDoorBlockEntity createGlass(BlockPos pos, BlockState state) {
        return new SmallDoorBlockEntity(ModBlockEntities.SMALL_GLASS_DOOR.get(), pos, state);
    }

    public static SmallDoorBlockEntity createWood(BlockPos pos, BlockState state) {
        return new SmallDoorBlockEntity(ModBlockEntities.SMALL_WOOD_DOOR.get(), pos, state);
    }

    @Override
    protected void toggleBlocks() {
        if (this.level == null) {
            return;
        }
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        this.level.setBlock(this.worldPosition, this.getBlockState().setValue(SmallDoorBlock.OPEN, this.open), flags);
        this.level.setBlock(this.worldPosition.above(), this.getBlockState()
                .setValue(SmallDoorBlock.OPEN, this.open)
                .setValue(SmallDoorBlock.HALF, DoubleBlockHalf.UPPER), flags);
    }

    @Override
    protected void toggleOpen() {
        super.toggleOpen();
        if (this.level == null) {
            return;
        }
        SmallDoorBlockEntity neighbor = SmallDoorBlock.getNeighborDoorEntity(getBlockState(), this.level, getBlockPos());
        if (neighbor != null && neighbor.isOpen() != isOpen()) neighbor.toggle(true);
    }
}
