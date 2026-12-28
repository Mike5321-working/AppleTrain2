package com.mike5321.appletrain.client.particle;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;

import java.util.function.Function;

/**
 * First-person view-space particle rendered attached to the held item pose stack.
 */
public class HandParticle {
    public float x, y, z;
    public float vx, vy, vz;
    public float yRot;
    public float age;
    public float maxAge;
    public float size;
    public ResourceLocation texture;
    public int light;
    public int frames;
    public boolean loop;
    public float u0, v0, u1, v1;
    public float[] rColors = {1f};
    public float[] gColors = {1f};
    public float[] bColors = {1f};
    public float[] aColors = {1f};

    public Function<ResourceLocation, RenderType> renderTypeFactory;

    public HandParticle() {
        this.u0 = 0f;
        this.v0 = 0f;
        this.u1 = 1f;
        this.v1 = 1f;
        this.age = 0f;

        this.x = 0f;
        this.y = 0f;
        this.z = 0f;
        this.vx = 0f;
        this.vy = 0f;
        this.vz = 0f;

        this.loop = false;
        this.frames = 1;
        this.size = 1f;

        this.renderTypeFactory = RenderType::entityTranslucent;
    }

    public boolean tick(float dt) {
        this.age += dt;
        if (this.age >= this.maxAge) {
            return false;
        }
        this.x += this.vx * dt;
        this.y += this.vy * dt;
        this.z += this.vz * dt;
        return true;
    }

    public HandParticle setPos(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
        return this;
    }

    public HandParticle setVelocity(float vx, float vy, float vz) {
        this.vx = vx;
        this.vy = vy;
        this.vz = vz;
        return this;
    }

    public HandParticle setYRot(float yRot) {
        this.yRot = yRot;
        return this;
    }

    public HandParticle setTexture(ResourceLocation texture) {
        this.texture = texture;
        return this;
    }

    public HandParticle setMaxAge(float maxAge) {
        this.maxAge = maxAge + 1f;
        return this;
    }

    public HandParticle setAnimation(int frames, boolean shouldLoop) {
        this.frames = Math.max(1, frames);
        this.loop = shouldLoop;
        return this;
    }

    public HandParticle setLight(int block, int sky) {
        block = Math.max(0, Math.min(15, block));
        sky = Math.max(0, Math.min(15, sky));
        this.light = (sky << 20) | (block << 4);
        return this;
    }

    public HandParticle setSize(float size) {
        this.size = size;
        return this;
    }

    public HandParticle setRenderType(Function<ResourceLocation, RenderType> factory) {
        this.renderTypeFactory = factory;
        return this;
    }

    public HandParticle setColors(int... argbColors) {
        if (argbColors.length == 0) {
            return this;
        }
        int n = argbColors.length;
        this.rColors = new float[n];
        this.gColors = new float[n];
        this.bColors = new float[n];
        this.aColors = new float[n];

        for (int i = 0; i < n; i++) {
            int c = argbColors[i];
            this.rColors[i] = FastColor.ARGB32.red(c) / 255f;
            this.gColors[i] = FastColor.ARGB32.green(c) / 255f;
            this.bColors[i] = FastColor.ARGB32.blue(c) / 255f;
            this.aColors[i] = FastColor.ARGB32.alpha(c) / 255f;
        }
        return this;
    }

    public HandParticle setAlpha(float... alphas) {
        if (alphas.length == 0) {
            return this;
        }
        this.aColors = new float[alphas.length];
        System.arraycopy(alphas, 0, this.aColors, 0, alphas.length);
        return this;
    }
}
