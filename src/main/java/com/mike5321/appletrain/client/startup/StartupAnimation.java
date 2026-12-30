package com.mike5321.appletrain.client.startup;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.sounds.SoundSource;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL30C;

import java.io.IOException;
import java.io.InputStream;

public final class StartupAnimation implements AutoCloseable {
    private static final int[] GLYPH_EDGES = {0, 105, 184, 265, 299, 376, 459, 516, 593, 627, 717};
    private static final float READY = 2.6f;
    private static final float SPIN = 4.5f;
    private static final float BRAKE = 0.8f;

    private final DynamicTexture atlas;
    private final long started;
    private final float volume;
    private float stop = Float.POSITIVE_INFINITY;
    private float progress;
    private boolean locked;

    // The resource and sound managers are still reloading on the first frame.
    static InputStream resource(String name) throws IOException {
        InputStream input = StartupAnimation.class.getResourceAsStream("/assets/appletrain/startup/" + name);
        if (input == null) throw new IOException("Missing startup asset " + name);
        return input;
    }

    public static StartupAnimation open(Minecraft minecraft) {
        try (InputStream input = resource("atlas.png")) {
            return new StartupAnimation(new DynamicTexture(NativeImage.read(input)),
                    minecraft.options.getSoundSourceVolume(SoundSource.MASTER));
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Using the default NeoForge loading screen", e);
            return null;
        }
    }

    private StartupAnimation(DynamicTexture atlas, float volume) {
        this.atlas = atlas;
        // The 4x artwork is often drawn at less than one eighth of its native size.
        atlas.bind();
        GL30C.glTexParameteri(GL30C.GL_TEXTURE_2D, GL30C.GL_TEXTURE_MAX_LEVEL, 3);
        GL30C.glTexParameteri(GL30C.GL_TEXTURE_2D, GL30C.GL_TEXTURE_MAX_LOD, 3);
        GL30C.glGenerateMipmap(GL30C.GL_TEXTURE_2D);
        this.volume = volume;
        started = Util.getMillis();
        StartupSound.play("intro.wav", volume, started);
    }

    public long scheduleFade(long finished) {
        // NeoForge holds the splash for one second, then blends into the menu for one second.
        long fade = Math.max(finished, started + 6300);
        stop = (fade - started) / 1000f + BRAKE;
        return fade;
    }

