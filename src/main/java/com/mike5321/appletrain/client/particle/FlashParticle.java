package com.mike5321.appletrain.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class FlashParticle extends TextureSheetParticle {
    protected FlashParticle(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, float scale) {
        super(level, x, y, z, xd, yd, zd);
        this.lifetime = 3;
        this.quadSize = scale;
        this.setParticleSpeed(xd, yd, zd);

        this.rCol = 1f;
        this.gCol = 1f;
        this.bCol = 1f;
        this.alpha = 1f;

        this.roll = level.getRandom().nextFloat() * 360f;
        this.oRoll = this.roll;
    }

    @Override
    public @NotNull ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    @Override
    protected int getLightColor(float partialTick) {
        return 0xF000F0;
    }

    @Override
    public void tick() {
        super.tick();
        this.alpha = 1.0f - ((float) this.age / this.lifetime);
    }

    public static class GunshotProvider extends BaseProvider {
        public GunshotProvider(SpriteSet sprites) {
            super(sprites);
        }

        @Override
        public @Nullable Particle createParticle(@NotNull SimpleParticleType type, @NotNull ClientLevel level, double x, double y, double z, double xd, double yd, double zd) {
            return createScaled(level, x, y, z, xd, yd, zd, 0.2f);
        }
    }

    public static class ExplosionProvider extends BaseProvider {
        public ExplosionProvider(SpriteSet sprites) {
            super(sprites);
        }

        @Override
        public @Nullable Particle createParticle(@NotNull SimpleParticleType type, @NotNull ClientLevel level, double x, double y, double z, double xd, double yd, double zd) {
            return createScaled(level, x, y, z, xd, yd, zd, 0.4f);
        }
    }

    public static class BigExplosionProvider extends BaseProvider {
        public BigExplosionProvider(SpriteSet sprites) {
            super(sprites);
        }

        @Override
        public @Nullable Particle createParticle(@NotNull SimpleParticleType type, @NotNull ClientLevel level, double x, double y, double z, double xd, double yd, double zd) {
            return createScaled(level, x, y, z, xd, yd, zd, 0.8f);
        }
    }

    public abstract static class BaseProvider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        protected BaseProvider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        protected Particle createScaled(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, float scale) {
            FlashParticle particle = new FlashParticle(level, x, y, z, xd, yd, zd, scale);
            particle.pickSprite(this.sprites);
            return particle;
        }
    }
}
