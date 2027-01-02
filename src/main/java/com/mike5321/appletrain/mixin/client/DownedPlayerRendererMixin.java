package com.mike5321.appletrain.mixin.client;

import com.mike5321.appletrain.client.cold.ColdClientController;
import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * Applies multi-stage vanilla 6-part body transforms:
 * - Directional & wall-adaptive downed collapse (spine-roll + pitch + grounded pelvis)
 * - 4-beat pull-up rising
 * - Post-revive weak sway
 * - True one-knee rescue kneel + compression weight pulses + backward counterweight pull-up heave
 * - Braced hauling crouch for draggers
 */
@Mixin(PlayerRenderer.class)
public class DownedPlayerRendererMixin {
    @Inject(method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V",
            at = @At("HEAD"), cancellable = true)
    private void appletrain$applyDownedBodyTransform(
            AbstractClientPlayer player, PoseStack poseStack, float bob, float yBodyRot, float partialTick, float scale, CallbackInfo ci) {
        PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
        if (downed.isDowned() || downed.isRising()) {
            DownedPoseMath.BodyPose bp = DownedPoseMath.computeVictimBodyPose(player, downed, partialTick);
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bp.fallYawDeg()));
            poseStack.translate(bp.lateralX(), bp.rootY(), bp.rootBackShift());
            poseStack.mulPose(Axis.YP.rotationDegrees(bp.torsoYawDeg()));
            poseStack.mulPose(Axis.XP.rotationDegrees(-bp.torsoPitchDeg()));
            poseStack.mulPose(Axis.ZP.rotationDegrees(bp.torsoRollDeg()));
            poseStack.mulPose(Axis.YP.rotationDegrees(bp.spineRollDeg()));
            ci.cancel();
        }
    }

    @Inject(method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V",
            at = @At("TAIL"))
    private void appletrain$applyWeaknessOrActorTilt(
            AbstractClientPlayer player, PoseStack poseStack, float bob, float yBodyRot, float partialTick, float scale, CallbackInfo ci) {
        PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
        if (downed.isWeak()) {
            float fade = Mth.clamp((downed.getWeaknessTicks() - partialTick) / 80.0f, 0f, 1f);
            float wt = (downed.clientWeakElapsedTicks + partialTick) / 20.0f;
            poseStack.mulPose(Axis.ZP.rotationDegrees(Mth.sin(wt * 1.9f) * 3.0f * fade));
            poseStack.mulPose(Axis.XP.rotationDegrees((5.0f + Mth.cos(wt * 1.5f) * 2.2f) * fade));
        } else if (downed.isActorInRescueVisual()) {
            float kneel = downed.getActorRescueKneel(partialTick);
            float contact = downed.getActorRescueContact(partialTick);
            UUID tid = downed.getActorVisualRescueTargetUuid();
            Player victim = tid != null ? player.level().getPlayerByUUID(tid) : null;
            float compDip = 0.0F;
            if (victim != null) {
                // Smoothly rotate 3P rescuer to face the victim squarely through both treatment and pull-up
                double dx = Mth.lerp(partialTick, victim.xo, victim.getX()) - Mth.lerp(partialTick, player.xo, player.getX());
                double dz = Mth.lerp(partialTick, victim.zo, victim.getZ()) - Mth.lerp(partialTick, player.zo, player.getZ());
                if (dx * dx + dz * dz > 0.01) {
                    float toVictimYaw = (float) (Math.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                    float faceWeight = Mth.clamp(Math.max(kneel, contact) * 1.25f, 0f, 1f);
                    float yawDelta = Mth.wrapDegrees(toVictimYaw - yBodyRot) * faceWeight;
                    poseStack.mulPose(Axis.YP.rotationDegrees(-yawDelta));
                }
                if (downed.isRescuingSomeone() && !downed.isActorVisualRescueMedkit()) {
                    float pct = victim.getData(ModAttachments.PLAYER_DOWNED).getRescueProgress(partialTick);
                    if (pct > 0.16f && pct < 0.82f) {
                        float cyc = ((pct - 0.16f) / 0.66f) * 4.0f;
                        float frac = cyc - Mth.floor(cyc);
                        compDip = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 3) * 0.032f * kneel;
                    }
                }
            }
            // Braced low rescue crouch drop (-0.14m) + counterweight lean during two-person pull-up
            poseStack.translate(0.0F, -0.14F * kneel - compDip, 0.0F);
            if (downed.isActorLiftingUp()) {
                float liftP = downed.getActorLiftProgress(partialTick);
                float haulBackDeg = Mth.sin(Mth.clamp(liftP / 0.82f, 0f, 1f) * Mth.PI) * 11.0f;
                poseStack.mulPose(Axis.XP.rotationDegrees(haulBackDeg));
            }
        } else if (downed.isActorInDragVisual()) {
            float crouch = downed.getActorDragCrouch(partialTick);
            float stepPhase = downed.getActorDragStepPhase(partialTick);
            float stepBob = Math.abs(Mth.sin(stepPhase)) * 0.034f * Mth.clamp(crouch * 1.4f, 0f, 1f);
            poseStack.translate(0.0F, -0.14F * crouch + stepBob, 0.0F);
        } else if (!downed.isDowned() && !downed.isRising()) {
            boolean shovingOrHit = player.hasData(ModAttachments.PLAYER_SHOVE)
                    && (player.getData(ModAttachments.PLAYER_SHOVE).isPushing()
                    || player.getData(ModAttachments.PLAYER_SHOVE).isHitStaggering());
            if (!shovingOrHit && !player.isPassenger() && !player.isSleeping()) {
                float fatigue = com.mike5321.appletrain.client.stamina.StaminaClientController.getPlayerFatigue(player, partialTick);
                float cough = com.mike5321.appletrain.client.stamina.StaminaClientController.getPlayerCoughPulse(player, partialTick);
                if (fatigue > 0.01f || cough > 0.01f) {
                    float walkPos = player.walkAnimation.position(partialTick);
                    float walkSpd = Mth.clamp(player.walkAnimation.speed(partialTick), 0.0f, 1.0f);
                    float breathPh = com.mike5321.appletrain.client.stamina.StaminaClientController.getPlayerBreathPhase(player, partialTick);

                    // Subtle weary center-of-gravity sink + heavy trudging step dip & gentle lateral weight shift
                    float stepDip = Math.abs(Mth.sin(walkPos * 0.6662f)) * 0.016f * walkSpd * fatigue;
                    float coughDip = cough * 0.012f;
                    poseStack.translate(0.0F, -0.022F * fatigue - stepDip - coughDip, 0.0F);

                    float walkRoll = Mth.sin(walkPos * 0.6662f) * 2.3f * walkSpd * fatigue;
                    float idleSway = Mth.sin(breathPh * 0.5f) * 0.75f * (1.0f - walkSpd) * fatigue;
                    poseStack.mulPose(Axis.ZP.rotationDegrees(walkRoll + idleSway));
                }

                float shiver = ColdClientController.getPlayerShiverIntensity(player, partialTick);
                if (shiver > 0.02f) {
                    float ph = (player.tickCount + partialTick) * 1.85f;
                    float yawVib = (Mth.cos(ph * 1.75f) * 2.1f + Mth.sin(ph * 2.9f) * 0.9f) * shiver;
                    float latVib = Mth.sin(ph * 2.3f) * 0.014f * shiver;
                    poseStack.translate(latVib, 0.0F, 0.0F);
                    poseStack.mulPose(Axis.YP.rotationDegrees(yawVib));
                    poseStack.mulPose(Axis.XP.rotationDegrees(Math.min(6.5f, shiver * 3.8f)));
                }
            }
        }

        // Shove 3P body transforms (pusher forward weight-drive & victim directional recoil/stagger)
        if (!downed.isDowned() && !downed.isRising() && player.hasData(ModAttachments.PLAYER_SHOVE)) {
            var shove = player.getData(ModAttachments.PLAYER_SHOVE);
            if (shove.isPushing()) {
                float p = shove.getPushProgress(partialTick);
                float coil = DownedPoseMath.smoothstep(0.0f, 0.08f, p)
                        * (1.0f - DownedPoseMath.smoothstep(0.08f, 0.16f, p));
                float thrust = DownedPoseMath.smoothstep(0.06f, 0.21f, p)
                        * (1.0f - DownedPoseMath.smoothstep(0.44f, 1.0f, p));
                // Align torso cleanly toward the shove direction during peak drive
                float yawDelta = Mth.wrapDegrees(shove.getPushYawDeg() - yBodyRot) * thrust * 0.72f;
                poseStack.mulPose(Axis.YP.rotationDegrees(-yawDelta));
                // Subtle athletic knee drop + forward lean into the two-handed thrust
                poseStack.translate(0.0F, -0.055F * thrust, -0.085F * thrust + 0.025F * coil);
                poseStack.mulPose(Axis.XP.rotationDegrees(3.5F * coil - 9.5F * thrust));
                poseStack.mulPose(Axis.YP.rotationDegrees(-4.5F * thrust));
            } else if (shove.isHitStaggering()) {
                float h = shove.getHitProgress(partialTick);
                float bodyYawRad = yBodyRot * Mth.DEG_TO_RAD;
                float fwdX = -Mth.sin(bodyYawRad);
                float fwdZ = Mth.cos(bodyYawRad);
                float rightX = -Mth.cos(bodyYawRad);
                float rightZ = -Mth.sin(bodyYawRad);
                float front = Mth.clamp(-(shove.getHitDirX() * fwdX + shove.getHitDirZ() * fwdZ), -1.0f, 1.0f);
                float side = Mth.clamp(shove.getHitDirX() * rightX + shove.getHitDirZ() * rightZ, -1.0f, 1.0f);

                float imp = com.mike5321.appletrain.client.shove.ShoveClientController.impactImpulse(h);
                float sway = com.mike5321.appletrain.client.shove.ShoveClientController.staggerRecoverySway(h);
                float kneeDip = DownedPoseMath.smoothstep(0.08f, 0.32f, h)
                        * (1.0f - DownedPoseMath.smoothstep(0.55f, 1.0f, h));

                // Front shove jolts torso backward (+X deg); back shove pitches torso forward (-X deg)
                float pitchDeg = front * (18.5F * imp - 5.2F * sway);
                float rollDeg = -side * (14.5F * imp - 4.0F * sway);
                poseStack.translate(0.0F, -0.085F * kneeDip, 0.06F * front * imp);
                poseStack.mulPose(Axis.XP.rotationDegrees(pitchDeg));
                poseStack.mulPose(Axis.ZP.rotationDegrees(rollDeg));
            }
        }
    }
}
