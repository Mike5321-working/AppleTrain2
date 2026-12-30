package com.mike5321.appletrain.mixin.client.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replicates V8 exact continuous 1P camera eye choreography for downed collapse,
 * carpet-level prone rest, 4-stage drag hoisting/drop, smooth rescue kneel-in/lift-up,
 * grounded rising, and post-revive weakness sway — with zero 1-frame snaps and wall-safe forward offset.
 */
@Mixin(Camera.class)
public class CameraShakeMixin {
    @Inject(method = "setup", at = @At("RETURN"))
    private void appletrain$applyCameraOffsets(BlockGetter level, Entity entity, boolean detached, boolean thirdPersonReverse, float partialTick, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        Camera camera = (Camera) (Object) this;
        Vec3 pos = camera.getPosition();

        // 1. V8 First-Person Downed / Drag / Rescue / Rising / Actor Eye Height Choreography
        if (!detached && entity == player) {
            PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
            double baseX = Mth.lerp(partialTick, player.xo, player.getX());
            double baseY = Mth.lerp(partialTick, player.yo, player.getY());
            double baseZ = Mth.lerp(partialTick, player.zo, player.getZ());
            float tSec = (player.tickCount + partialTick) / 20.0f;

            if (downed.isDowned()) {
                float u = Mth.clamp(((downed.getDownedTicks() + partialTick) / 20.0f) / DownedPoseMath.FALL_DURATION_SEC, 0f, 1f);
                float td = Math.max(0f, ((downed.getDownedTicks() + partialTick) / 20.0f) - DownedPoseMath.FALL_DURATION_SEC);
                float targetEyeY;
                float forwardFrac;
                float lateralX = 0f;

                if (u < 0.20f) {
                    float a = u / 0.20f;
                    targetEyeY = 1.62f - a * 0.16f;
                    forwardFrac = a * 0.14f;
                } else if (u < 0.54f) {
                    float b = (u - 0.20f) / 0.34f;
                    float eb = DownedPoseMath.smoothstep(0f, 1f, b);
                    targetEyeY = Mth.lerp((float) Math.pow(b, 1.45), 1.46f, 0.76f);
                    forwardFrac = Mth.lerp(eb, 0.14f, 0.54f);
                } else if (u < 0.82f) {
                    float c = (u - 0.54f) / 0.28f;
                    float grav = (float) Math.pow(c, 1.9);
                    targetEyeY = Mth.lerp(grav, 0.76f, DownedPoseMath.FLOOR_EYE_Y);
                    forwardFrac = Mth.lerp((float) Math.pow(c, 1.15), 0.54f, 0.98f);
                } else if (u < 1.0f) {
                    float d = (u - 0.82f) / 0.18f;
                    float bounce = Mth.sin(d * Mth.PI) * (1f - d) * 0.095f;
                    targetEyeY = DownedPoseMath.FLOOR_EYE_Y + bounce;
                    forwardFrac = 1.0f;
                } else {
                    float breath = Mth.sin(td * 1.65f);
                    float liftY = 0f;
                    float dragLift = downed.getClientDragLift(partialTick);
                    boolean collar = downed.isBeingDragged() ? downed.isDragCollarGrip() : downed.clientLastDragCollar;

                    if (dragLift > 0.005f || downed.getDragDropTicks() > 0) {
                        float cycles = downed.getClientDragCycles(partialTick);
                        float frac = cycles - Mth.floor(cycles);
                        float speedFactor = Mth.clamp(downed.clientDragSpeed / 1.45f, 0f, 1.25f);
                        float heave = downed.isBeingDragged()
                                ? (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * Math.max(0.25f, speedFactor)
                                : 0f;
                        float dropBounce = 0f;
                        if (!downed.isBeingDragged() && downed.getDragDropTicks() > 0) {
                            float dr = Mth.clamp(1.0f - (downed.getDragDropTicks() - partialTick) / 12.0f, 0f, 1f);
                            dropBounce = Mth.sin(Mth.clamp((dr - 0.55f) / 0.45f, 0f, 1f) * Mth.PI) * (1f - dr) * 0.055f;
                        }
                        liftY = dragLift * (collar ? 0.135f : 0.048f)
                                + (downed.isBeingDragged() ? (heave * 0.028f + Mth.sin(tSec * 9.5f) * 0.008f * dragLift) : 0f)
                                + dropBounce;
                        lateralX = downed.isBeingDragged() ? Mth.sin(cycles * Mth.PI) * 0.05f * speedFactor * dragLift : 0f;
                    } else if (downed.isBeingRescued()) {
                        float relief = DownedPoseMath.smoothstep(0f, 1f, downed.getRescueProgress(partialTick));
                        liftY = relief * 0.05f;
                    }
                    targetEyeY = DownedPoseMath.FLOOR_EYE_Y + breath * 0.011f + downed.clientGaspBoost * 0.028f + liftY;
                    forwardFrac = 1.0f;
                }

                pos = appletrain$applyWallSafeVictimOffset(level, player, baseX, baseY, baseZ,
                        downed.getFallYaw(), forwardFrac * 0.72f, lateralX, targetEyeY);
            } else if (downed.isRising()) {
                float s = DownedPoseMath.smoothstep(0f, 1f, downed.getRiseProgress(partialTick));
                float eyeY = Mth.lerp((float) Math.pow(s, 0.82), DownedPoseMath.FLOOR_EYE_Y + 0.05f, 1.56f);
                float fwdDist = Mth.lerp(s, 0.72f, 0.18f);
                pos = appletrain$applyWallSafeVictimOffset(level, player, baseX, baseY, baseZ,
                        downed.getFallYaw(), fwdDist, 0f, eyeY);
            } else if (downed.isWeak()) {
                float fade = Mth.clamp((downed.getWeaknessTicks() - partialTick) / 80.0f, 0f, 1f);
                float wt = (downed.clientWeakElapsedTicks + partialTick) / 20.0f;
                float eyeY = Mth.lerp(fade, 1.62f, 1.56f) + Mth.sin(wt * 3.8f) * 0.030f * fade;
                float fwdDist = 0.18f * fade;
                float swayX = Mth.sin(wt * 1.9f) * 0.06f * fade;
                pos = appletrain$applyWallSafeVictimOffset(level, player, baseX, baseY, baseZ,
                        downed.getFallYaw(), fwdDist, swayX, eyeY);
            } else if (downed.isActorInRescueVisual()) {
                // Exact V8 Rescuer 1P: smooth kneel_in (1.62 -> 1.08 over 0.55s) + workBob + smooth lift_up (1.08 -> 1.62 over 1.35s)
                float kneel = downed.getActorRescueKneel(partialTick);
                float workBob = downed.isRescuingSomeone() ? Mth.sin(tSec * 6.5f) * 0.015f * kneel : 0f;
                float eyeY = Mth.lerp(kneel, 1.62f, 1.08f) + workBob;
                pos = new Vec3(pos.x, baseY + eyeY, pos.z);
            } else if (downed.isActorInDragVisual()) {
                // Exact V8 Dragger 1P: smooth crouch-in -> hoist lift -> stride bob -> smooth stand-out (zero snap!)
                float crouch = downed.getActorDragCrouch(partialTick);
                float lift = downed.getActorDragLift(partialTick);
                float stepPhase = downed.getActorDragStepPhase(partialTick);
                boolean collar = downed.isActorVisualDragCollar();
                float bob = downed.isDraggingSomeone() ? Math.abs(Mth.sin(stepPhase)) * 0.035f * crouch : 0f;
                float cyc = stepPhase / Mth.TWO_PI;
                float frac = cyc - Mth.floor(cyc);
                float heave = downed.isDraggingSomeone()
                        ? (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * lift
                        : 0f;
                float standBase = Mth.lerp(crouch, 1.62f, collar ? 1.58f : 1.48f);
                float eyeY = standBase - crouch * 0.22f + lift * 0.06f + bob - heave * 0.025f;
                pos = new Vec3(pos.x, baseY + eyeY, pos.z);
            }
        }

        // 2. Existing Train Motion Camera Bobbing
        if (ClientStateCache.isTrainMoving() && !ClientConfig.isScreenShakeDisabled()) {
            float v = 2.5f;
            float amplitude = 0.0025f;
            float strength = 0.5f;
            if (AppleTrainMod.isSkyVisibleAdjacent(player)) {
                amplitude = 0.01f;
                strength = 1f;
            }
            amplitude *= v;

            double phase = (player.tickCount + partialTick) * strength;
            pos = pos.add(
                    0.0,
                    Math.sin(phase) / 2.0 * amplitude,
                    Math.cos(phase) * amplitude
            );
        }

        camera.setPosition(pos);
    }

    @Unique
    private static Vec3 appletrain$applyWallSafeVictimOffset(
            BlockGetter level, LocalPlayer player, double baseX, double baseY, double baseZ,
            float fallYawDeg, float forwardDist, float lateralRight, float eyeY) {
        float yawRad = fallYawDeg * Mth.DEG_TO_RAD;
        double fwdX = -Mth.sin(yawRad);
        double fwdZ = Mth.cos(yawRad);
        double rightX = -Mth.cos(yawRad);
        double rightZ = -Mth.sin(yawRad);

        Vec3 start = new Vec3(baseX, baseY + Math.max(0.18, eyeY), baseZ);
        Vec3 desired = new Vec3(
                baseX + fwdX * forwardDist + rightX * lateralRight,
                baseY + eyeY,
                baseZ + fwdZ * forwardDist + rightZ * lateralRight
        );
        Vec3 diff = desired.subtract(start);
        double len = diff.length();
        if (len > 0.02) {
            Vec3 probeEnd = start.add(diff.scale((len + 0.18) / len));
            HitResult hit = level.clip(new ClipContext(start, probeEnd, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.MISS) {
                double hitDist = Math.max(0.0, hit.getLocation().distanceTo(start) - 0.18);
                double safeDist = Math.min(len, hitDist);
                return start.add(diff.scale(safeDist / len));
            }
        }
        return desired;
    }
}
