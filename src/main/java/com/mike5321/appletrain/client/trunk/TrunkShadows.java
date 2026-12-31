package com.mike5321.appletrain.client.trunk;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.world.TrunkPiece;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/** Small soft contact shadows on the lining. They follow each loose piece as its elevation changes. */
final class TrunkShadows {
    private static final RenderType SHADOW = RenderType.entityTranslucent(AppleTrainMod.id("textures/entity/trunk/plain.png"));

    static void draw(TrunkScene scene, PoseStack pose, MultiBufferSource buffers, int light) {
        VertexConsumer buffer = buffers.getBuffer(SHADOW);
        for (var prop : scene.props) {
            if (!prop.sample() || prop.x < 0 || prop.x > 1120 || prop.z < 0 || prop.z > 580) continue;
            var piece = TrunkPiece.ALL.get(prop.index);
            float offset = 5 + .12f * piece.height + prop.y * .095f;
            float blur = 18 + prop.y * .22f;
            int opacity = Mth.clamp((int)(132 - prop.y * .31f), 18, 132);
            pose.pushPose();
            pose.translate((prop.x + offset - 560) / 600, TrunkScene.FLOOR + .0007f, (prop.z + offset - 290) / 600);
            pose.mulPose(Axis.YN.rotation(prop.angle));
            pose.scale(1 / 600f, 1 / 600f, 1 / 600f);
            switch (piece) {
                case CROWBAR -> {
                    patch(pose.last(), buffer, light, -9, 12, 436, 36, blur, opacity);
                    patch(pose.last(), buffer, light, 211, -28, 37, 82, blur, opacity);
                }
                case KEY -> {
                    patch(pose.last(), buffer, light, -63, 0, 74, 72, blur, opacity);
                    patch(pose.last(), buffer, light, 40, 5, 158, 25, blur, opacity);
                }
                default -> patch(pose.last(), buffer, light, 0, 0, piece.width, piece.depth, blur, opacity);
            }
            pose.popPose();
        }
    }

    private static void patch(PoseStack.Pose pose, VertexConsumer buffer, int light, float x, float z,
                              float w, float d, float blur, int opacity) {
        float[] xs = {x - w/2 - blur, x - w*.42f, x + w*.42f, x + w/2 + blur};
        float[] zs = {z - d/2 - blur, z - d*.42f, z + d*.42f, z + d/2 + blur};
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            for (int k = 0; k < 4; k++) {
                int a = i + (k >= 2 ? 1 : 0), b = j + (k == 1 || k == 2 ? 1 : 0);
                int alpha = (a == 0 || a == 3 || b == 0 || b == 3) ? 0 : opacity;
                buffer.addVertex(pose, xs[a], 0, zs[b]).setColor(16, 10, 4, alpha).setUv(.5f, .5f)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
            }
        }
    }
}
