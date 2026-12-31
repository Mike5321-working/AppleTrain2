package com.mike5321.appletrain.blockentity;

import com.mike5321.appletrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** A render anchor. Room contents are held by the round, never copied into a template or block item. */
public final class RoomTrunkBlockEntity extends BlockEntity {
    public RoomTrunkBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.ROOM_TRUNK.get(), pos, state);
    }
}
