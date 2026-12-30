package com.mike5321.appletrain.client.train;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.Util;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** Block diagrams in GUI coordinates, independent of the size of the game framebuffer. */
final class CreatorArt {
    private CreatorArt() {}
    private static final String[] STEPS = {"草稿", "车厢", "编组", "窗景", "检查", "试车", "发布", "场地", "开局"};
    private static final int BLUE = 0xff73c6ef, WOOD = 0xffad7952, GREEN = 0xff99ce51;

    static void progress(ControlPanel p, GuiGraphics g, int current) {
        int y = p.y;
        for (int i = 0; i < STEPS.length; i++) {
            int left = p.x + p.w * i / STEPS.length;
            int right = p.x + p.w * (i + 1) / STEPS.length;
            int colour = i + 1 < current ? MINT : i + 1 == current ? GOLD : DIM;
            g.fill(left, y + 2, right - 2, y + 5, i + 1 <= current ? colour : HOVER);
            if (i + 1 == current) g.fill(left, y + 5, right - 2, y + 19, TILE);
            p.put(g, STEPS[i], (left + right) / 2 - 10, y + 8, right - left, colour);
        }
        p.y += 22;
    }

    static void car(ControlPanel p, GuiGraphics g) {
        int unit = Math.min(9, (p.w - 122) / 18);
        int a = p.x + 9, b = p.y + 6, end = a + unit * 16, floor = b + 4 * unit;
        g.fill(p.x, p.y, p.x + p.w, b + 7 * unit + 6, INK);
        g.fill(a, b, end, b + unit, HOVER);
        g.fill(a, b + unit, end, floor, TILE);
        for (int i = 0; i < 16; i++) {
            int x = a + i * unit;
            if (i % 4 != 0 && i != 15) g.fill(x, b + 2 * unit, x + unit - 1, b + 3 * unit, 0xff53869c);
            g.fill(x, floor, x + unit - 1, floor + unit, WOOD);
            if (i == 2 || i == 3 || i == 12 || i == 13) g.fill(x, floor + unit, x + unit, floor + 3 * unit, HOVER);
        }
        for (int edge : new int[]{a, end - unit}) {
            g.fill(edge, b + unit, edge + unit, floor - unit * 2, DIM);
            g.fill(edge, floor - unit * 2, edge + unit, floor, MINT);
        }
        g.fill(a + 5 * unit, floor - 2 * unit, a + 6 * unit, floor, BLUE);
        g.fill(a + 9 * unit, floor, a + 10 * unit, floor + unit, GOLD);
        g.fill(a + 9 * unit, floor - unit * 2, a + 10 * unit, floor - unit - 1, GREEN);
        g.fill(a + 9 * unit + 1, floor - unit, a + 10 * unit - 1, floor, GREEN);
        int text = end + 10;
        p.put(g, "浅绿  两端贯通口", text, b, p.x + p.w - text, MINT);
        p.put(g, "蓝色  侧门", text, b + 13, p.x + p.w - text, BLUE);
        p.put(g, "绿色  玩家出生点", text, b + 26, p.x + p.w - text, GREEN);
        p.put(g, "金色  地板基准", text, b + 39, p.x + p.w - text, GOLD);
        p.y = b + 7 * unit + 7;
    }

    static void scenery(ControlPanel p, GuiGraphics g, boolean animate) {
        int a = p.x, b = p.y, mid = a + 80;
        g.fill(a, b, a + p.w, b + 69, INK);
        // Cross section of a 25-wide straight with a 9 x 7 clearance.
        g.fill(mid - 27, b + 10, mid + 27, b + 52, RED);
        g.fill(mid - 25, b + 12, mid + 25, b + 50, TILE);
        g.fill(mid - 17, b + 34, mid + 17, b + 36, GOLD);
        p.put(g, "9 × 7", mid - 14, b + 20, 42, TEXT);
        g.fill(mid - 75, b + 57, mid + 75, b + 63, WOOD);
        for (int x : new int[]{mid - 55, mid + 55}) {
            g.fill(x - 2, b + 25, x + 3, b + 57, WOOD);
            g.fill(x - 10, b + 15, x + 11, b + 34, GREEN);
        }
        int left = a + 165, width = p.w - 172;
        p.put(g, "窗外景物向东经过 →", left, b + 5, width, BLUE);
        g.fill(left, b + 18, left + width, b + 56, 0xff224650);
        int shift = animate ? (int)(Util.getMillis() / 40 % 68) : 23;
        for (int x = left + shift; x < left + width; x += 68) {
            g.fill(x, b + 32, Math.min(left + width, x + 3), b + 56, WOOD);
            g.fill(x, b + 26, Math.min(left + width, x + 10), b + 33, GOLD);
        }
        for (int x = left; x < left + width; x += 48) g.fill(x, b + 18, x + 3, b + 56, INK);
        g.fill(left, b + 56, left + width, b + 60, DIM);
        p.y += 72;
    }
}
