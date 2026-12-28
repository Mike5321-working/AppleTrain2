package com.mike5321.appletrain.entity;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.GameplayHooks;
import com.mike5321.appletrain.registry.ModEntities;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.registry.ModParticles;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.NotNull;

public class GrenadeEntity extends ThrowableItemProjectile {
    private static final ResourceLocation DEATH_REASON_GRENADE = AppleTrainMod.id("grenade");

    public GrenadeEntity(EntityType<? extends ThrowableItemProjectile> type, Level level) {
        super(type, level);
    }

    public GrenadeEntity(Level level) {
        super(ModEntities.GRENADE.get(), level);
    }

    @Override
    protected @NotNull Item getDefaultItem() {
        return ModItems.THROWN_GRENADE.get();
    }

    @Override
    protected void onHit(HitResult hitResult) {
        super.onHit(hitResult);
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.playSound(null, this.blockPosition(), ModSounds.ITEM_GRENADE_EXPLODE.get(),
                    SoundSource.PLAYERS, 5f, 1f + this.getRandom().nextFloat() * 0.1f - 0.05f);
            serverLevel.sendParticles(ModParticles.BIG_EXPLOSION.get(), this.getX(), this.getY() + 0.1f, this.getZ(), 1, 0, 0, 0, 0);
            serverLevel.sendParticles(ParticleTypes.SMOKE, this.getX(), this.getY() + 0.1f, this.getZ(), 100, 0, 0, 0, 0.2f);
            serverLevel.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, this.getDefaultItem().getDefaultInstance()),
                    this.getX(), this.getY() + 0.1f, this.getZ(), 100, 0, 0, 0, 1f);

            for (ServerPlayer player : serverLevel.getPlayers(serverPlayer ->
                    this.getBoundingBox().inflate(3f).contains(serverPlayer.position())
                            && GameplayHooks.isPlayerAliveAndSurvival(serverPlayer))) {
                GameplayHooks.killPlayer(player, true, this.getOwner() instanceof Player owner ? owner : null, DEATH_REASON_GRENADE);
            }
            this.discard();
        }
    }
}
