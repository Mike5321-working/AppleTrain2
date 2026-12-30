package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.game.Luggage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/** Each item keeps its own flight so rapid clicks and rearrangements do not teleport other items. */
final class DeskItem {
    record Pose(float x, float y, float size, float turn) {
        Pose mix(Pose target, float f) {
            return new Pose(Mth.lerp(f, x, target.x), Mth.lerp(f, y, target.y),
                    Mth.lerp(f, size, target.size), Mth.lerp(f, turn, target.turn));
        }
    }

    final Luggage option;
    final ItemStack stack;
    private final Pose home;
    private final LuggageModel model;
    private Pose from;
    private Pose to;
    private long start;
    private int flight;
    private boolean landing;

    DeskItem(Luggage option, int mask, boolean scattered) {
        this.option = option;
        stack = option.stack();
        model = new LuggageModel(stack, option);
        home = switch (option) {
            case NOTE -> new Pose(218, 174, 118, -16);
            case MOJITO -> new Pose(388, 174, 146, 22);
            case CHAMPAGNE -> new Pose(204, 336, 152, -30);
            case FIRECRACKER -> new Pose(360, 336, 138, 11);
            case MEDKIT -> new Pose(486, 256, 132, -8);
        };
        from = to = target(mask, scattered);
    }

    private Pose target(int mask, boolean scattered) {
        if (!option.in(mask)) return home;
        int i = Integer.bitCount(mask & (option.bit() - 1));
        if (scattered) return switch (i) {
            case 0 -> new Pose(500, 163, 77, -42);
            case 1 -> new Pose(489, 250, 72, 64);
            default -> new Pose(506, 345, 69, 23);
        };
        int count = Integer.bitCount(mask);
        float offset = (i - (count - 1) / 2f) * (count == 2 ? 96 : 69);
        return new Pose(690 + offset, 289 + offset * .067f, count == 3 ? 72 : 90, 4);
    }

    void arrange(int mask, long now, boolean moved, Pose held) {
        Pose next = target(mask, false);
        if (!moved && next.equals(to)) return;
        from = held != null ? held : position(now);
        to = next;
        // Keep a flying item's original contact time when another selection changes its slot.
        int remaining = (int) (start + flight - now);
        flight = moved ? (held != null ? 220 : 425) : landing ? Math.max(50, remaining) : 160;
        start = now;
        landing = moved || landing;
    }

    boolean contact(long now) {
        if (!landing || now < start + flight) return false;
        landing = false;
        return true;
    }

    boolean airborne() {
        return landing;
    }

    Pose position(long now) {
        if (flight == 0) return to;
        float t = (now - start) / (float) flight;
        return t >= 1 ? to : from.mix(to, t * t * (3 - 2 * t));
    }

    boolean hit(float x, float y) {
        return !landing && Math.abs(x - to.x) <= to.size * .45f && Math.abs(y - to.y) <= to.size * .45f;
    }

    void draw(GuiGraphics g, long now, boolean hover, Pose held, float daylight) {
        Pose p = held != null ? held : position(now);
        float t = flight == 0 ? 2 : (now - start) / (float) flight;
        float arc = t < 1 && landing ? 4 * t * (1 - t) : 0;
        float bounce = t > 1 && t < 1.24f ? (float) Math.sin((t - 1) * Math.PI / .24) : 0;
        float lift = held != null ? 18 : hover ? 6 : (flight > 300 ? 82 : 32) * arc + 5 * bounce;
        float size = p.size * (1 + arc * .17f + (hover ? .065f : 0));
        float bank = held != null ? -.22f : -.31f * arc + .08f * bounce;
        float pitch = held != null ? .12f : .22f * arc - .055f * bounce;
        model.draw(g, p.x, p.y, size, p.turn + arc * 19, lift, bank, pitch, daylight);
    }
}
