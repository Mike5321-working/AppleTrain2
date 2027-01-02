package com.mike5321.appletrain.client.screen;

import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/** Millisecond timeline for the left-sliding player interaction panel, matching {@link BagMotion}. */
final class InteractionMotion {
    private final long opened;
    private long closing = -1;
    private long pageAt;
    private long changeAt;
    private long feedbackAt = -1;
    private long lastFrame = -1;
    private final TitleWheel wheel = new TitleWheel();

    int selected;
    int previous = -1;
    @Nullable Component feedback;

    InteractionMotion(long now, int initialSelection) {
        this.opened = now;
        this.pageAt = now;
        this.selected = initialSelection;
        this.changeAt = now;
        this.wheel.snap(initialSelection);
    }

    boolean closing() {
        return closing >= 0;
    }

    void close(long now) {
        if (!closing()) {
            closing = now;
        }
    }

    boolean finished(long now) {
        return closing() && now - closing >= 280;
    }

    private static float bezier(float t, float a, float b) {
        float v = 1 - t;
        return 3 * v * v * t * a + 3 * v * t * t * b + t * t * t;
    }

    // Invert the horizontal axis first, matching BagMotion's cubic-bezier(0.18, 0.77, 0.21, 1).
    static float glide(float x) {
        if (x <= 0 || x >= 1) return Mth.clamp(x, 0, 1);
        float lo = 0, hi = 1;
        for (int i = 0; i < 10; i++) {
            float mid = (lo + hi) / 2;
            if (bezier(mid, .18f, .21f) < x) lo = mid;
            else hi = mid;
        }
        return bezier((lo + hi) / 2, .77f, 1);
    }

    static float smooth(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    float enter(long now, int delay, int duration) {
        return glide(((closing() ? closing : now) - opened - delay) / (float) duration);
    }

    float pageEnter(long now, int delay, int duration) {
        return glide(((closing() ? closing : now) - pageAt - delay) / (float) duration);
    }

    float fade(long now, int duration) {
        return closing() ? 1 - smooth((now - closing) / (float) duration) : 1;
    }

    float focus(long now) {
        return enter(now, 0, 340) * fade(now, 240);
    }

    float slideOut(long now) {
        return closing() ? smooth((now - closing) / 240f) : 0;
    }

    void switchPage(long now, int initialSelection) {
        if (closing()) {
            return;
        }
        pageAt = now;
        previous = -1;
        selected = Math.max(0, initialSelection);
        changeAt = now;
        feedback = null;
        feedbackAt = -1;
        wheel.snap(selected);
    }

    void clampSelection(int count) {
        if (count <= 0) {
            selected = 0;
            previous = -1;
            wheel.snap(0);
            return;
        }
        if (selected >= count) {
            selected = count - 1;
            wheel.snap(selected);
        }
        if (previous >= count) {
            previous = -1;
        }
    }

    void snapSelection(int index) {
        selected = Math.max(0, index);
        previous = -1;
        wheel.snap(selected);
    }

    void select(long now, int index) {
        if (closing() || index < 0 || index == selected) {
            return;
        }
        previous = selected;
        selected = index;
        changeAt = now;
        feedback = null;
        feedbackAt = -1;
    }

    void showFeedback(long now, Component message) {
        if (closing()) {
            return;
        }
        feedback = message;
        feedbackAt = now;
    }

    void clearFeedback() {
        feedback = null;
        feedbackAt = -1;
    }

    void advanceWheel(long now, boolean animate) {
        double seconds = lastFrame < 0 ? 0 : Math.clamp(now - lastFrame, 0, 150) / 1000.0;
        lastFrame = now;
        wheel.advance(selected, seconds, animate);
    }

    float wheelSlot() {
        return wheel.slot();
    }

    float wheelAngle() {
        return wheel.angle();
    }

    float incoming(long now) {
        if (feedback != null && feedbackAt >= 0) {
            return glide((now - feedbackAt) / 200f);
        }
        return previous < 0 ? pageEnter(now, 0, 220) : glide((now - changeAt - 50) / 180f);
    }

    float outgoing(long now) {
        if (feedback != null && feedbackAt >= 0) {
            return 0;
        }
        return previous < 0 ? 0 : 1 - smooth((now - changeAt) / 115f);
    }

    float highlight(long now, int index) {
        if (index == selected) {
            return glide((now - changeAt) / 200f);
        }
        if (index == previous) {
            return 1 - smooth((now - changeAt) / 150f);
        }
        return 0;
    }

    float feedbackPulse(long now) {
        if (feedback == null || feedbackAt < 0) {
            return 0;
        }
        return 1 - smooth((now - feedbackAt) / 260f);
    }
}
