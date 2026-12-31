package com.mike5321.appletrain.early;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.LongSupplier;

/**
 * Shared state, timing, layout math, and quad geometry for the AppleTrain startup screen.
 * Lives in the FML SERVICE layer so both the early GLFW/OpenGL window and Minecraft's
 * {@code LoadingOverlay} render from the exact same continuous timeline and geometry.
 */
public final class StartupScene {
    private static final int[] GLYPH_EDGES = {0, 105, 184, 265, 299, 376, 459, 516, 593, 627, 717};
    private static final float ATLAS_WIDTH = 717f;
    private static final float ATLAS_HEIGHT = 264f;
    private static final float READY = 2.6f;
    private static final float SPIN = 4.5f;
    private static final float BRAKE = 0.8f;

    @FunctionalInterface
    public interface QuadSink {
        void emit(float x0, float y0, float u0, float v0,
                  float x1, float y1, float u1, float v1,
                  float x2, float y2, float u2, float v2,
                  float x3, float y3, float u3, float v3,
                  int argb);
    }

    /** Destination of the loading wheel in top-left framebuffer pixels, during the final second. */
    public record Arrival(float x, float y, float diameter, float progress) {}

    private final LongSupplier clockMillis;
    private volatile float volume;
    private volatile long started = -1L;
    private volatile float stop = Float.POSITIVE_INFINITY;
    private float progress;
    private boolean locked;
    private boolean introPlayed;

    private final Transform2D pose = new Transform2D();
    private final Transform2D wheelPose = new Transform2D();

    public StartupScene(float initialVolume) {
        this(initialVolume, StartupScene::nowMillis);
    }

    public StartupScene(float initialVolume, LongSupplier clockMillis) {
        this.volume = clamp(initialVolume);
        this.clockMillis = clockMillis;
    }

    public static float wordmarkWidth(float w, float h) {
        return Math.min(w * (w <= h ? .736f : .46f), h * 2f);
    }

    public static long nowMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    public static InputStream resource(String name) throws IOException {
        InputStream input = StartupScene.class.getResourceAsStream("/META-INF/appletrain-startup/" + name);
        if (input == null) {
            input = StartupScene.class.getResourceAsStream("/assets/appletrain/startup/" + name);
        }
        if (input == null) {
            throw new IOException("Missing startup asset " + name);
        }
        return input;
    }

    /**
     * Reads Minecraft's persisted Master Volume from {@code options.txt} without failing on
     * missing files or duplicate keys (a known pitfall in NeoForge's own options parser).
     */
    public static float readMasterVolume(Path gameDir) {
        if (gameDir == null) return 1.0f;
        Path optionsFile = gameDir.resolve("options.txt");
        if (!Files.isRegularFile(optionsFile)) return 1.0f;
        try {
            for (String line : Files.readAllLines(optionsFile, StandardCharsets.UTF_8)) {
                if (line.startsWith("soundCategory_master:")) {
                    String raw = line.substring("soundCategory_master:".length()).trim();
                    return clamp(Float.parseFloat(raw));
                }
            }
        } catch (IOException | NumberFormatException ignored) {
        }
        return 1.0f;
    }

    public synchronized void startIfNeeded() {
        if (started >= 0L) return;
        started = clockMillis.getAsLong();
        if (!introPlayed) {
            introPlayed = true;
            StartupAudio.play("intro.wav", volume, started, clockMillis);
        }
    }

    public void setVolume(float volume) {
        this.volume = clamp(volume);
    }

    public synchronized long scheduleFade(long finishedMillis) {
        startIfNeeded();
        // Hold the splash for one second after completion, then cross-fade into the menu over one second.
        long fade = Math.max(finishedMillis, started + 6300L);
        stop = (fade - started) / 1000f + BRAKE;
        return fade;
    }

    /**
     * Emits all quads for the current frame in Y-up framebuffer pixel coordinates
     * ({@code [0..w] x [0..h]}), matching an orthographic projection {@code setOrtho(0, w, 0, h)}.
     */
    public void emitQuads(float w, float h, float targetProgress, QuadSink sink) {
        emitQuads(w, h, targetProgress, null, sink);
    }

