package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.game.Luggage;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/** Relief cut from the active resource pack's item sprite. Local XY is the table, +Z is height. */
final class LuggageModel {
    private record Tile(float x, float y, int color, float height, float left, float front, float right, float back) {}
    private record Strip(float x, float y, float length) {}

    private final List<Tile> tiles = new ArrayList<>();
    private final List<Strip> footprint = new ArrayList<>();
    private final float unit;
    private final boolean glass;
    private float thickness;

    LuggageModel(ItemStack stack, Luggage option) {
        glass = option == Luggage.CHAMPAGNE || option == Luggage.MOJITO;
        var client = Minecraft.getInstance();
        var model = client.getItemRenderer().getModel(stack, client.level, client.player, 0);
        TextureAtlasSprite sprite = model.getParticleIcon(ModelData.EMPTY);
        int w = sprite.contents().width(), h = sprite.contents().height();
        // Bound the mesh size even when a high-resolution resource pack is installed.
        int width = Math.min(w, 32), height = Math.min(h, 32);
        unit = 16f / Math.max(width, height);
        int[][] colors = new int[height][width];
        float[][] profile = new float[height + 2][width + 2];
        int left = width, right = 0, top = height, bottom = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int rgba = sprite.getPixelRGBA(0, (2 * x + 1) * w / (2 * width), (2 * y + 1) * h / (2 * height));
                if ((rgba >>> 24) < 100) continue;
                int rgb = (rgba & 255) << 16 | (rgba & 0xff00) | ((rgba >> 16) & 255);
                colors[y][x] = rgb;
                float depth = relief(option, (x + .5f) * unit, (y + .5f) * unit, rgb);
                profile[y + 1][x + 1] = depth;
                thickness = Math.max(thickness, depth);
                left = Math.min(left, x);
                right = Math.max(right, x + 1);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y + 1);
            }
        }
        float cx = (left + right) * .5f, cy = (top + bottom) * .5f;
        for (int y = top; y < bottom; y++) {
            int start = -1;
            for (int x = left; x <= right; x++) {
                float depth = profile[y + 1][x + 1];
                if (depth == 0) {
                    if (start >= 0) footprint.add(new Strip((start - cx) * unit, (y - cy) * unit, (x - start) * unit));
                    start = -1;
                    continue;
                }
                if (start < 0) start = x;
                tiles.add(new Tile((x - cx) * unit, (y - cy) * unit, colors[y][x], depth,
                        profile[y + 1][x], profile[y + 2][x + 1], profile[y + 1][x + 2], profile[y][x + 1]));
            }
        }
    }

    // The metal clip stands proud of the paper. Glass and wrapped paper have stepped, rounded profiles.
    private static float relief(Luggage item, float x, float y, int rgb) {
        return switch (item) {
            case NOTE -> (rgb & 255) >= (rgb >> 16) && y < 6 ? 2.05f : y > 11 ? .92f : 1.16f;
            case MOJITO -> y < 4 ? 2.6f : y > 12 ? 2.6f : 3.97f - .46f * Math.abs(x - 8);
            case CHAMPAGNE -> y > 12 ? 1.65f : y > 8 ? 1.24f : 3.12f - .46f * Math.abs(x - 8);
            case FIRECRACKER -> y < 5 || (rgb & 255) >= (rgb >> 16) ? 1.1f
                    : Math.max(2.2f, 3.8f - .4f * Math.max(0, Math.abs(x + y - 16.5f) - 1.5f));
            case MEDKIT -> y < 4 ? 1.4f : 3.4f;
        };
    }

    void draw(GuiGraphics g, float x, float y, float size, float turn, float lift, float bank, float pitch, float daylight) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        float scale = size / 16;
        var out = g.bufferSource().getBuffer(RenderType.gui());
        shadow(g, out, turn, scale, lift);
        pose.translate(0, -lift, lift > 0 ? 145 : 89);
        pose.mulPose(Axis.YP.rotation((x - 480) * .0011f));
        pose.mulPose(Axis.XP.rotation(.55f + (247 - y) * .0008f + pitch));
        pose.mulPose(Axis.ZP.rotationDegrees(turn));
        pose.mulPose(Axis.YP.rotation(bank));
        pose.scale(scale, scale, scale);
        pose.translate(0, 0, -thickness * .28f);

        // Direction of the window in the rotating object's coordinates.
        float angle = turn * Mth.DEG_TO_RAD;
        float sunX = -.53f * Mth.cos(angle) - .64f * Mth.sin(angle) - bank;
        float sunY = .53f * Mth.sin(angle) - .64f * Mth.cos(angle) + pitch;
        float light = daylight * Mth.clamp((527 - x + .55f * (y - 245)) / 160, .13f, 1);
        float facing = 1 + .13f * bank - .2f * pitch;
        Matrix4f matrix = pose.last().pose();
        for (Tile tile : tiles) {
            float l = tile.x, r = l + unit, b = tile.y, f = b + unit, z = tile.height;
            float ao = 1 - .15f * Mth.clamp(Math.max(tile.left, tile.back) - z, 0, 1);
            top(out, matrix, tile, facing * ao, light, bank);
            edge(out, matrix, tile, l, b, l, f, tile.left, -sunX, light);
            edge(out, matrix, tile, l, f, r, f, tile.front, sunY, light);
            edge(out, matrix, tile, r, f, r, b, tile.right, sunX, light);
            edge(out, matrix, tile, r, b, l, b, tile.back, -sunY, light);
        }
        pose.popPose();
        // GuiGraphics.flush disables depth testing. These faces need a depth buffer during the roll.
        g.bufferSource().endBatch(RenderType.gui());
    }

    private void top(VertexConsumer out, Matrix4f m, Tile t, float facing, float light, float bank) {
        // Fine, stationary grain in object space. A narrow reflection follows the glass as it rolls.
        int subdivisions = unit == 1 ? 3 : 1;
        float step = unit / subdivisions;
        int seed = (int) ((t.x + 10) * 973 + (t.y + 10) * 331) * 2417;
        for (int i = 0; i < subdivisions; i++) {
            float x = t.x + i * step;
            float glint = glass ? Mth.clamp(1 - 3 * Math.abs(x + 1.4f + bank * 3), 0, 1) : 0;
            for (int j = 0; j < subdivisions; j++) {
                seed = seed * 1664525 + 1013904223;
                float y = t.y + j * step;
                float texture = .964f + (seed >>> 24) * .00030f + glint * .22f;
                int color = shade(t.color, facing, light, texture);
                out.addVertex(m, x, y, t.height).setColor(color);
                out.addVertex(m, x, y + step, t.height).setColor(color);
                out.addVertex(m, x + step, y + step, t.height).setColor(color);
                out.addVertex(m, x + step, y, t.height).setColor(color);
            }
        }
    }

    private void edge(VertexConsumer out, Matrix4f m, Tile t, float x, float y, float x2, float y2,
                             float base, float sun, float light) {
        if (base >= t.height) return;
        float side = .65f + sun * .21f;
        int low = shade(t.color, side, light, .65f);
        int high = shade(t.color, side, light, 1.14f);
        float lip = Math.max(base, t.height - .14f);
        if (glass && lip - base > 1) {
            // Catch the light along the coarse cut-glass sidewall.
            float mid = Mth.lerp(.36f, base, lip);
            int reflection = shade(t.color, side, light, 1.49f);
            wall(out, m, x, y, x2, y2, base, mid, low, high);
            wall(out, m, x, y, x2, y2, mid, mid + .22f, reflection, reflection);
            wall(out, m, x, y, x2, y2, mid + .22f, lip, low, high);
        } else {
            wall(out, m, x, y, x2, y2, base, lip, low, high);
        }
        int highlight = shade(t.color, 1.02f + sun * .24f, light, 1.14f);
        wall(out, m, x, y, x2, y2, lip, t.height, high, highlight);
    }

    private static void wall(VertexConsumer out, Matrix4f m, float x, float y, float x2, float y2,
                             float base, float top, int low, int high) {
        out.addVertex(m, x2, y2, top).setColor(high);
        out.addVertex(m, x, y, top).setColor(high);
        out.addVertex(m, x, y, base).setColor(low);
        out.addVertex(m, x2, y2, base).setColor(low);
    }

    private static int shade(int rgb, float facing, float light, float value) {
        float k = facing * value;
        int r = Math.min(255, (int) ((rgb >> 16) * (.88f + light * .27f) * k));
        int g = Math.min(255, (int) (((rgb >> 8) & 255) * (.88f + light * .17f) * k));
        int b = Math.min(255, (int) ((rgb & 255) * (.92f + light * .015f) * k));
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    private void shadow(GuiGraphics g, VertexConsumer out, float turn, float scale, float lift) {
        // Sample the silhouette along the projected light ray. The penumbra widens as the item rises.
        float distance = thickness * scale * .52f + lift * .47f;
        float radius = 3.1f + lift * .115f;
        int color = (int) (18 / (1 + lift * .043f)) << 24 | 0x240e05;
        for (int i = 0; i < 12; i++) {
            float d = distance * (.08f + (i % 4) * .30f);
            var pose = g.pose();
            pose.pushPose();
            pose.translate(d + radius * Mth.cos(2.4f * i), d + radius * Mth.sin(2.4f * i), 1);
            pose.scale(scale, .86f * scale, 1);
            pose.mulPose(Axis.ZP.rotationDegrees(turn));
            Matrix4f m = pose.last().pose();
            for (Strip s : footprint) {
                out.addVertex(m, s.x, s.y, 0).setColor(color);
                out.addVertex(m, s.x, s.y + unit, 0).setColor(color);
                out.addVertex(m, s.x + s.length, s.y + unit, 0).setColor(color);
                out.addVertex(m, s.x + s.length, s.y, 0).setColor(color);
            }
            pose.popPose();
        }
    }
}
