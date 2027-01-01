package com.mike5321.appletrain.client.screen;

import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/** Millisecond timeline. The lift belongs to the panel, not to the highlighted item. */
final class BagMotion {
    private final long opened;
    private long closing = -1;
    private long liftStart, leaveAt, changeAt, selectedAt, pageSwitchAt;
    private int selection = -1;
    private int activePage;
    private float from;
    private boolean raised;
    int slot = -1, oldSlot = -1;
    ItemStack current = ItemStack.EMPTY, previous = ItemStack.EMPTY;

    BagMotion(long now) {
        opened = now;
        pageSwitchAt = now;
    }

    void switchPage(long now, int page) {
        if (activePage == page) return;
        activePage = page;
        pageSwitchAt = now;
        if (page != 0) {
            raised = false;
            from = 0;
            slot = oldSlot = -1;
            current = previous = ItemStack.EMPTY;
        }
    }

    float pageEnter(long now) {
        return glide(((closing() ? closing : now) - pageSwitchAt) / 260f);
    }

    boolean closing() { return closing >= 0; }
    void close(long now) { if (!closing()) closing = now; }
    boolean finished(long now) { return closing() && now - closing >= 320; }

    private static float bezier(float t, float a, float b) {
        float v = 1 - t;
        return 3 * v * v * t * a + 3 * v * t * t * b + t * t * t;
    }

    // Invert the horizontal axis first, as in CSS cubic-bezier().
    private static float glide(float x) {
        if (x <= 0 || x >= 1) return Mth.clamp(x, 0, 1);
        float lo = 0, hi = 1;
        for (int i = 0; i < 10; i++) {
            float mid = (lo + hi) / 2;
            if (bezier(mid, .18f, .21f) < x) lo = mid;
            else hi = mid;
        }
        return bezier((lo + hi) / 2, .77f, 1);
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    float enter(long now, int delay, int duration) {
        return glide(((closing() ? closing : now) - opened - delay) / (float)duration);
    }

    float fade(long now, int duration) {
        return closing() ? 1 - smooth((now - closing) / (float)duration) : 1;
    }

    float focus(long now) { return enter(now, 0, 340) * fade(now, 260); }

    float lift(long now) {
        float t = (now - liftStart) / 365f;
        return Mth.lerp(raised ? glide(t) : smooth(t), from, raised ? 1 : 0);
    }

    void hover(long now, int index, ItemStack item) {
        if (closing()) return;
        boolean show = !item.isEmpty();
        if (show) leaveAt = now + 75;
        if (!show && now < leaveAt) return;
        if (raised != show) {
            from = lift(now);
            raised = show;
            liftStart = now;
        }
        if (!show) {
            if (lift(now) == 0) {
                slot = -1;
                current = previous = ItemStack.EMPTY;
            }
            return;
        }
        if (index == slot && ItemStack.matches(current, item)) return;
        previous = current;
        oldSlot = slot;
        current = item.copy();
        slot = index;
        changeAt = now;
    }

    float detail(long now) {
        return raised ? smooth((now - liftStart - 85) / 210f) : 1 - smooth((now - liftStart) / 145f);
    }

    float incoming(long now) {
        return previous.isEmpty() ? 1 : glide((now - changeAt - 60) / 175f);
    }

    float outgoing(long now) {
        return previous.isEmpty() ? 0 : 1 - smooth((now - changeAt) / 110f);
    }

    float highlight(long now, int index) {
        if (index != slot) return 0;
        return raised ? glide((now - changeAt) / 180f) : 1 - smooth((now - liftStart) / 160f);
    }

    float turn(long now, int index) {
        if (selection != index) {
            selection = index;
            selectedAt = now;
        }
        return -65 * (1 - glide((now - selectedAt) / 310f));
    }
}