    public synchronized void emitQuads(float w, float h, float targetProgress, Arrival arrival, QuadSink sink) {
        startIfNeeded();
        if (w <= 0f || h <= 0f) return;

        float seconds = (clockMillis.getAsLong() - started) / 1000f;
        float elapsed = seconds - READY;
        float remaining = stop - seconds;
        if (!locked && remaining <= 0.06f) {
            locked = true;
            StartupAudio.play("lock.wav", volume, started + Math.round(stop * 1000f) - 60L, clockMillis);
        }

        // During the handoff the title screen already draws the night and the moving wordmark.
        if (arrival == null) {
            // Solid black background sampled from the opaque black swatch in atlas.png
            pose.identity().translate(0f, h).scale(1f, -1f);
            quad(sink, pose, 0f, 0f, w, h, 565f, 185f, 10f, 10f, 0xff000000);

            // Centered AppleTrain wordmark with animated horizontal rails and split-flap letters
            float scale = wordmarkWidth(w, h) / ATLAS_WIDTH;
            pose.identity().translate(w / 2f, h / 2f).scale(scale, -scale).translate(-358.5f, -82f);
            drawLogo(sink, pose, seconds);
        }

        // Spinning wheel + percentage readout
        float alpha = ease((elapsed + 0.24f) / 0.52f) * (1f - ease((-remaining - 0.45f) / 0.75f));
        if (arrival != null || alpha > 0f) {
            float u = clamp(elapsed / SPIN);
            float limit = 0.6f * u + 0.21f * ease(u / 0.3f) + 0.11f * ease((u - 0.34f) / 0.17f)
                    + 0.08f * ease((u - 0.77f) / 0.18f);
            progress = Math.max(progress, Math.min(limit, clamp(targetProgress)));
            int percent = remaining <= 0f ? 100 : Math.min(99, (int) (100f * progress));
            float size = h <= 480f ? 26f : Math.clamp(Math.min(0.032f * w, 0.054f * h), 32f, 70f);
            float y = h <= 480f ? 0.83f : w <= h ? 0.70f : 0.76f;
            float cx = w / 2f - size * 35f / 48f;
            float cy = h * y;
            float angle = wheelAngle(elapsed, remaining);
            float digits = alpha;
            if (arrival != null) {
                // Leave the percentage in place until it disappears, then roll to the selected stop.
                float t = arrival.progress();
                float roll = ease((t - .16f) / .72f);
                cx += (arrival.x() - cx) * roll;
                cy += (arrival.y() - cy) * ease((t - .23f) / .65f);
                size += (arrival.diameter() - size) * roll;
                // End a quarter-turn later with the eight spokes aligned to the static menu icon.
                float spoke = (float) Math.PI / 4;
                angle -= (angle % spoke + 2 * spoke) * roll;
                alpha = 1f;
                digits = 1f - ease(t / .16f);
            }
            pose.identity().translate(cx, h - cy).scale(size / 48f, -size / 48f).translate(-24f, -24f);
            drawLoader(sink, pose, percent, angle, white(alpha), white(digits));
        }
    }

    private void drawLogo(QuadSink sink, Transform2D p, float seconds) {
        float x = clamp(seconds / 1.1f);
        float width = ATLAS_WIDTH * settle(x, 0.7f, 0.02f);
        int tint = white(clamp(x * 4f));
        quad(sink, p, (ATLAS_WIDTH - width) / 2f, 0f, width, 20f, 0f, 0f, ATLAS_WIDTH, 20f, tint);
        quad(sink, p, (ATLAS_WIDTH - width) / 2f, 144f, width, 20f, 0f, 144f, ATLAS_WIDTH, 20f, tint);
        if (seconds >= READY) {
            quad(sink, p, 0f, 20f, ATLAS_WIDTH, 124f, 0f, 20f, ATLAS_WIDTH, 124f, 0xffffffff);
            return;
        }
        float phase = (seconds - 1.3f) / 1.3f;
        for (int i = 0; i < 10; i++) {
            float t = clamp((phase - 0.55f * i / 9f) / 0.45f);
            if (t == 0f) break;
            float left = GLYPH_EDGES[i];
            float span = GLYPH_EDGES[i + 1] - left;
            int side = (i % 2 == 0) ? 1 : -1;
            float hinge = 82f + side * 70f * (settle(t, 0.71f, 0.038f) - 1f);
            if (t >= 0.72f) {
                quad(sink, p, left, hinge - 62f, span, 124f, left, 20f, span, 124f, 0xffffffff);
                continue;
            }
            float face = (float) Math.sin(ease((t - 0.13f) / 0.59f) * Math.PI / 2.0);
            float gap = side * 1.15f * (1f - ease((t - 0.55f) / 0.17f));
            flap(sink, p, left, span, hinge - gap, side == 1, 1f, 0.65f + 0.35f * ease(t / 0.59f));
            flap(sink, p, left, span, hinge + gap, side == -1, face, face * (0.52f + 0.48f * face));
        }
    }

    private void flap(QuadSink sink, Transform2D p, float x, float width, float hinge,
                      boolean top, float scale, float opacity) {
        float height = Math.min(62f * scale, top ? hinge - 13f : 151f - hinge);
        if (height <= 0f) return;
        float srcHeight = height / scale;
        quad(sink, p, x, top ? hinge - height : hinge, width, height,
                x, top ? 82f - srcHeight : 82f, width, srcHeight, white(opacity));
    }

