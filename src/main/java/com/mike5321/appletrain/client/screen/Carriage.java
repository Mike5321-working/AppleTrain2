package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/** Fixed-camera layers exported from the carriage scene. Frame coordinates are in a 960 x 495 viewport. */
final class Carriage {
    private static final ResourceLocation DESK = texture("desk");
    private static final ResourceLocation TUNNEL = texture("tunnel");
    private static final ResourceLocation RAIL = texture("rail");
    private static final ResourceLocation LID = texture("lid");
    private static final ResourceLocation[] MAIL = {texture("mail_0"), texture("mail_1"), texture("mail_2"), texture("mail_3")};
    private static final ResourceLocation LETTER = texture("letter");

    private Carriage() {}

    static ResourceLocation texture(String name) {
        return AppleTrainMod.id("textures/gui/boarding/" + name + ".png");
    }

    static void frame(GuiGraphics g, ResourceLocation atlas, int x, int y, int w, int h, int cols, int rows, int index) {
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(atlas, x, y, (index % cols) * w, (index / cols) * h, w, h, cols * w, rows * h);
        RenderSystem.disableBlend();
    }

    static void desk(GuiGraphics g, ResourceLocation ending, float age, float night) {
        frame(g, ending == null ? DESK : ending, 0, 0, 960, 495, 1, 1, 0);
        if (ending != null) return;
        int rail = (int) (age / 50) % 32;
        frame(g, RAIL, 128, 12, 704, 68, 2, 16, rail);
        if (night > 0) {
            RenderSystem.setShaderColor(1, 1, 1, night);
            frame(g, TUNNEL, 0, 0, 960, 495, 1, 1, 0);
            RenderSystem.setShaderColor(1, 1, 1, 1);
        }
    }

    static void lid(GuiGraphics g, float ms) {
        frame(g, LID, 534, 55, 320, 330, 6, 4, Mth.clamp(Math.round(ms / 50), 0, 21));
    }

    static void mail(GuiGraphics g, int ms) {
        float lifted = Mth.clamp((ms - 315) / 265f, 0, 1);
        if (lifted > 0) g.fill(0, 0, 960, 495, ((int) (170 * lifted) << 24) | 0x100906);
        int index = Math.max(0, ms / 50);
        if (index >= 48) frame(g, LETTER, 160, 0, 640, 495, 1, 1, 0);
        else frame(g, MAIL[index / 12], 160, 0, 640, 495, 3, 4, index % 12);
    }

    // Vertex gradients keep penumbras and reflections soft even with nearest-neighbour GUI textures.
    private static void glow(VertexConsumer out, Matrix4f matrix, float x, float y,
                             float width, float height, int rgba) {
        float ax = x + width, ay = y;
        for (int i = 1; i <= 24; i++) {
            float angle = i * Mth.TWO_PI / 24;
            float bx = x + width * Mth.cos(angle), by = y - height * Mth.sin(angle);
            out.addVertex(matrix, x, y, 0).setColor(rgba);
            out.addVertex(matrix, ax, ay, 0).setColor(rgba & 0xffffff);
            out.addVertex(matrix, bx, by, 0).setColor(rgba & 0xffffff);
            out.addVertex(matrix, x, y, 0).setColor(rgba);
            ax = bx;
            ay = by;
        }
    }

    static void caseShadow(GuiGraphics g, float x, float y, float lift) {
        var out = g.bufferSource().getBuffer(RenderType.gui());
        var m = g.pose().last().pose();
        glow(out, m, x, y, 200 + 24 * lift, 108 + 24 * lift, (int) (206 - 168 * lift) << 24 | 0x100b09);
        glow(out, m, x, y, 164, 82, (int) (165 * (1 - lift)) << 24 | 0x0c0805);
    }

    static void daylight(GuiGraphics g, float age, float strength) {
        if (strength <= 0) return;
        var out = g.bufferSource().getBuffer(RenderType.gui());
        var m = g.pose().last().pose();
        // Soft shade crosses the whole table, including the suitcase and the moving items.
        float shade = (age % 2583) * .75f - 515;
        int opacity = (int) (44 * strength) << 24 | 0x140f19;
        for (int i = 0; i < 2; i++) {
            float x = shade + (i - 1) * 142;
            int left = i == 0 ? 0x140f19 : opacity, right = i == 0 ? opacity : 0x140f19;
            out.addVertex(m, x, 82, 0).setColor(left);
            out.addVertex(m, x + 226, 467, 0).setColor(left);
            out.addVertex(m, x + 368, 467, 0).setColor(right);
            out.addVertex(m, x + 142, 82, 0).setColor(right);
        }
        glow(out, m, 200, 118, 200, 105, (int) (36 * strength) << 24 | 0xffd188);
        glow(out, m, 340, 344, 173, 113, (int) (22 * strength) << 24 | 0xffbf68);
        for (int i = 0; i < 46; i++) {
            float t = age * .00083f + i * 3.36f;
            float y = 77 + (i * 83 % 318) + 9 * Mth.cos(t * .75f);
            float x = 66 + .57f * y + (i * 71 % 237) + 13 * Mth.sin(t * .58f);
            int a = (int) (strength * (52 + 47 * Mth.sin(t)));
            float size = i % 5 == 0 ? 1.65f : .87f;
            int color = a << 24 | 0xffedbb;
            out.addVertex(m, x, y, 0).setColor(color);
            out.addVertex(m, x, y + size, 0).setColor(color);
            out.addVertex(m, x + size, y + size, 0).setColor(color);
            out.addVertex(m, x + size, y, 0).setColor(color);
        }
    }

    static void lamps(GuiGraphics g, int energy, float intro, boolean warning) {
        for (int i = 0; i < 3; i++) {
            float pulse = intro - 1950 - i * 110;
            if (!warning && i >= energy && (pulse < 0 || pulse >= 335)) continue;
            int x = 442 + 38 * i;
            var out = g.bufferSource().getBuffer(RenderType.gui());
            var m = g.pose().last().pose();
            glow(out, m, x, 422, 54, 48, warning ? 0x81ff4213 : 0x73d6ff77);
            glow(out, m, x, 422, 28, 27, warning ? 0xcaff631d : 0xc9e4ff91);
            g.fillGradient(x - 10, 412, x + 10, 432, warning ? 0xffffd287 : 0xffffffff,
                    warning ? 0xffff7040 : 0xffe6ffad);
        }
    }
}
