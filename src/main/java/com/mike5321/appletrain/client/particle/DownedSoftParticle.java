package com.mike5321.appletrain.client.particle;

import com.mike5321.appletrain.registry.ModParticles;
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
 * Silky feathered billboard particles matching V8 prototype:
 * - DUST_PUFF: billowing warm-ivory carpet dust clouds on fall slam & dragging
 * - DUST_MOTE: sunlit warm airborne fiber specks
 * - HEAL_SPARK: warm emerald-gold healing sparkles rising during rescue
 */
public class DownedSoftParticle extends TextureSheetParticle {
    public enum Kind {
        DUST_PUFF,
        COLD_BREATH,
        DUST_MOTE,
        HEAL_SPARK
    }

    private final Kind kind;
    private final float baseSize;
    private final float maxAlpha;
    private final float spinSpeed;

    protected DownedSoftParticle(ClientLevel level, double x, double y, double z,
                                 double vx, double vy, double vz, SpriteSet sprites, Kind kind) {
        super(level, x, y, z, vx, vy, vz);
        this.kind = kind;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.hasPhysics = false;

        switch (kind) {
            case COLD_BREATH -> {
                this.lifetime = 15 + this.random.nextInt(7);
                this.baseSize = 0.092f + this.random.nextFloat() * 0.045f;
                this.maxAlpha = 0.32f;
                this.spinSpeed = 0.03f;
                this.rCol = 0.84f;
                this.gCol = 0.94f;
                this.bCol = 1f;
                this.gravity = -0.008f;
                this.friction = 0.96f;
            }
            case DUST_PUFF -> {
                this.lifetime = 24 + this.random.nextInt(12);
                this.baseSize = 0.10f + this.random.nextFloat() * 0.07f;
                this.maxAlpha = 0.28f;
                this.spinSpeed = (this.random.nextBoolean() ? 1f : -1f) * (0.025f + this.random.nextFloat() * 0.03f);
                this.rCol = 0.96f;
                this.gCol = 0.91f;
                this.bCol = 0.83f;
                this.gravity = -0.004f;
                this.friction = 0.94f;
            }
            case DUST_MOTE -> {
                this.lifetime = 22 + this.random.nextInt(14);
                this.baseSize = 0.045f + this.random.nextFloat() * 0.03f;
                this.maxAlpha = 0.55f;
                this.spinSpeed = (this.random.nextBoolean() ? 1f : -1f) * 0.04f;
                this.rCol = 1.0f;
                this.gCol = 0.95f;
                this.bCol = 0.85f;
                this.gravity = -0.006f;
                this.friction = 0.95f;
            }
            case HEAL_SPARK -> {
                this.lifetime = 22 + this.random.nextInt(12);
                this.baseSize = 0.065f + this.random.nextFloat() * 0.04f;
                this.maxAlpha = 0.78f;
                this.spinSpeed = 0f;
                this.rCol = 0.82f;
                this.gCol = 1.0f;
                this.bCol = 0.90f;
                this.gravity = -0.015f;
                this.friction = 0.96f;
            }
            default -> {
                this.lifetime = 20;
                this.baseSize = 0.15f;
                this.maxAlpha = 0.5f;
                this.spinSpeed = 0f;
            }
        }

        this.roll = this.random.nextFloat() * Mth.TWO_PI;
        this.oRoll = this.roll;
        this.quadSize = this.baseSize * 0.65f;
        this.alpha = 0.01f;
        this.pickSprite(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        this.oRoll = this.roll;
        this.roll += this.spinSpeed;
        float life = (float) this.age / (float) Math.max(1, this.lifetime);
        float env = Mth.sin(life * Mth.PI);
        this.alpha = Mth.clamp(env * this.maxAlpha, 0.01f, 0.95f);
        if (this.kind == Kind.DUST_PUFF || this.kind == Kind.COLD_BREATH) {
            this.quadSize = this.baseSize * (0.62f + life * 0.85f);
        } else if (this.kind == Kind.HEAL_SPARK) {
            this.quadSize = this.baseSize * (0.85f + env * 0.40f);
        } else {
            this.quadSize = this.baseSize * (0.85f + life * 0.35f);
        }
    }

    @Override
    public @NotNull ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    @Override
    public int getLightColor(float partialTick) {
        if (this.kind == Kind.HEAL_SPARK) {
            return 0xF000F0; // Fullbright warm emerald glow
        }
        return super.getLightColor(partialTick);
    }

    public static class DustPuffProvider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public DustPuffProvider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(@NotNull SimpleParticleType type, @NotNull ClientLevel level,
                                       double x, double y, double z, double vx, double vy, double vz) {
            return new DownedSoftParticle(level, x, y, z, vx, vy, vz, this.sprites,
                    type == ModParticles.COLD_BREATH.get() ? Kind.COLD_BREATH : Kind.DUST_PUFF);
        }
    }

    public static class DustMoteProvider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public DustMoteProvider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(@NotNull SimpleParticleType type, @NotNull ClientLevel level,
                                       double x, double y, double z, double vx, double vy, double vz) {
            return new DownedSoftParticle(level, x, y, z, vx, vy, vz, this.sprites, Kind.DUST_MOTE);
        }
    }

    public static class HealSparkProvider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public HealSparkProvider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(@NotNull SimpleParticleType type, @NotNull ClientLevel level,
                                       double x, double y, double z, double vx, double vy, double vz) {
            return new DownedSoftParticle(level, x, y, z, vx, vy, vz, this.sprites, Kind.HEAL_SPARK);
        }
    }
}
