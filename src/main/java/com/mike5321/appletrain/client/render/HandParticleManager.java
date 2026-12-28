package com.mike5321.appletrain.client.render;

import com.mike5321.appletrain.client.particle.HandParticle;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages ticking and rendering of first-person hand particles.
 */
public class HandParticleManager {
    private static final int MAX_PARTICLES = 64;
    private final CopyOnWriteArrayList<HandParticle> particles = new CopyOnWriteArrayList<>();
    public static Vector3f vector;

    public void spawn(HandParticle particle) {
        while (this.particles.size() >= MAX_PARTICLES) {
            this.particles.remove(0);
        }
        this.particles.add(particle);
    }

    public int getActiveParticleCount() {
        return this.particles.size();
    }

    public void clear() {
        this.particles.clear();
    }

    public void tick() {
        if (this.particles.isEmpty()) {
            return;
        }
        this.particles.forEach(handParticle -> {
            if (!handParticle.tick(1f)) {
                this.particles.remove(handParticle);
            }
        });
    }

    public void render(PoseStack poseStack, MultiBufferSource bufferSource, int light) {
        vector = new Vector3f(0f, 0f, 1f);
        if (this.particles.isEmpty()) {
            return;
        }

        PoseStack.Pose entry = poseStack.last();
        Matrix4f model = entry.pose();

        for (HandParticle p : this.particles) {
            if (p.texture == null || p.maxAge <= 0f) {
                continue;
            }
            float yRot = p.yRot;
            Vector3f right = new Vector3f(Mth.sin(yRot), Mth.cos(yRot), 0f);
            Vector3f up = new Vector3f(Mth.sin(yRot + Mth.HALF_PI), Mth.cos(yRot + Mth.HALF_PI), 0f);

            RenderType rt = p.renderTypeFactory.apply(p.texture);
            VertexConsumer consumer = bufferSource.getBuffer(rt);

            float half = p.size * 0.5f;
            Vector3f center = new Vector3f(p.x, p.y, p.z);

            float frameHeight = 1f / p.frames;
            int currentFrame;
            if (p.loop) {
                currentFrame = (int) ((p.age / p.maxAge) * p.frames) % p.frames;
            } else {
                currentFrame = Math.min((int) ((p.age / p.maxAge) * p.frames), p.frames - 1);
            }

            float v0 = frameHeight * currentFrame;
            float v1 = v0 + frameHeight;
            float u0 = 0f;
            float u1 = 1f;

            Vector3f c1 = new Vector3f(center).add(new Vector3f(right).mul(-half)).add(new Vector3f(up).mul(-half));
            Vector3f c2 = new Vector3f(center).add(new Vector3f(right).mul(-half)).add(new Vector3f(up).mul(half));
            Vector3f c3 = new Vector3f(center).add(new Vector3f(right).mul(half)).add(new Vector3f(up).mul(half));
            Vector3f c4 = new Vector3f(center).add(new Vector3f(right).mul(half)).add(new Vector3f(up).mul(-half));

            putVertex(consumer, model, c1, u0, v1, p);
            putVertex(consumer, model, c2, u0, v0, p);
            putVertex(consumer, model, c3, u1, v0, p);
            putVertex(consumer, model, c4, u1, v1, p);
        }
    }

    private static void putVertex(VertexConsumer consumer, Matrix4f model, Vector3f pos, float u, float v, HandParticle p) {
        float t = p.age / p.maxAge;

        int n = p.rColors.length;
        float r, g, b;
        if (n == 1) {
            r = p.rColors[0];
            g = p.gColors[0];
            b = p.bColors[0];
        } else {
            float scaled = t * (n - 1);
            int idx = Mth.clamp((int) Math.floor(scaled), 0, n - 1);
            int next = Math.min(idx + 1, n - 1);
            float localT = scaled - idx;

            r = lerp(localT, p.rColors[idx], p.rColors[next]);
            g = lerp(localT, p.gColors[idx], p.gColors[next]);
            b = lerp(localT, p.bColors[idx], p.bColors[next]);
        }

        n = p.aColors.length;
        float a;
        if (n == 1) {
            a = p.aColors[0];
        } else {
            float scaled = t * (n - 1);
            int idx = Mth.clamp((int) Math.floor(scaled), 0, n - 1);
            int next = Math.min(idx + 1, n - 1);
            float localT = scaled - idx;
            a = lerp(localT, p.aColors[idx], p.aColors[next]);
        }

        float displayR = r * a;
        float displayG = g * a;
        float displayB = b * a;

        consumer.addVertex(model, pos.x, pos.y, pos.z)
                .setColor(displayR, displayG, displayB, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(p.light)
                .setNormal(0f, 1f, 0f);
    }

    private static float lerp(float t, float a, float b) {
        return a + t * (b - a);
    }
}
