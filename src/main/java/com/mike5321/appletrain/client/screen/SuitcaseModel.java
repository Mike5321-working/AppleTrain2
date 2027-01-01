package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.screen.SuitcaseMotion.Point;
import com.mike5321.appletrain.client.screen.SuitcaseMotion.Projection;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/** Textured, perspective-projected suitcase. The old atlases supply fixed materials only. */
final class SuitcaseModel {
    private static final ResourceLocation LID = Carriage.texture("lid");
    private static final ResourceLocation CARRY = Carriage.texture("carry");
    private final BufferBuilder buffer;
    private final Matrix4f pose;
    private final int cellWidth, cellHeight, rows;

    private SuitcaseModel(GuiGraphics g, ResourceLocation texture, int width, int height, int rows) {
        cellWidth = width;
        cellHeight = height;
        this.rows = rows;
        pose = g.pose().last().pose();
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, texture);
        buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
    }

    static void lid(GuiGraphics g, float ms) {
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(534, 55, 0);
            pose.scale(.5f, .5f, 1);
            var model = new SuitcaseModel(g, LID, 640, 660, 4);
            float angle = SuitcaseMotion.hinge(ms);
            model.shell(angle, false, 0);
            model.clasp(ms, SuitcaseMotion.LEFT_LOCK, 108, 560, 61);
            model.clasp(ms, SuitcaseMotion.RIGHT_LOCK, 439, 589, 70);
            model.hardware(232, 595, 140, 51, 0);
            BufferUploader.drawWithShader(model.buffer.buildOrThrow());
        } finally {
            RenderSystem.disableBlend();
            pose.popPose();
        }
    }

    static void carry(GuiGraphics g, float grip, float tilt, float light) {
        var pose = g.pose();
        pose.pushPose();
        try {
            // Same camera and hinge coordinates at the handoff to the moving camera.
            pose.scale(.5f, .5f, 1);
            pose.translate(-307, -461.6f, 0);
            var model = new SuitcaseModel(g, CARRY, 528, 360, 6);
            RenderSystem.setShaderColor(light, light + .04f, light + .12f, 1);
            model.shell(88 * tilt, true, grip);
            BufferUploader.drawWithShader(model.buffer.buildOrThrow());
        } finally {
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
            pose.popPose();
        }
    }

    // x runs along the hinge, y towards the latches, z up. The desk already includes the tray.
    private void shell(float angle, boolean carrying, float grip) {
        Projection p = new Projection(angle, carrying);
        float base = carrying ? -47 : 0;
        Point a = p.project(-120, 0, 35), b = p.project(120, 0, 35);
        Point c = p.project(120, 143, 35), d = p.project(-120, 143, 35);
        Point e = p.project(-120, 0, base), f = p.project(120, 0, base);
        Point h = p.project(-120, 143, base), g = p.project(120, 143, base);

        // Narrow leather end panels, then the lining or underside, outer lid and front edge.
        int leather = carrying ? 26 : 9;
        int u = carrying ? 213 : 275, v = carrying ? 121 : 279;
        face(a, d, h, e, leather, u, v, u + 72, v + 6, u + 72, v + 21, u, v + 15, 0xff986f5c);
        face(c, b, f, g, leather, u, v, u + 72, v + 6, u + 72, v + 21, u, v + 15, 0xff986f5c);
        if (carrying) {
            face(h, g, f, e, 35, 75, 152, 450, 223, 412, 287, 95, 227, 0xffffffff);
            face(a, b, c, d, 0, 94, 52, 455, 81, 471, 264, 83, 231, 0xffffffff);
            front(p, d, c, g, h, grip);
        } else {
            face(h, g, f, e, 0, 99, 66, 591, 104, 544, 358, 76, 321, 0xffffffff);
            face(a, b, c, d, 21, 80, 291, 562, 330, 582, 572, 66, 531, 0xffffffff);
            int shade = (int) (130 + 125 * SuitcaseMotion.smooth(angle / 60));
            face(d, c, g, h, 9, 95, 254, 639, 297, 631, 368, 76, 323, 0xff000000 | shade * 0x010101);
        }
    }

    private void front(Projection p, Point left, Point right, Point lowerRight, Point lowerLeft, float grip) {
        // Sample either side of the baked handle separately, leaving room for the moving grip.
        Point a = p.project(-38, 143, 35), b = p.project(38, 143, 35);
        Point c = p.project(38, 143, -47), d = p.project(-38, 143, -47);
        face(left, a, d, lowerLeft, 26, 90, 94, 220, 114, 203, 224, 73, 203, 0xffffffff);
        face(b, right, lowerRight, c, 26, 339, 133, 468, 152, 450, 264, 322, 243, 0xffffffff);
        Point seamLeft = p.project(-38, 143, -5), seamRight = p.project(38, 143, -5);
        face(a, b, seamRight, seamLeft, 26, 220, 114, 339, 133, 331, 187, 212, 167, 0xffffffff);
        face(seamLeft, seamRight, c, d, 26, 207, 204, 325, 222, 322, 243, 203, 224, 0xffffffff);

        // Swing the grip on rigid links attached to the two brass pins.
        double swing = Math.toRadians(-30 + 72 * grip);
        float y = 143 + 23 * (float) Math.cos(swing), z = -19 + 23 * (float) Math.sin(swing);
        for (int x = -28; x <= 28; x += 56) {
            // Both sides of the brass links are visible in succession as the handle swings up.
            Point leftPin = p.project(x - 4, 143, -19), rightPin = p.project(x + 4, 143, -19);
            face(leftPin, rightPin, p.project(x + 4, 143, -27), p.project(x - 4, 143, -27),
                    0, 213, 274, 225, 275, 223, 293, 211, 292, 0xffcead86);
            Point leftEnd = p.project(x - 4, y, z), rightEnd = p.project(x + 4, y, z);
            face(leftPin, rightPin, rightEnd, leftEnd, 0, 213, 274, 225, 275, 223, 293, 211, 292, 0xffffffff);
            face(leftEnd, rightEnd, rightPin, leftPin, 0, 211, 292, 223, 293, 225, 275, 213, 274, 0xffd9bd96);
        }
        Point gripLeft = p.project(-33, y, z), gripRight = p.project(33, y, z);
        face(p.project(-33, y - 6, z), p.project(33, y - 6, z), gripRight, gripLeft,
                0, 212, 296, 309, 304, 309, 315, 211, 307, 0xffffffff);
        face(gripLeft, gripRight, p.project(33, y, z - 7), p.project(-33, y, z - 7),
                0, 212, 296, 309, 304, 309, 315, 211, 307, 0xff997f70);
    }

    private void clasp(float ms, int lock, int x, int y, int width) {
        float snap = SuitcaseMotion.smooth((ms - lock + 44) / 55);
        float rebound = SuitcaseMotion.smooth(1 - Math.abs(ms - lock - 30) / 30);
        hardware(x, y, width, 54, -13 * snap - 2 * rebound);
    }

    private void hardware(int x, int y, int w, int h, float dy) {
        face(new Point(x, y + dy), new Point(x + w, y + dy), new Point(x + w, y + h + dy), new Point(x, y + h + dy),
                0, x, y, x + w, y, x + w, y + h, x, y + h, 0xffffffff);
    }

    // Clockwise corners with pixel UVs in a fixed atlas cell. Cull after perspective division.
    private void face(Point a, Point b, Point c, Point d, int cell,
                      int ax, int ay, int bx, int by, int cx, int cy, int dx, int dy, int color) {
        if ((b.x() - a.x()) * (d.y() - a.y()) <= (b.y() - a.y()) * (d.x() - a.x())) return;
        vertex(a, cell, ax, ay, color);
        vertex(d, cell, dx, dy, color);
        vertex(c, cell, cx, cy, color);
        vertex(b, cell, bx, by, color);
    }

    private void vertex(Point point, int cell, int x, int y, int color) {
        float u = (cell % 6 + (float) x / cellWidth) / 6;
        float v = (cell / 6 + (float) y / cellHeight) / rows;
        buffer.addVertex(pose, point.x(), point.y(), 0).setUv(u, v).setColor(color);
    }
}
