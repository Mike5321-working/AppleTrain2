package com.mike5321.appletrain.datagen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModParticles;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.data.ExistingFileHelper;
import net.neoforged.neoforge.common.data.ParticleDescriptionProvider;

final class ModParticlesProvider extends ParticleDescriptionProvider {
    ModParticlesProvider(PackOutput output, ExistingFileHelper files) {
        super(output, files);
    }

    @Override
    protected void addDescriptions() {
        spriteSet(ModParticles.SNOWFLAKE.get(), AppleTrainMod.id("snow"), 5, false);
        var gunshot = AppleTrainMod.id("gunshot");
        sprite(ModParticles.GUNSHOT.get(), gunshot);
        sprite(ModParticles.EXPLOSION.get(), gunshot);
        sprite(ModParticles.BIG_EXPLOSION.get(), gunshot);
        sprite(ModParticles.POISON.get(), ResourceLocation.withDefaultNamespace("raid_omen"));
        spriteSet(ModParticles.BLACK_SMOKE.get(), ResourceLocation.withDefaultNamespace("big_smoke"), 12, false);
        sprite(ModParticles.DUST_PUFF.get(), AppleTrainMod.id("dust_puff"));
        spriteSet(ModParticles.COLD_BREATH.get(), ResourceLocation.withDefaultNamespace("generic"), 8, true);
        sprite(ModParticles.DUST_MOTE.get(), AppleTrainMod.id("dust_mote"));
        sprite(ModParticles.HEAL_SPARK.get(), AppleTrainMod.id("heal_spark"));
    }
}
