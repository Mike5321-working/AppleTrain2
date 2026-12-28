package com.mike5321.appletrain.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Converts a held-item pose matrix into a world-space muzzle coordinate relative to the active camera.
 */
public final class MatrixUtils {
    private MatrixUtils() {
    }

    public static Vec3 matrixToVec(PoseStack poseStack) {
        poseStack.pushPose();
        poseStack.translate(0f, 0.075f, -0.4f);
        Matrix4f matrix = poseStack.last().pose();
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();

        Vector4f localPos = new Vector4f(0f, 0f, 0f, 1f);
        matrix.transform(localPos);
        poseStack.popPose();

        Vec3 cameraPos = camera.getPosition();
        return new Vec3(
                cameraPos.x + localPos.x(),
                cameraPos.y + localPos.y(),
                cameraPos.z + localPos.z()
        );
    }
}
