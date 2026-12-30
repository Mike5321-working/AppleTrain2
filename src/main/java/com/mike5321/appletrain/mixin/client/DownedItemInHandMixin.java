package com.mike5321.appletrain.mixin.client;

import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.client.downed.DownedWorldEffects;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * 1:1 V8 first-person arm & 3D Medkit renderer:
 * - Victim 1P: reaching arms during fall -> flat horizontal arm(s) lying on carpet along fallYaw -> smooth rise pull-back
 * - Dragger 1P: world-anchored straight skinned arms locking onto victim's hoisted boots/shoulders with zero gap
 * - Rescuer 1P: world-anchored straight skinned arms bracing victim's back + 3D Medkit pressed flat onto victim's back,
 *   transitioning seamlessly into shoulder lift-up as the rescued teammate rises.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class DownedItemInHandMixin {
    @Inject(method = "renderHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/player/LocalPlayer;I)V",
            at = @At("HEAD"), cancellable = true)
    private void appletrain$renderDownedFirstPersonHands(
            float partialTick, PoseStack poseStack, MultiBufferSource.BufferSource buffer,
            LocalPlayer player, int packedLight, CallbackInfo ci) {
        PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
        Minecraft mc = Minecraft.getInstance();
        Camera cam = mc.gameRenderer.getMainCamera();
        float t = (player.tickCount + partialTick) / 20.0f;

        // Compensate world FOV vs fixed 70-deg hand projection so world-anchored hand tips land pixel-locked onto targets
        double worldBaseFov = Mth.clamp(mc.options.fov().get(), 30.0, 110.0);
        float fovRatio = (float) (Math.tan(Math.toRadians(35.0)) / Math.tan(Math.toRadians(worldBaseFov * 0.5)));

        // =========================================================================
        // 1. VICTIM 1P: Fall reach -> Prone carpet flat arm(s) -> Smooth Rise pull-back
        // =========================================================================
        if (downed.isDowned() || downed.isRising()) {
            float dragLift = downed.getClientDragLift(partialTick);
            boolean collar = downed.isBeingDragged() ? downed.isDragCollarGrip() : downed.clientLastDragCollar;
            if (downed.isDowned() && collar && dragLift > 0.35f) {
                // V8 line 2518: hide victim hands during collar hoist
                ci.cancel();
                return;
            }

            float yawRad = downed.getFallYaw() * Mth.DEG_TO_RAD;
            Vec3 vFwd = new Vec3(-Mth.sin(yawRad), 0.0, Mth.cos(yawRad));
            Vec3 vRight = new Vec3(-Mth.cos(yawRad), 0.0, -Mth.sin(yawRad));
            Vec3 vUp = new Vec3(0.0, 1.0, 0.0);
            Vec3 camPos = cam.getPosition();
            double floorY = Mth.lerp(partialTick, player.yo, player.getY());

            if (downed.isRising()) {
                // Smoothly pull prone right carpet arm downward out of view over first 35% of rising (zero pop!)
                float sp = downed.getRiseProgress(partialTick);
                if (sp < 0.35f) {
                    float pullOut = DownedPoseMath.smoothstep(0.0f, 0.35f, sp);
                    Vec3 shoulderR = new Vec3(camPos.x, floorY + 0.072 - pullOut * 0.24, camPos.z)
                            .add(vRight.scale(0.39)).add(vFwd.scale(0.18 - pullOut * 0.20));
                    Vec3 handR = new Vec3(camPos.x, floorY + 0.056 - pullOut * 0.26, camPos.z)
                            .add(vRight.scale(0.22)).add(vFwd.scale(0.96 - pullOut * 0.36));
                    Vector3f pA = appletrain$worldToCamera(shoulderR, cam, fovRatio);
                    Vector3f pB = appletrain$worldToCamera(handR, cam, fovRatio);
                    appletrain$renderSkinnedArmSegment(poseStack, buffer, packedLight, player, false, pA, pB, 0.135f);
                    buffer.endBatch();
                }
                ci.cancel();
                return;
            }

            float tSec = (downed.getDownedTicks() + partialTick) / 20.0f;
            float u = Mth.clamp(tSec / DownedPoseMath.FALL_DURATION_SEC, 0f, 1f);
            float proneBlend = DownedPoseMath.smoothstep(0.72f, 0.88f, u);

            // Falling reach arms: rooted cleanly off bottom-left/right shoulder edges reaching forward toward carpet
            float r = DownedPoseMath.smoothstep(0.14f, 0.78f, u);
            Vec3 fallAR = camPos.add(vRight.scale(0.39)).add(vUp.scale(-0.28)).add(vFwd.scale(0.08));
            Vec3 fallBR = camPos.add(vRight.scale(0.24)).add(vUp.scale(Mth.lerp(r, -0.34, -0.14))).add(vFwd.scale(Mth.lerp(r, 0.56, 0.88)));

            Vec3 fallAL = camPos.add(vRight.scale(-0.39)).add(vUp.scale(-0.28)).add(vFwd.scale(0.08));
            Vec3 fallBL = camPos.add(vRight.scale(-0.25)).add(vUp.scale(Mth.lerp(r, -0.36, -0.16))).add(vFwd.scale(Mth.lerp(r, 0.54, 0.84)));

            // Prone flat carpet arms: continuous full-length arm from off-screen shoulder down flat along carpet!
            boolean ankleDrag = !collar && dragLift > 0.02f;
            float cycles = downed.getClientDragCycles(partialTick);
            float frac = cycles - Mth.floor(cycles);
            float speedFactor = Mth.clamp(downed.clientDragSpeed / 1.45f, 0f, 1.25f);
            float dragHeave = downed.isBeingDragged()
                    ? (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * Math.max(0.25f, speedFactor)
                    : 0f;
            float lag = ankleDrag ? (0.14f + dragHeave * 0.11f) * dragLift : 0f;
            float jit = ankleDrag ? Mth.sin(t * 20.0f) * 0.011f * dragLift : Mth.sin(t * 1.7f) * 0.004f;

            Vec3 proneAR = new Vec3(camPos.x, floorY + 0.072, camPos.z)
                    .add(vRight.scale(0.39 + jit * 0.4f))
                    .add(vFwd.scale(0.16 + lag * 0.35f));
            Vec3 proneBR = new Vec3(camPos.x, floorY + 0.056, camPos.z)
                    .add(vRight.scale(0.22 + jit))
                    .add(vFwd.scale(0.96 + lag));

            // Smoothly blend right arm from falling reach -> flat carpet sprawl
            Vec3 worldAR = fallAR.lerp(proneAR, proneBlend);
            Vec3 worldBR = fallBR.lerp(proneBR, proneBlend);
            Vector3f camAR = appletrain$worldToCamera(worldAR, cam, fovRatio);
            Vector3f camBR = appletrain$worldToCamera(worldBR, cam, fovRatio);
            appletrain$renderSkinnedArmSegment(poseStack, buffer, packedLight, player, false, camAR, camBR, 0.135f);

            // Left arm: visible during fall reach (smoothly dips away on landing) and flat on carpet during ankle drag
            if (u < 0.94f || ankleDrag) {
                Vec3 worldAL;
                Vec3 worldBL;
                if (ankleDrag) {
                    Vec3 dragAL = new Vec3(camPos.x, floorY + 0.070, camPos.z)
                            .add(vRight.scale(-0.40 - jit * 0.4f))
                            .add(vFwd.scale(0.18 + lag * 0.30f));
                    Vec3 dragBL = new Vec3(camPos.x, floorY + 0.054, camPos.z)
                            .add(vRight.scale(-0.24 - jit))
                            .add(vFwd.scale(1.02 + lag * 0.85f));
                    // Slide smoothly forward from beneath camera edge as dragLift rises 0 -> 1
                    float slide = DownedPoseMath.smoothstep(0.0f, 0.45f, dragLift);
                    Vec3 hiddenAL = new Vec3(camPos.x, floorY - 0.10, camPos.z).add(vRight.scale(-0.42)).add(vFwd.scale(0.04));
                    Vec3 hiddenBL = new Vec3(camPos.x, floorY - 0.12, camPos.z).add(vRight.scale(-0.30)).add(vFwd.scale(0.45));
                    worldAL = hiddenAL.lerp(dragAL, slide);
                    worldBL = hiddenBL.lerp(dragBL, slide);
                } else {
                    float fadeAway = DownedPoseMath.smoothstep(0.76f, 0.94f, u);
                    Vec3 restDrop = new Vec3(0.0, -0.24 * fadeAway, 0.0).add(vFwd.scale(-0.18 * fadeAway));
                    worldAL = fallAL.add(restDrop);
                    worldBL = fallBL.add(restDrop);
                }
                Vector3f camAL = appletrain$worldToCamera(worldAL, cam, fovRatio);
                Vector3f camBL = appletrain$worldToCamera(worldBL, cam, fovRatio);
                appletrain$renderSkinnedArmSegment(poseStack, buffer, packedLight, player, true, camAL, camBL, 0.135f);
            }

            buffer.endBatch();
            ci.cancel();
            return;
        }

        // =========================================================================
        // 2. DRAGGER 1P: Straight Skinned Arms Locked Directly Onto Victim's Boots/Shoulders
        // =========================================================================
        if (downed.isActorInDragVisual()) {
            float lock = downed.getActorDragGripLock(partialTick);
            boolean collar = downed.isActorVisualDragCollar();
            UUID targetId = downed.getActorVisualDragTargetUuid();
            Player victim = targetId != null ? player.level().getPlayerByUUID(targetId) : null;

            Vector3f shL = new Vector3f(-0.36f, -0.30f, -0.02f);
            Vector3f shR = new Vector3f(0.36f, -0.30f, -0.02f);
            Vector3f restL = new Vector3f(-0.28f, -0.44f, -0.48f);
            Vector3f restR = new Vector3f(0.28f, -0.44f, -0.48f);

            Vector3f targetL = new Vector3f(restL);
            Vector3f targetR = new Vector3f(restR);

            if (victim != null && lock > 0.005f) {
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, partialTick);
                Vector3f camGL = appletrain$worldToCamera(anchors.gripLeft(collar), cam, fovRatio);
                Vector3f camGR = appletrain$worldToCamera(anchors.gripRight(collar), cam, fovRatio);

                // Non-crossing camera-X match so straight arms NEVER cross each other (V8 line 2547)
                boolean rightIsPlusX = camGR.x >= camGL.x;
                Vector3f worldGripL = rightIsPlusX ? camGL : camGR;
                Vector3f worldGripR = rightIsPlusX ? camGR : camGL;

                if (worldGripL.z < -0.15f && worldGripR.z < -0.15f) {
                    // Clamp extreme lengths if player looks far away while dragging
                    appletrain$clampReach(shL, worldGripL, 1.55f);
                    appletrain$clampReach(shR, worldGripR, 1.55f);
                    targetL.lerp(worldGripL, lock);
                    targetR.lerp(worldGripR, lock);
                }
            }

            // Extend 0.035m into boot/shoulder contact for ZERO visual gap (V8 lines 2559-2560)
            Vector3f tipL = appletrain$extendTip(shL, targetL, 0.035f * lock);
            Vector3f tipR = appletrain$extendTip(shR, targetR, 0.035f * lock);

            appletrain$renderSkinnedArmSegment(poseStack, buffer, packedLight, player, true, shL, tipL, 0.165f);
            appletrain$renderSkinnedArmSegment(poseStack, buffer, packedLight, player, false, shR, tipR, 0.165f);

            buffer.endBatch();
            ci.cancel();
            return;
        }

        // =========================================================================
        // 3. RESCUER 1P: Straight Skinned Arms + 3D Medkit Pressed Flat Onto Victim's Back
        // =========================================================================
        if (downed.isActorInRescueVisual()) {
            float contact = downed.getActorRescueContact(partialTick);
            boolean lifting = downed.isActorLiftingUp();
            boolean activeTreat = downed.isRescuingSomeone();
            float work = activeTreat ? Mth.sin(t * 6.5f) : 0f;
            float workC = activeTreat ? Mth.cos(t * 6.5f) : 0f;

            UUID targetId = downed.getActorVisualRescueTargetUuid();
            Player victim = targetId != null ? player.level().getPlayerByUUID(targetId) : null;

            Vector3f shL = new Vector3f(-0.36f, -0.30f, -0.02f);
            Vector3f shR = new Vector3f(0.36f, -0.30f, -0.02f);
            Vector3f restL = new Vector3f(-0.28f, -0.42f, -0.44f);
            Vector3f restR = new Vector3f(0.28f, -0.42f, -0.44f);

            Vector3f targetL = new Vector3f(restL);
            Vector3f targetR = new Vector3f(restR);

            if (victim != null && contact > 0.005f) {
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, partialTick);
                Vector3f ptL;
                Vector3f ptR;

                if (lifting) {
                    // V8 lift_up: hands hold both rising shoulders cleanly without crossing
                    Vector3f sL = appletrain$worldToCamera(anchors.leftShoulder().add(0.0, 0.06, 0.0), cam, fovRatio);
                    Vector3f sR = appletrain$worldToCamera(anchors.rightShoulder().add(0.0, 0.06, 0.0), cam, fovRatio);
                    boolean rightIsPlusX = sR.x >= sL.x;
                    ptL = rightIsPlusX ? sL : sR;
                    ptR = rightIsPlusX ? sR : sL;
                } else {
                    // V8 kneel_in / treating: left hand braces back/hip, right hand + Medkit presses rhythmically on upper back
                    Vector3f leftV = cam.getLeftVector();
                    Vec3 camRightH = new Vec3(-leftV.x, 0.0, -leftV.z);
                    camRightH = camRightH.lengthSqr() > 1e-4 ? camRightH.normalize() : anchors.forward();
                    Vector3f lookV = cam.getLookVector();
                    Vec3 camFwdH = new Vec3(lookV.x, 0.0, lookV.z);
                    camFwdH = camFwdH.lengthSqr() > 1e-4 ? camFwdH.normalize() : anchors.right();

                    Vec3 wPtL = anchors.torsoMid()
                            .add(camRightH.scale(-0.16))
                            .add(0.0, 0.13 + Math.abs(work) * 0.015, 0.0);
                    Vec3 wPtR = anchors.torsoMid()
                            .add(camRightH.scale(0.10 - work * 0.06))
                            .add(camFwdH.scale(workC * 0.045))
                            .add(0.0, 0.14 + Math.abs(work) * 0.025, 0.0);
                    ptL = appletrain$worldToCamera(wPtL, cam, fovRatio);
                    ptR = appletrain$worldToCamera(wPtR, cam, fovRatio);
                }

                if (ptL.z < -0.15f && ptR.z < -0.15f) {
                    appletrain$clampReach(shL, ptL, 1.45f);
                    appletrain$clampReach(shR, ptR, 1.45f);
                    targetL.lerp(ptL, contact);
                    targetR.lerp(ptR, contact);
                }
            }

            appletrain$renderSkinnedArmSegment(poseStack, buffer, packedLight, player, true, shL, targetL, 0.15f);
            appletrain$renderSkinnedArmSegment(poseStack, buffer, packedLight, player, false, shR, targetR, 0.15f);

            // V8 lines 2587-2590: 3D Medkit pressed squarely onto victim's horizontal back!
            if (downed.isActorVisualRescueMedkit() && !lifting && contact > 0.10f) {
                Vector3f kitPos = new Vector3f(targetR.x, targetR.y + 0.055f, targetR.z - 0.04f);
                poseStack.pushPose();
                poseStack.translate(kitPos.x, kitPos.y, kitPos.z);
                // Orient level with the horizontal world floor / victim's back regardless of camera pitch!
                poseStack.mulPose(new Quaternionf(cam.rotation()).conjugate());
                float actorYawRad = Mth.rotLerp(partialTick, player.yRotO, player.getYRot()) * Mth.DEG_TO_RAD;
                poseStack.mulPose(Axis.YP.rotation(-actorYawRad - 0.65f + work * 0.12f));
                float s = Mth.lerp(contact, 0.65f, 1.0f);
                DownedWorldEffects.renderMedkit3DBox(poseStack, buffer, packedLight, 0.19f * s, 0.13f * s, 0.12f * s);
                poseStack.popPose();
            }

            buffer.endBatch();
            ci.cancel();
        }
    }

    /**
     * Exact V8 local arm shoulder direction under mat4RY(ry) * mat4RX(rx) mapped to (vRight, vUp, vFwd).
     */
    @Unique
    private static Vec3 appletrain$v8ArmShoulderDir(Vec3 vRight, Vec3 vUp, Vec3 vFwd, float ry, float rx) {
        float sx = Mth.sin(rx);
        float cx = Mth.cos(rx);
        float sy = Mth.sin(ry);
        float cy = Mth.cos(ry);
        return vRight.scale(sy * sx).add(vUp.scale(cx)).add(vFwd.scale(-cy * sx));
    }

    @Unique
    private static Vector3f appletrain$worldToCamera(Vec3 worldPos, Camera cam, float fovRatio) {
        Vec3 d = worldPos.subtract(cam.getPosition());
        Vector3f v = new Vector3f((float) d.x, (float) d.y, (float) d.z);
        v.rotate(new Quaternionf(cam.rotation()).conjugate());
        v.x *= fovRatio;
        v.y *= fovRatio;
        return v;
    }

    @Unique
    private static void appletrain$clampReach(Vector3f origin, Vector3f target, float maxLen) {
        Vector3f diff = new Vector3f(target).sub(origin);
        float len = diff.length();
        if (len > maxLen && len > 1e-4f) {
            diff.mul(maxLen / len);
            target.set(origin).add(diff);
        }
    }

    @Unique
    private static Vector3f appletrain$extendTip(Vector3f origin, Vector3f target, float extra) {
        Vector3f diff = new Vector3f(target).sub(origin);
        float len = diff.length();
        if (len < 1e-4f) {
            return new Vector3f(target);
        }
        return new Vector3f(target).add(diff.mul(extra / len));
    }

    /**
     * Renders the player's actual skinned Minecraft arm + outer sleeve layer as a crisp straight 3D segment
     * from camera-space shoulder socket {@code pA} to hand/wrist tip {@code pB} with thickness {@code width}.
     */
    @Unique
    private static void appletrain$renderSkinnedArmSegment(
            PoseStack poseStack, MultiBufferSource buffer, int packedLight,
            LocalPlayer player, boolean isLeft, Vector3f pA, Vector3f pB, float width) {
        Vector3f diff = new Vector3f(pB).sub(pA);
        float len = diff.length();
        if (len < 0.04f) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        EntityRenderer<? super AbstractClientPlayer> renderer = mc.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) {
            return;
        }

        // Right-handed orthonormal basis where +Y points shoulder pA -> hand tip pB (matching MC ModelPart arm cube)
        Vector3f axisY = new Vector3f(diff).div(len);
        Vector3f refHint = Math.abs(axisY.y) > 0.92f ? new Vector3f(1f, 0f, 0f) : new Vector3f(0f, 1f, 0f);
        Vector3f axisX = new Vector3f(refHint).cross(axisY).normalize();
        Vector3f axisZ = new Vector3f(axisX).cross(axisY).normalize();
        Vector3f mid = new Vector3f(pA).add(pB).mul(0.5f);

        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        float armWidthBlocks = slim ? (3.0f / 16.0f) : (4.0f / 16.0f);
        float armCenterX = isLeft
                ? (slim ? 0.5f / 16.0f : 1.0f / 16.0f)
                : (slim ? -0.5f / 16.0f : -1.0f / 16.0f);
        float armCenterY = 4.0f / 16.0f;

        float sx = width / armWidthBlocks;
        float sy = len / (12.0f / 16.0f);
        float sz = width / (4.0f / 16.0f);

        Matrix4f basis = new Matrix4f(
                axisX.x, axisX.y, axisX.z, 0f,
                axisY.x, axisY.y, axisY.z, 0f,
                axisZ.x, axisZ.y, axisZ.z, 0f,
                mid.x, mid.y, mid.z, 1f
        );

        PlayerModel<AbstractClientPlayer> model = playerRenderer.getModel();
        ModelPart arm = isLeft ? model.leftArm : model.rightArm;
        ModelPart sleeve = isLeft ? model.leftSleeve : model.rightSleeve;

        // Save original part transforms to avoid leaking state into 3P rendering
        float ax = arm.x, ay = arm.y, az = arm.z;
        float axr = arm.xRot, ayr = arm.yRot, azr = arm.zRot;
        float axs = arm.xScale, ays = arm.yScale, azs = arm.zScale;
        boolean avis = arm.visible;

        float slx = sleeve.x, sly = sleeve.y, slz = sleeve.z;
        float slxr = sleeve.xRot, slyr = sleeve.yRot, slzr = sleeve.zRot;
        float slxs = sleeve.xScale, slys = sleeve.yScale, slzs = sleeve.zScale;
        boolean slvis = sleeve.visible;

        poseStack.pushPose();
        poseStack.mulPose(basis);
        poseStack.scale(sx, sy, sz);
        poseStack.translate(-armCenterX, -armCenterY, 0.0f);

        arm.setPos(0f, 0f, 0f);
        arm.setRotation(0f, 0f, 0f);
        arm.xScale = 1f;
        arm.yScale = 1f;
        arm.zScale = 1f;
        arm.visible = true;

        sleeve.copyFrom(arm);
        sleeve.visible = player.isModelPartShown(isLeft ? PlayerModelPart.LEFT_SLEEVE : PlayerModelPart.RIGHT_SLEEVE);

        ResourceLocation skin = player.getSkin().texture();
        arm.render(poseStack, buffer.getBuffer(RenderType.entitySolid(skin)), packedLight, OverlayTexture.NO_OVERLAY);
        if (sleeve.visible) {
            sleeve.render(poseStack, buffer.getBuffer(RenderType.entityTranslucent(skin)), packedLight, OverlayTexture.NO_OVERLAY);
        }

        poseStack.popPose();

        // Restore original transforms
        arm.setPos(ax, ay, az);
        arm.setRotation(axr, ayr, azr);
        arm.xScale = axs;
        arm.yScale = ays;
        arm.zScale = azs;
        arm.visible = avis;

        sleeve.setPos(slx, sly, slz);
        sleeve.setRotation(slxr, slyr, slzr);
        sleeve.xScale = slxs;
        sleeve.yScale = slys;
        sleeve.zScale = slzs;
        sleeve.visible = slvis;
    }
}
