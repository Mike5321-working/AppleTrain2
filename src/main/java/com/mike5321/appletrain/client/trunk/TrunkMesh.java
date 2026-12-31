package com.mike5321.appletrain.client.trunk;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mike5321.appletrain.AppleTrainMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;

/** Independent local-space cuboids and printed faces. The exact same transforms drive picking and drawing. */
final class TrunkMesh {
    // Column-major 3x4 affine transform of a unit cube (or the XY decal plane).
    private record Element(int color, String texture, boolean flat, float[] matrix) {}
    private record Vertex(Vector3f p, int color, float u, float v, Vector3f normal) {}
    private static final int[][] FACES = {
            {2, 3, 1, 0}, {7, 6, 4, 5}, {6, 2, 0, 4}, {3, 7, 5, 1}, {6, 7, 3, 2}, {0, 1, 5, 4}
    };
    private final Map<RenderType, List<Vertex>> batches = new LinkedHashMap<>();
    private final List<Matrix4f> bounds = new ArrayList<>();

    static Map<String, TrunkMesh> load() {
        try (var reader = Minecraft.getInstance().getResourceManager()
                .getResourceOrThrow(AppleTrainMod.id("trunk_geometry.json")).openAsReader()) {
            Map<String, List<Element>> geometry = new Gson().fromJson(reader, new TypeToken<Map<String, List<Element>>>() {});
            Map<String, TrunkMesh> parts = new HashMap<>();
            geometry.forEach((name, list) -> {
                var part = new TrunkMesh();
                list.forEach(part::bake);
                parts.put(name, part);
            });
            return parts;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private void bake(Element element) {
        float[] m = element.matrix;
        Matrix4f transform = new Matrix4f(m[0], m[1], m[2], 0, m[3], m[4], m[5], 0,
                m[6], m[7], m[8], 0, m[9], m[10], m[11], 1);
        RenderType material = RenderType.entityCutoutNoCull(AppleTrainMod.id("textures/" + element.texture + ".png"));
        var vertices = batches.computeIfAbsent(material, key -> new ArrayList<>());
        if (!element.flat) bounds.add(new Matrix4f(transform).invertAffine());
        Vector3f[] points = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            points[i] = transform.transformPosition(new Vector3f((i & 1) - .5f, ((i >> 1) & 1) - .5f,
                    element.flat ? 0 : ((i >> 2) & 1) - .5f));
        }
        for (int[] face : FACES) {
            Vector3f right = points[face[1]].sub(points[face[0]], new Vector3f());
            Vector3f up = points[face[0]].sub(points[face[3]], new Vector3f());
            Vector3f normal = right.cross(up).normalize();
            if (!element.flat) normal.negate();
            for (int i = 0; i < 4; i++) vertices.add(new Vertex(points[face[i]], 0xff000000 | element.color,
                    i == 0 || i == 3 ? 0 : 1, i < 2 ? 0 : 1, normal));
            if (element.flat) break;
        }
    }

    void render(PoseStack pose, MultiBufferSource source, int light) {
        var matrix = pose.last();
        for (var batch : batches.entrySet()) {
            VertexConsumer buffer = source.getBuffer(batch.getKey());
            for (Vertex v : batch.getValue()) {
                buffer.addVertex(matrix, v.p.x, v.p.y, v.p.z).setColor(v.color)
                        .setUv(v.u, v.v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                        .setNormal(matrix, v.normal.x, v.normal.y, v.normal.z);
            }
        }
    }

    float intersect(Vector3f start, Vector3f ray) {
        float distance = Float.POSITIVE_INFINITY;
        Vector3f p = new Vector3f(), d = new Vector3f();
        Vector2f nearFar = new Vector2f();
        for (Matrix4f inverse : bounds) {
            inverse.transformPosition(start, p);
            inverse.transformDirection(ray, d);
            if (Intersectionf.intersectRayAab(p.x, p.y, p.z, d.x, d.y, d.z, -.5f, -.5f, -.5f,
                    .5f, .5f, .5f, nearFar)) distance = java.lang.Math.min(nearFar.x, distance);
        }
        return distance;
    }
}
