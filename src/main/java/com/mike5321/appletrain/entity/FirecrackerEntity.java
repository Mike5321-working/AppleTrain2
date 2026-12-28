package com.mike5321.appletrain.entity;

import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModParticles;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;

public class FirecrackerEntity extends Entity {
    public FirecrackerEntity(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override
    public void tick() {
        super.tick();
        double angle = Math.toRadians(this.getYRot() + 110);
        Vector3d particlePos = new Vector3d(Math.cos(angle), 0.1f, Math.sin(angle)).mul(0.3f);
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            if (this.tickCount % 5 == 0) {
                this.level().addParticle(ParticleTypes.SMOKE,
                        this.getX() + particlePos.x(),
                        this.getY() + particlePos.y(),
                        this.getZ() + particlePos.z(),
                        0, 0, 0);
            }
        } else {
            if (this.tickCount >= GameplayHooks.getFirecrackerFuseTicks()) {
                serverLevel.playSound(null, this.blockPosition(), ModSounds.ITEM_REVOLVER_SHOOT.get(),
                        SoundSource.PLAYERS, 5f, 1f + this.getRandom().nextFloat() * 0.1f - 0.05f);
                serverLevel.sendParticles(ModParticles.EXPLOSION.get(), this.getX(), this.getY() + 0.1f, this.getZ(), 1, 0, 0, 0, 0);
                serverLevel.sendParticles(ParticleTypes.SMOKE, this.getX(), this.getY() + 0.1f, this.getZ(), 25, 0, 0, 0, 0.05f);
                this.discard();
            }
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}