    public void render(Window window, float actualProgress) {
        float seconds = (Util.getMillis() - started) / 1000f;
        float elapsed = seconds - READY;
        float remaining = stop - seconds;
        if (!locked && remaining <= 0.06f) {
            locked = true;
            StartupSound.play("lock.wav", volume, started + Math.round(stop * 1000) - 60);
        }

        float w = window.getWidth(), h = window.getHeight();
        // NeoForge sets nearest-neighbour filtering on the bound texture before this pass.
        atlas.setFilter(true, true);
        RenderSystem.setShaderTexture(0, atlas.getId());
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        Matrix4f pose = new Matrix4f().translate(0, h, 0).scale(1, -1, 1);
        quad(buffer, pose, 0, 0, w, h, 565, 185, 10, 10, 0xff000000);

        float scale = Math.min(w * (w <= h ? 0.736f : 0.46f), h * 2f) / 717;
        pose.identity().translate(w / 2, h / 2, 0).scale(scale, -scale, 1).translate(-358.5f, -82, 0);
        drawLogo(buffer, pose, seconds);

        float alpha = ease((elapsed + 0.24f) / 0.52f) * (1 - ease((-remaining - 0.45f) / 0.75f));
        if (alpha > 0) {
            // Pace rapid reloads with the flip sequence. Never outrun the actual reload or
            // show 100% until NeoForge has called its completion handler.
            float u = clamp(elapsed / SPIN);
            float limit = 0.6f * u + 0.21f * ease(u / 0.3f) + 0.11f * ease((u - 0.34f) / 0.17f)
                    + 0.08f * ease((u - 0.77f) / 0.18f);
            progress = Math.max(progress, Math.min(limit, actualProgress));
            int percent = remaining <= 0 ? 100 : Math.min(99, (int) (100 * progress));
            float size = h <= 480 ? 26 : Math.clamp(Math.min(0.032f * w, 0.054f * h), 32, 70);
            float y = h <= 480 ? 0.83f : w <= h ? 0.70f : 0.76f;
            pose.identity().translate(w / 2, h * (1 - y), 0).scale(size / 48, -size / 48, 1).translate(-59, -24, 0);
            drawLoader(buffer, pose, percent, wheelAngle(elapsed, remaining), white(alpha));
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    private static void drawLogo(BufferBuilder buffer, Matrix4f pose, float seconds) {
        float x = clamp(seconds / 1.1f);
        float width = 717 * settle(x, 0.7f, 0.02f);
        int tint = white(clamp(x * 4));
        quad(buffer, pose, (717 - width) / 2, 0, width, 20, 0, 0, 717, 20, tint);
        quad(buffer, pose, (717 - width) / 2, 144, width, 20, 0, 144, 717, 20, tint);
        if (seconds >= READY) {
            quad(buffer, pose, 0, 20, 717, 124, 0, 20, 717, 124, -1);
            return;
        }
        float phase = (seconds - 1.3f) / 1.3f;
        for (int i = 0; i < 10; i++) {
            float t = clamp((phase - 0.55f * i / 9) / 0.45f);
            if (t == 0) break;
            float left = GLYPH_EDGES[i], span = GLYPH_EDGES[i + 1] - left;
            int side = i % 2 == 0 ? 1 : -1;
            float hinge = 82 + side * 70 * (settle(t, 0.71f, 0.038f) - 1);
            if (t >= 0.72f) {
                quad(buffer, pose, left, hinge - 62, span, 124, left, 20, span, 124, -1);
                continue;
            }
            float face = (float) Math.sin(ease((t - 0.13f) / 0.59f) * Math.PI / 2);
            float gap = side * 1.15f * (1 - ease((t - 0.55f) / 0.17f));
            flap(buffer, pose, left, span, hinge - gap, side == 1, 1, 0.65f + 0.35f * ease(t / 0.59f));
            flap(buffer, pose, left, span, hinge + gap, side == -1, face, face * (0.52f + 0.48f * face));
        }
    }

    private static void flap(BufferBuilder buffer, Matrix4f pose, float x, float width, float hinge,
                             boolean top, float scale, float opacity) {
        float height = Math.min(62 * scale, top ? hinge - 13 : 151 - hinge);
        if (height <= 0) return;
        float srcHeight = height / scale;
        quad(buffer, pose, x, top ? hinge - height : hinge, width, height,
                x, top ? 82 - srcHeight : 82, width, srcHeight, white(opacity));
    }

    private static float wheelAngle(float elapsed, float remaining) {
        // Integrate a linear ramp up, constant speed while waiting, and a final deceleration.
        float ramp = 0.12f * SPIN;
        float t = Math.max(0, elapsed);
        float brake = Math.max(0, BRAKE - remaining);
        float travel = t < ramp ? t * t / (2 * ramp) : t - ramp / 2;
        travel -= brake < BRAKE ? brake * brake / (2 * BRAKE) : brake - BRAKE / 2;
        return (float) Math.toRadians(travel * 194);
    }

    private static void drawLoader(BufferBuilder buffer, Matrix4f pose, int pct, float radians, int tint) {
        Matrix4f wheel = new Matrix4f(pose).translate(24, 24, 0).rotateZ(radians);
        quad(buffer, wheel, -24, -24, 48, 48, 0, 166, 96, 96, tint);
        int x = pct < 10 ? 48 : pct == 100 ? 68 : 61;
        if (pct == 100) digit(buffer, pose, 1, x - 14, tint);
        if (pct >= 10) digit(buffer, pose, pct / 10 % 10, x, tint);
        digit(buffer, pose, pct % 10, x + 19, tint);
        quad(buffer, pose, x + 37, 10, 22, 28, 492, 168, 44, 56, tint);
    }

    private static void digit(BufferBuilder buffer, Matrix4f pose, int digit, int x, int tint) {
        quad(buffer, pose, x - 2, 10, 19, 28, 112 + digit * 38, 168, 38, 56, tint);
    }

    // Atlas coordinates are in the source SVG's units, rasterized at 4x.
    private static void quad(BufferBuilder buffer, Matrix4f pose, float x, float y, float w, float h,
                             float u, float v, float sw, float sh, int color) {
        float right = (u + sw) / 717, bottom = (v + sh) / 264;
        u /= 717;
        v /= 264;
        buffer.addVertex(pose, x, y, 0).setUv(u, v).setColor(color);
        buffer.addVertex(pose, x, y + h, 0).setUv(u, bottom).setColor(color);
        buffer.addVertex(pose, x + w, y + h, 0).setUv(right, bottom).setColor(color);
        buffer.addVertex(pose, x + w, y, 0).setUv(right, v).setColor(color);
    }

    private static int white(float alpha) {
        return Math.round(alpha * 255) << 24 | 0xffffff;
    }

    private static float clamp(float t) {
        return Math.clamp(t, 0, 1);
    }

    private static float ease(float t) {
        t = clamp(t);
        return t * t * (3 - 2 * t);
    }

    private static float settle(float t, float peak, float extra) {
        if (t >= peak) return 1 + extra * (1 - ease((t - peak) / (1 - peak)));
        float u = t / peak, ratio = peak / (1 - peak);
        float bias = 1 - extra / (1 + extra) * ratio * ratio;
        return (1 + extra) * (ease(u) + 3 * bias * u * u * (1 - u) * (1 - u));
    }

    @Override
    public void close() {
        atlas.close();
    }
}
