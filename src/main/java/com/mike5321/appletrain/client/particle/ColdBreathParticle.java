package com.mike5321.appletrain.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;

/**
 * Crisp Minecraft-style pixel-art breath vapor puff.
 * Steps through vanilla 8x8 generic puff frames without smooth rotation,
 * gently expanding forward from the player's mouth and rising as it dissipates.
 */
public class ColdBreathParticle extends TextureSheetParticle {
    private final SpriteSet sprites;
    private final float baseSize;
    private final float peakAlpha;

    protected ColdBreathParticle(ClientLevel level, double x, double y, double z,
                                 double vx, double vy, double vz, SpriteSet sprites) {
        super(level, x, y, z, vx, vy, vz);
        this.sprites = sprites;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.hasPhysics = true;
        this.gravity = -0.0045f;
        this.friction = 0.91f;

        this.lifetime = 16 + this.random.nextInt(10);
        this.baseSize = 0.068f + this.random.nextFloat() * 0.032f;
        this.peakAlpha = 0.48f + this.random.nextFloat() * 0.14f;

        // Crisp frosty-white Minecraft cloud tint with very subtle icy-blue variation
        float shade = 0.92f + this.random.nextFloat() * 0.08f;
        this.rCol = shade * 0.94f;
        this.gCol = shade * 0.98f;
        this.bCol = Math.min(1.0f, shade * 1.02f);

        // Keep axis-aligned (zero roll) to match vanilla Minecraft cloud/smoke particles
        this.roll = 0f;
        this.oRoll = 0f;
        this.quadSize = this.baseSize * 0.65f;
        this.alpha = this.peakAlpha * 0.45f;
        this.setSpriteFromAge(this.sprites);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.removed) {
            return;
        }
        float life = (float) this.age / (float) Math.max(1, this.lifetime);
        this.setSpriteFromAge(this.sprites);

        // Quick 2-tick appearance near the mouth, then clean dissipation
        float fadeIn = Mth.clamp(this.age / 2.5f, 0.35f, 1.0f);
        float fadeOut = 1.0f - Mth.clamp((life - 0.35f) / 0.65f, 0.0f, 1.0f);
        this.alpha = Mth.clamp(fadeIn * fadeOut * this.peakAlpha, 0.01f, 0.85f);

        // Gentle puff expansion matching vanilla cloud particles
        this.quadSize = this.baseSize * (0.65f + life * 0.72f);
    }

    @Override
    public @NotNull ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(@NotNull SimpleParticleType type, @NotNull ClientLevel level,
                                       double x, double y, double z, double vx, double vy, double vz) {
            return new ColdBreathParticle(level, x, y, z, vx, vy, vz, this.sprites);
        }
    }
}
