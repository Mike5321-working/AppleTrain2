package com.mike5321.appletrain.mixin.client.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.trunk.TrunkScreen;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.player.PlayerDownedState.FallStyle;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * First-person camera choreography matching all 4 biomechanical downed styles (WALL_SLUMP, BACK_SLUMP,
 * two-beat KNEE_COLLAPSE_SIDE, POISON_CLUTCH), hand-over-hand pulse crawl surges, true one-knee rescue kneel
 * with CPR compression pulses, and 4-beat pull-up rising.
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

        // 1. First-Person Downed / Crawl / Drag / Rescue / 4-Beat Rising / Actor Eye Choreography
        if (!detached && entity == player) {
            PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
            double baseX = Mth.lerp(partialTick, player.xo, player.getX());
            double baseY = Mth.lerp(partialTick, player.yo, player.getY());
            double baseZ = Mth.lerp(partialTick, player.zo, player.getZ());
            float tSec = (player.tickCount + partialTick) / 20.0f;

            if (downed.isDowned()) {
                FallStyle style = downed.getFallStyle();
                int side = downed.getFallSide();
                float u = Mth.clamp(((downed.getDownedTicks() + partialTick) / 20.0f) / DownedPoseMath.FALL_DURATION_SEC, 0f, 1f);
                float td = Math.max(0f, ((downed.getDownedTicks() + partialTick) / 20.0f) - DownedPoseMath.FALL_DURATION_SEC);
                float targetEyeY;
                float forwardDist;
                float lateralX = 0f;

                if (style == FallStyle.WALL_SLUMP) {
                    // Wall slam -> accelerating slide into floor hip-impact -> heavy sideways floor slump (eyeY = 0.34m!)
                    float wSlam = DownedPoseMath.smoothstep(0.0f, 0.22f, u);
                    float wSlide = DownedPoseMath.easeInGravity(0.18f, 0.58f, u, 1.90f);
                    float wSide = DownedPoseMath.smoothstep(0.48f, 0.92f, u);
                    float hipBounce = DownedPoseMath.dampedImpactBounce(0.58f, 0.20f, u) * 0.048f;
                    targetEyeY = Mth.lerp(wSide, Mth.lerp(wSlide, Mth.lerp(wSlam, 1.62f, 1.48f), 0.48f), 0.34f) + hipBounce;
                    float backWall = -Mth.clamp(downed.getWallBackDist() - 0.32f, 0.05f, 0.34f);
                    forwardDist = Mth.lerp(wSlam, 0.0f, backWall);
                    lateralX = side * 0.18f * wSide;
                } else if (style == FallStyle.BACK_SLUMP) {
                    // Gunshot jolt -> accelerating backward crash flat onto back on carpet (eyeY = 0.21m!)
                    float wHit = DownedPoseMath.smoothstep(0.0f, 0.17f, u);
                    float wBackSlam = DownedPoseMath.easeInGravity(0.15f, 0.55f, u, 2.20f);
                    float bounce = DownedPoseMath.dampedImpactBounce(0.55f, 0.22f, u) * 0.068f;
                    targetEyeY = Mth.lerp(wBackSlam, Mth.lerp(wHit, 1.62f, 1.44f), 0.21f) + bounce;
                    forwardDist = Mth.lerp(wBackSlam, -0.09f * wHit, -0.34f);
                    lateralX = side * 0.11f * wBackSlam;
                } else if (style == FallStyle.POISON_CLUTCH) {
                    // Standing choke stagger (1.42m) -> accelerating whole-body crash cheek-down onto carpet (0.185m at u=0.60!)
                    float wChoke = DownedPoseMath.smoothstep(0.0f, 0.22f, u);
                    float wFall = DownedPoseMath.easeInGravity(0.20f, 0.60f, u, 2.20f);
                    float conv = (u < 0.48f) ? Mth.sin(u * 36f) * 0.032f * wChoke * (1.0f - wFall) : 0f;
                    float bounce = DownedPoseMath.dampedImpactBounce(0.60f, 0.22f, u) * 0.058f;
                    targetEyeY = Mth.lerp(wFall, Mth.lerp(wChoke, 1.62f, 1.42f) + conv, 0.185f) + bounce;
                    forwardDist = Mth.lerp(wFall, 0.14f * wChoke, 0.60f);
                    lateralX = side * 0.18f * wFall;
                } else {
                    // KNEE_COLLAPSE_SIDE: Rear-hit stumble (1.50m) -> continuous gravity topple flat onto side/cheek (0.185m at u=0.56!)
                    float wHit = DownedPoseMath.smoothstep(0.0f, 0.16f, u);
                    float wTopple = DownedPoseMath.easeInGravity(0.08f, 0.56f, u, 2.15f);
                    float bounce = DownedPoseMath.dampedImpactBounce(0.56f, 0.22f, u) * 0.062f;
                    targetEyeY = Mth.lerp(wTopple, Mth.lerp(wHit, 1.62f, 1.50f), 0.185f) + bounce;
                    forwardDist = Mth.lerp(wTopple, 0.14f * wHit, 0.62f);
                    lateralX = side * 0.22f * wTopple;
                }

                // Post-landing breathing, pulse crawling surges, rescue compression pulses, & supine dragging!
                if (u >= 0.78f) {
                    float postW = DownedPoseMath.smoothstep(0.78f, 0.98f, u);
                    float breath = Mth.sin(td * 1.85f) * 0.012f + downed.clientGaspBoost * 0.032f;
                    targetEyeY += breath * postW;

                    // Hand-over-hand pulse crawl heave!
                    float crawlW = downed.getClientCrawlWeight(partialTick) * postW;
                    if (crawlW > 0.01f) {
                        float cp = downed.getClientCrawlPhase(partialTick);
                        float haul = Math.abs(Mth.sin(cp));
                        targetEyeY = Mth.lerp(crawlW, targetEyeY, 0.27f + haul * 0.048f);
                        forwardDist = Mth.lerp(crawlW, forwardDist, (style.isReclined() ? -0.14f : 0.48f) + haul * 0.055f);
                        lateralX += Mth.sin(cp) * 0.045f * crawlW;
                    }

                    // Interactive rescue treatment compression dip & hand-clasp sit-up preview
                    if (downed.isBeingRescued()) {
                        float pct = downed.getRescueProgress(partialTick);
                        float claspLift = DownedPoseMath.smoothstep(0.78f, 1.0f, pct) * 0.12f;
                        float compDip = 0f;
                        if (!downed.isRescueUsingMedkit() && pct > 0.16f && pct < 0.82f) {
                            float cyc = ((pct - 0.16f) / 0.66f) * 4.0f;
                            float frac = cyc - Mth.floor(cyc);
                            compDip = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 3.0) * 0.025f;
                        }
                        targetEyeY += claspLift - compDip;
                    }

                    // Supine collar / ankle drag heave
                    float dragLift = downed.getClientDragLift(partialTick);
                    int dropTicks = downed.getDragDropPoseTicks();
                    if (dragLift > 0.005f || dropTicks > 0) {
                        boolean collar = downed.isBeingDragged() ? downed.isDragCollarGrip() : downed.clientLastDragCollar;
                        float cycles = downed.getClientDragCycles(partialTick);
                        float frac = cycles - Mth.floor(cycles);
                        float speedFactor = Mth.clamp(downed.getClientDragSpeed(partialTick) / 1.45f, 0f, 1.25f);
                        float heave = downed.isBeingDragged()
                                ? (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * Math.max(0.25f, speedFactor)
                                : 0f;
                        float dropBounce = 0f;
                        if (!downed.isBeingDragged() && dropTicks > 0) {
                            float dr = Mth.clamp(1.0f - (dropTicks - partialTick) / 12.0f, 0f, 1f);
                            dropBounce = Mth.sin(Mth.clamp((dr - 0.50f) / 0.50f, 0f, 1f) * Mth.PI) * (1f - dr) * 0.05f;
                        }
                        float dragEye = collar ? 0.44f : 0.28f;
                        targetEyeY = Mth.lerp(dragLift, targetEyeY, dragEye) + heave * 0.028f * dragLift + dropBounce;
                        forwardDist = Mth.lerp(dragLift, forwardDist, collar ? -0.26f : -0.34f);
                        lateralX = Mth.lerp(dragLift, lateralX,
                                downed.isBeingDragged() ? Mth.sin(cycles * Mth.PI) * 0.048f * speedFactor : 0f);
                    }
                }

                pos = appletrain$applyWallSafeVictimOffset(level, player, baseX, baseY, baseZ,
                        downed.getRenderFallYaw(partialTick), forwardDist, lateralX, targetEyeY);
            } else if (downed.isRising()) {
                // 4-Beat Rising Camera: Seated (0.56m) -> One-Knee Lunge (1.06m, forward lean) -> Stand (1.56m)!
                float sp = downed.getRiseProgress(partialTick);
                float wSit = DownedPoseMath.smoothstep(0.0f, 0.32f, sp);
                float wKneel = DownedPoseMath.smoothstep(0.26f, 0.64f, sp);
                float wStand = DownedPoseMath.smootherstep(0.56f, 0.96f, sp);

                float e1 = Mth.lerp(wSit, 0.36f, 0.60f);
                float e2 = Mth.lerp(wKneel, e1, 1.06f);
                float eyeY = Mth.lerp(wStand, e2, 1.56f);

                float f1 = Mth.lerp(wSit, -0.18f, 0.04f);
                float f2 = Mth.lerp(wKneel, f1, 0.24f);
                float fwdDist = Mth.lerp(wStand, f2, 0.12f);

                float swayX = Mth.sin(sp * Mth.PI) * 0.045f * (1.0f - wStand);
                pos = appletrain$applyWallSafeVictimOffset(level, player, baseX, baseY, baseZ,
                        downed.getRenderFallYaw(partialTick), fwdDist, swayX, eyeY);
            } else if (downed.isWeak()) {
                float fade = Mth.clamp((downed.getWeaknessTicks() - partialTick) / 80.0f, 0f, 1f);
                float wt = (downed.clientWeakElapsedTicks + partialTick) / 20.0f;
                float eyeY = Mth.lerp(fade, 1.62f, 1.55f) + Mth.sin(wt * 3.6f) * 0.028f * fade;
                float fwdDist = 0.12f * fade;
                float swayX = Mth.sin(wt * 1.9f) * 0.055f * fade;
                pos = appletrain$applyWallSafeVictimOffset(level, player, baseX, baseY, baseZ,
                        downed.getRenderFallYaw(partialTick), fwdDist, swayX, eyeY);
            } else if (downed.isActorInRescueVisual()) {
                // True one-knee rescue kneel (1.62 -> 0.98m) + tactile CPR compression dips + counterweight pull-up rise!
                float kneel = downed.getActorRescueKneel(partialTick);
                float compDip = 0f;
                if (downed.isRescuingSomeone()) {
                    UUID tid = downed.getActorVisualRescueTargetUuid();
                    Player victim = tid != null && player.level() != null ? player.level().getPlayerByUUID(tid) : null;
                    if (victim != null) {
                        float pct = victim.getData(ModAttachments.PLAYER_DOWNED).getRescueProgress(partialTick);
                        if (downed.isActorVisualRescueMedkit()) {
                            // Subtle reach dip when placing/dipping into floor medkit
                            if (pct < 0.36f) {
                                compDip = Mth.sin((pct / 0.36f) * Mth.PI) * 0.045f * kneel;
                            } else if (pct < 0.78f) {
                                float cyc = ((pct - 0.36f) / 0.42f) * 2.0f;
                                float frac = cyc - Mth.floor(cyc);
                                compDip = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 2.2) * 0.032f * kneel;
                            }
                        } else if (pct > 0.16f && pct < 0.82f) {
                            float cyc = ((pct - 0.16f) / 0.66f) * 4.0f;
                            float frac = cyc - Mth.floor(cyc);
                            compDip = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 3.0) * 0.065f * kneel;
                        }
                    }
                }
                float eyeY = Mth.lerp(kneel, 1.62f, 0.98f) - compDip;
                pos = new Vec3(pos.x, baseY + eyeY, pos.z);
            } else if (downed.isActorInDragVisual()) {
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
                float standBase = Mth.lerp(crouch, 1.62f, collar ? 1.54f : 1.44f);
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
        if (entity == player && Minecraft.getInstance().screen instanceof TrunkScreen trunk) trunk.focus(camera);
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

        Vec3 start = new Vec3(baseX, baseY + Math.max(0.20, eyeY), baseZ);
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