    private static float wheelAngle(float elapsed, float remaining) {
        float ramp = 0.12f * SPIN;
        float t = Math.max(0f, elapsed);
        float brake = Math.max(0f, BRAKE - remaining);
        float travel = t < ramp ? t * t / (2f * ramp) : t - ramp / 2f;
        travel -= brake < BRAKE ? brake * brake / (2f * BRAKE) : brake - BRAKE / 2f;
        return (float) Math.toRadians(travel * 194f);
    }

    private void drawLoader(QuadSink sink, Transform2D p, int pct, float radians, int wheelTint, int tint) {
        wheelPose.set(p).translate(24f, 24f).rotateZ(radians);
        quad(sink, wheelPose, -24f, -24f, 48f, 48f, 0f, 166f, 96f, 96f, wheelTint);
        if ((tint >>> 24) == 0) return;
        int x = pct < 10 ? 48 : pct == 100 ? 68 : 61;
        if (pct == 100) digit(sink, p, 1, x - 14, tint);
        if (pct >= 10) digit(sink, p, pct / 10 % 10, x, tint);
        digit(sink, p, pct % 10, x + 19, tint);
        quad(sink, p, x + 37, 10f, 22f, 28f, 492f, 168f, 44f, 56f, tint);
    }

    private void digit(QuadSink sink, Transform2D p, int digit, int x, int tint) {
        quad(sink, p, x - 2, 10f, 19f, 28f, 112f + digit * 38f, 168f, 38f, 56f, tint);
    }

    private static void quad(QuadSink sink, Transform2D p, float x, float y, float w, float h,
                             float u, float v, float sw, float sh, int argb) {
        float u0 = u / ATLAS_WIDTH;
        float v0 = v / ATLAS_HEIGHT;
        float u1 = (u + sw) / ATLAS_WIDTH;
        float v1 = (v + sh) / ATLAS_HEIGHT;

        float x0 = p.x(x, y),         y0 = p.y(x, y);
        float x1 = p.x(x, y + h),     y1 = p.y(x, y + h);
        float x2 = p.x(x + w, y + h), y2 = p.y(x + w, y + h);
        float x3 = p.x(x + w, y),     y3 = p.y(x + w, y);

        sink.emit(x0, y0, u0, v0,
                  x1, y1, u0, v1,
                  x2, y2, u1, v1,
                  x3, y3, u1, v0,
                  argb);
    }

    private static int white(float alpha) {
        return Math.round(clamp(alpha) * 255f) << 24 | 0xffffff;
    }

    private static float clamp(float t) {
        return Math.clamp(t, 0f, 1f);
    }

    private static float ease(float t) {
        t = clamp(t);
        return t * t * (3f - 2f * t);
    }

    private static float settle(float t, float peak, float extra) {
        if (t >= peak) return 1f + extra * (1f - ease((t - peak) / (1f - peak)));
        float u = t / peak, ratio = peak / (1f - peak);
        float bias = 1f - extra / (1f + extra) * ratio * ratio;
        return (1f + extra) * (ease(u) + 3f * bias * u * u * (1f - u) * (1f - u));
    }

    /** Zero-allocation 2D affine matrix matching JOML's column-major translate/scale/rotateZ semantics. */
    private static final class Transform2D {
        float m00 = 1f, m01 = 0f, tx = 0f;
        float m10 = 0f, m11 = 1f, ty = 0f;

        Transform2D identity() {
            m00 = 1f; m01 = 0f; tx = 0f;
            m10 = 0f; m11 = 1f; ty = 0f;
            return this;
        }

        Transform2D set(Transform2D other) {
            m00 = other.m00; m01 = other.m01; tx = other.tx;
            m10 = other.m10; m11 = other.m11; ty = other.ty;
            return this;
        }

        Transform2D translate(float dx, float dy) {
            tx += m00 * dx + m01 * dy;
            ty += m10 * dx + m11 * dy;
            return this;
        }

        Transform2D scale(float sx, float sy) {
            m00 *= sx; m10 *= sx;
            m01 *= sy; m11 *= sy;
            return this;
        }

        Transform2D rotateZ(float radians) {
            float c = (float) Math.cos(radians);
            float s = (float) Math.sin(radians);
            float nm00 = m00 * c + m01 * s;
            float nm01 = -m00 * s + m01 * c;
            float nm10 = m10 * c + m11 * s;
            float nm11 = -m10 * s + m11 * c;
            m00 = nm00; m01 = nm01;
            m10 = nm10; m11 = nm11;
            return this;
        }

        float x(float px, float py) {
            return m00 * px + m01 * py + tx;
        }

        float y(float px, float py) {
            return m10 * px + m11 * py + ty;
        }
    }
}
