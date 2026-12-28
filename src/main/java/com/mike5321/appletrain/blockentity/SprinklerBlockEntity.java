package com.mike5321.appletrain.blockentity;

import com.mike5321.appletrain.block.SprinklerBlock;
import com.mike5321.appletrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class SprinklerBlockEntity extends SyncingBlockEntity {
    private boolean powered;

    public SprinklerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SPRINKLER.get(), pos, state);
        this.setPowered(state.getValue(SprinklerBlock.POWERED));
    }

    public static <T extends BlockEntity> void clientTick(Level level, BlockPos pos, BlockState state, T blockEntity) {
        if (!(blockEntity instanceof SprinklerBlockEntity entity) || !entity.isPowered()) {
            return;
        }
        Direction direction = SprinklerBlock.getDirection(state);
        RandomSource random = level.getRandom();

        float offsetScale = 0.2f;
        float randomOffsetScale = 0.2f;
        float velScale = 0.5f;
        double x = pos.getX() + 0.5;
        double y = pos.getY();
        double z = pos.getZ() + 0.5;

        for (int i = 0; i < 5; i++) {
            level.addParticle(
                    direction == Direction.DOWN ? ParticleTypes.FALLING_WATER : ParticleTypes.SPLASH,
                    x - direction.getStepX() * offsetScale + ((random.nextFloat() * 2f - 1f) * (direction.getAxis() != Direction.Axis.X ? randomOffsetScale : 0)),
                    (direction == Direction.DOWN ? 0.5 : 0.6) + y - direction.getStepY() * offsetScale + ((random.nextFloat() * 2f - 1f) * (direction.getAxis() != Direction.Axis.Y ? randomOffsetScale : 0)),
                    z - direction.getStepZ() * offsetScale + ((random.nextFloat() * 2f - 1f) * (direction.getAxis() != Direction.Axis.Z ? randomOffsetScale : 0)),
                    direction.getStepX() * velScale,
                    direction.getStepY() * velScale * (direction == Direction.UP ? 20f : 0),
                    direction.getStepZ() * velScale
            );
        }
    }

    public boolean isPowered() {
        return this.powered;
    }

    public void setPowered(boolean powered) {
        this.powered = powered;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("powered", this.isPowered());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.setPowered(tag.getBoolean("powered"));
    }
}
