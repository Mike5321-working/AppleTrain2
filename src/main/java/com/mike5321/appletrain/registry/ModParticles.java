package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Custom SimpleParticleTypes for AppleTrain.
 */
public final class ModParticles {
    public static final DeferredRegister<ParticleType<?>> PARTICLES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, AppleTrainMod.MOD_ID);

    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> SNOWFLAKE = registerSimple("snowflake");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> GUNSHOT = registerSimple("gunshot");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> EXPLOSION = registerSimple("explosion");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BIG_EXPLOSION = registerSimple("big_explosion");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> POISON = registerSimple("poison");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BLACK_SMOKE = registerSimple("black_smoke");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> DUST_PUFF = registerSimple("dust_puff");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> COLD_BREATH = registerSimple("cold_breath");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> DUST_MOTE = registerSimple("dust_mote");
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> HEAL_SPARK = registerSimple("heal_spark");

    private ModParticles() {
    }

    private static DeferredHolder<ParticleType<?>, SimpleParticleType> registerSimple(String name) {
        return PARTICLES.register(name, () -> new SimpleParticleType(true));
    }

    public static void register(IEventBus modEventBus) {
        PARTICLES.register(modEventBus);
    }
}
