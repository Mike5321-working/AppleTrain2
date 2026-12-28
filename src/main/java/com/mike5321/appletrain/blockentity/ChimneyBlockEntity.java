package com.mike5321.appletrain.blockentity;

import com.mike5321.appletrain.registry.ModBlockEntities;
import com.mike5321.appletrain.registry.ModParticles;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class ChimneyBlockEntity extends SyncingBlockEntity {
    public ChimneyBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.CHIMNEY.get(), pos, state);
    }

    public static <T extends BlockEntity> void clientTick(Level level, BlockPos pos, BlockState state, T blockEntity) {
        level.addParticle(ModParticles.BLACK_SMOKE.get(), pos.getX() + 0.5f, pos.getY(), pos.getZ() + 0.5f, 0, 0, 0);
    }
}
