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

public class BlackSmokeParticle extends TextureSheetParticle {
    protected BlackSmokeParticle(ClientLevel level, double x, double y, double z, double xd, double yd, double zd) {
        super(level, x, y, z);
        this.quadSize = 1f;
        this.setSize(0.25F, 0.25F);
        this.lifetime = 100;

        this.gravity = 3.0E-6F;
        this.yd = 0.5f;
        this.xd = 0.0;

        float col = Mth.nextInt(level.random, 30, 60) / 255f;
        this.setColor(col, col, col);
    }

    @Override
    public void tick() {
        this.quadSize += 0.05f;

        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        if (this.age++ < this.lifetime && !(this.alpha <= 0.0F)) {
            this.yd *= 0.95f;
            this.xd = Mth.clamp(this.xd + 0.1f, 0.0, 1.0);
            this.move(this.xd, this.yd, this.zd);

            if (this.age >= this.lifetime - 60 && this.alpha > 0.01F) {
                this.alpha -= 0.015F;
            }
        } else {
            this.remove();
        }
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
        public Particle createParticle(@NotNull SimpleParticleType type, @NotNull ClientLevel level, double x, double y, double z, double xd, double yd, double zd) {
            BlackSmokeParticle particle = new BlackSmokeParticle(level, x, y, z, xd, yd, zd);
            particle.setAlpha(0.95F);
            particle.pickSprite(this.sprites);
            return particle;
        }
    }
}
