package com.mike5321.appletrain.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public class LeatherCouch extends CouchBlock {
    public LeatherCouch(Properties properties) {
        super(properties);
    }

    @Override
    public Vec3 getNorthFacingSitPos(Level level, BlockState state, BlockPos pos) {
        return new Vec3(0.5f, -0.55f, 0.5f);
    }
}
