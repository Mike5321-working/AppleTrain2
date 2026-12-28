package com.mike5321.appletrain.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaternionf;

public class SnowflakeParticle extends TextureSheetParticle {
    private final float yRand;
    private final float zRand;

    private float angleX;
    private float angleY;
    private float angleZ;
    private float prevAngleX;
    private float prevAngleY;
    private float prevAngleZ;
    private final float angleRandX;
    private final float angleRandY;
    private final float angleRandZ;

    public SnowflakeParticle(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, SpriteSet sprites) {
        super(level, x, y, z, xd, yd, zd);

        this.xd = xd;
        this.yd = yd;
        this.zd = zd;

        this.zRand = level.random.nextFloat() * 2 - 1;
        this.yRand = level.random.nextFloat() * 2 - 1;

        this.angleRandX = (level.random.nextFloat() * 2 - 1) * 0.1f;
        this.angleRandY = (level.random.nextFloat() * 2 - 1) * 0.1f;
        this.angleRandZ = (level.random.nextFloat() * 2 - 1) * 0.1f;

        this.lifetime = 40 + level.random.nextInt(20);
        this.quadSize = 0.1f + level.random.nextFloat() * 0.1f;
        this.alpha = 0f;

        this.setSprite(sprites.get(level.random));
    }

    @Override
    public @NotNull ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
    }

    @Override
    public void tick() {
        super.tick();
        this.alpha += 0.01f;

        float v = 0.2f;
        float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        this.zd = Math.sin(this.zRand + this.age / 2f + partialTick) * v;
        this.yd = -0.1f + Math.sin(this.yRand + this.age / 2f + partialTick) * v;

        this.prevAngleX = this.angleX;
        this.prevAngleY = this.angleY;
        this.prevAngleZ = this.angleZ;

        this.angleX += this.angleRandX;
        this.angleY += this.angleRandY;
        this.angleZ += this.angleRandZ;

        if (this.onGround || this.xd == 0.0) {
            this.remove();
        }
    }

    @Override
    public void render(@NotNull VertexConsumer buffer, @NotNull Camera camera, float partialTicks) {
        Quaternionf quaternionf = new Quaternionf();
        this.getFacingCameraMode().setRotation(quaternionf, camera, partialTicks);
        quaternionf.rotateXYZ(
                Mth.lerp(partialTicks, this.prevAngleX, this.angleX),
                Mth.lerp(partialTicks, this.prevAngleY, this.angleY),
                Mth.lerp(partialTicks, this.prevAngleZ, this.angleZ)
        );
        this.renderRotatedQuad(buffer, camera, quaternionf, partialTicks);
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(@NotNull SimpleParticleType type, @NotNull ClientLevel level, double x, double y, double z, double xd, double yd, double zd) {
            return new SnowflakeParticle(level, x, y, z, xd, yd, zd, this.sprites);
        }
    }
}
