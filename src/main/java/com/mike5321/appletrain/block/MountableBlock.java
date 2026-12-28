package com.mike5321.appletrain.block;

import com.mike5321.appletrain.entity.SeatEntity;
import com.mike5321.appletrain.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public abstract class MountableBlock extends Block {
    public MountableBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return super.getShape(state, level, pos, context);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        float radius = 1;
        if (!player.isShiftKeyDown()
                && player.position().subtract(pos.getCenter()).length() <= 1.5f
                && !(player.getMainHandItem().getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof MountableBlock)
                && level.getEntitiesOfClass(SeatEntity.class, AABB.ofSize(pos.getCenter(), radius, radius, radius), Entity::isAlive).isEmpty()) {

            if (level.isClientSide) {
                return InteractionResult.SUCCESS;
            }

            SeatEntity seatEntity = ModEntities.SEAT.get().create(level);
            if (seatEntity == null) {
                return InteractionResult.PASS;
            }

            Vec3 sitPos = this.getSitPos(level, state, pos);
            Vec3 worldPos = Vec3.atLowerCornerOf(pos).add(sitPos);
            seatEntity.moveTo(worldPos.x, worldPos.y, worldPos.z, 0, 0);
            seatEntity.setSeatPos(pos);
            level.addFreshEntity(seatEntity);
            player.startRiding(seatEntity);

            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    public abstract Vec3 getSitPos(Level level, BlockState state, BlockPos pos);
}
