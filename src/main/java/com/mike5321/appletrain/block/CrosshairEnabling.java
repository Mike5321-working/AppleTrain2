package com.mike5321.appletrain.block;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public interface CrosshairEnabling {
    boolean shouldShowCrosshair(Level level, BlockState state, BlockHitResult hit);
}
