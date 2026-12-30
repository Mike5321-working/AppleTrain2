package com.mike5321.appletrain.mixin.client;

import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies V8 prototype's authentic 6-part rigid vanilla forward fall, prone carpet rest,
 * ankle/collar drag hoisting, smooth rescue rising, weak recovery sway, and smooth actor pelvis dip.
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
            poseStack.mulPose(Axis.ZP.rotationDegrees(Mth.sin(wt * 1.9f) * 3.2f * fade));
            poseStack.mulPose(Axis.XP.rotationDegrees((4.0f + Mth.cos(wt * 1.5f) * 2.0f) * fade));
        } else if (downed.isActorInRescueVisual()) {
            // Smooth V8 Shift-sneak pelvic dip across kneel_in -> treating -> lift_up (zero snap!)
            float kneel = downed.getActorRescueKneel(partialTick);
            poseStack.translate(0.0F, -0.11F * kneel * 0.85F, 0.0F);
        } else if (downed.isActorInDragVisual()) {
            // Smooth V8 crouch dip + hauling stride bob across reach -> hoist -> drag -> stand-out
            float crouch = downed.getActorDragCrouch(partialTick);
            float stepPhase = downed.getActorDragStepPhase(partialTick);
            float stepBob = Math.abs(Mth.sin(stepPhase)) * 0.032f * Mth.clamp(crouch * 1.4f, 0f, 1f);
            poseStack.translate(0.0F, -0.11F * crouch + stepBob, 0.0F);
        }
    }
}
