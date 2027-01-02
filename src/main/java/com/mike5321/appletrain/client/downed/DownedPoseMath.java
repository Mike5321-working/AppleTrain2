package com.mike5321.appletrain.client.downed;

import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.player.PlayerDownedState.FallStyle;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Vanilla 6-part multi-stage biomechanical keyframe & 3D world-space anchor solver.
 * Guarantees 1:1 millimeter alignment across:
 * - 4 directional/wall-adaptive downed collapse & agony styles (BACK_SLUMP, WALL_SLUMP, KNEE_COLLAPSE_SIDE, POISON_CLUTCH)
 * - Hand-over-hand pulse crawling (3P & 1P)
 * - Responsive treatment posture opening, pain flinch, and hand-clasp pull-up (4-beat RISING)
 * - Supine collar & ankle dragging
 * - Limp dead corpse relaxation (PlayerBodyEntity)
 */
public final class DownedPoseMath {
    public static final float FALL_DURATION_SEC = 1.04f;
    public static final float FLOOR_EYE_Y = 0.20f;
    public static final float FINAL_ROLL_DEG = 22.0f;
    public static final float FINAL_PITCH_DEG = 8.0f;
    public static final float PRONE_CENTER_SHIFT = 0.62f;

    // Vanilla scaled player proportions (PlayerRenderer scale = 0.9375, 1 model px = 0.9375 / 16 blocks)
    public static final float PX = 0.9375f / 16.0f;
    public static final float LEG_L = 12.0f * PX;       // 0.703125m
    public static final float TORSO_MID_H = 18.0f * PX; // 1.0546875m
    public static final float SHOULDER_H = 22.0f * PX;  // 1.2890625m
    public static final float HEAD_H = 26.6f * PX;      // 1.5585938m

    private DownedPoseMath() {
    }

    public record BodyPose(
            FallStyle style,
            int side,
            float fallYawDeg,
            float u,
            float breath,
            float gaspLift,
            float crawlWeight,
            float crawlPhase,
            float rescueTreatWeight,
            float claspWeight,
            float dragHeave,
            float dragLift,
            // Root & torso transforms (applied in DownedPlayerRendererMixin)
            float torsoPitchRad,
            float torsoYawDeg,
            float torsoRollDeg,
            float spineRollDeg,
            float rootY,
            float rootBackShift,
            float lateralX,
            // Head rotations (radians)
            float headXRot,
            float headYRot,
            float headZRot,
            // Arm rotations (radians)
            float leftArmXRot,
            float leftArmYRot,
            float leftArmZRot,
            float rightArmXRot,
            float rightArmYRot,
            float rightArmZRot,
            // Leg rotations (radians) + hip pixel offsets (for vanilla drawn-up knee / one-knee lunge)
            float leftLegXRot,
            float leftLegYRot,
            float leftLegZRot,
            float leftLegOffY,
            float leftLegOffZ,
            float rightLegXRot,
            float rightLegYRot,
            float rightLegZRot,
            float rightLegOffY,
            float rightLegOffZ
    ) {
        public float torsoPitchDeg() {
            return torsoPitchRad * Mth.RAD_TO_DEG;
        }
    }

    public record WorldAnchors(
            Vec3 origin,
            Vec3 forward,
            Vec3 right,
            Vec3 pelvis,
            Vec3 torsoMid,
            Vec3 chestWound,
            Vec3 leftShoulder,
            Vec3 rightShoulder,
            Vec3 headCenter,
            Vec3 eyeWorld,
            Vec3 leftWrist,
            Vec3 rightWrist,
            Vec3 claspHand,
            Vec3 medkitFloorPos,
            Vec3 leftAnkle,
            Vec3 rightAnkle,
            Vec3 ankleGripLeft,
            Vec3 ankleGripRight,
            Vec3 collarGripLeft,
            Vec3 collarGripRight
    ) {
        public Vec3 gripLeft(boolean collar) {
            return collar ? collarGripLeft : ankleGripLeft;
        }

        public Vec3 gripRight(boolean collar) {
            return collar ? collarGripRight : ankleGripRight;
        }
    }

    public static float smoothstep(float e0, float e1, float x) {
        if (Math.abs(e1 - e0) < 1e-5f) {
            return x >= e1 ? 1f : 0f;
        }
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    public static float smootherstep(float e0, float e1, float x) {
        if (Math.abs(e1 - e0) < 1e-5f) {
            return x >= e1 ? 1f : 0f;
        }
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * t * (t * (t * 6f - 15f) + 10f);
    }

    /**
     * Accelerating free-fall curve (peak velocity right at impact e1 instead of braking mid-air).
     */
    public static float easeInGravity(float e0, float e1, float x, float power) {
        if (Math.abs(e1 - e0) < 1e-5f) {
            return x >= e1 ? 1f : 0f;
        }
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return (float) Math.pow(t, power);
    }

    /**
     * Single heavily-damped dead-weight rebound impulse triggered immediately upon hitting the floor at {@code uImpact}.
     */
    public static float dampedImpactBounce(float uImpact, float duration, float u) {
        if (u <= uImpact || u >= uImpact + duration || duration <= 1e-5f) {
            return 0f;
        }
        float p = (u - uImpact) / duration;
        float decay = 1.0f - p;
        return Mth.sin(p * Mth.PI) * decay * decay;
    }

    /**
     * Evaluates multi-stage vanilla 6-part keyframes for a downed or rising victim player.
     */
    public static BodyPose computeVictimBodyPose(Player player, PlayerDownedState downed, float partialTick) {
        FallStyle style = downed.getFallStyle();
        int side = downed.getFallSide();
        float fallYaw = downed.getRenderFallYaw(partialTick);

        if (downed.isDowned()) {
            float tSec = (downed.getDownedPoseTicks() + partialTick) / 20.0f;
            float u = Mth.clamp(tSec / FALL_DURATION_SEC, 0f, 1f);
            float td = Math.max(0f, tSec - FALL_DURATION_SEC);

            float breath = (u >= 0.82f) ? Mth.sin(td * 1.85f) * smoothstep(0.82f, 1.0f, u) : 0f;
            float gasp = (u >= 0.86f) ? downed.clientGaspBoost : 0f;
            float agonyPulse = (u >= 1.0f) ? (float) Math.pow(Math.max(0f, Mth.sin(td * 0.75f + 0.8f)), 4) : 0f;

            float crawlWeight = downed.getClientCrawlWeight(partialTick) * smoothstep(0.76f, 0.96f, u);
            float crawlPhase = downed.getClientCrawlPhase(partialTick);
            float treatWeight = downed.getClientRescueTreatWeight(partialTick) * smoothstep(0.78f, 0.96f, u);
            float rescuePct = downed.isBeingRescued() ? downed.getRescueProgress(partialTick) : 0f;
            float claspWeight = downed.isBeingRescued() ? smoothstep(0.76f, 0.96f, rescuePct) * treatWeight : 0f;

            float dragLift = downed.getClientDragLift(partialTick);
            boolean collar = downed.isBeingDragged() ? downed.isDragCollarGrip() : downed.clientLastDragCollar;
            float dragCycles = downed.getClientDragCycles(partialTick);
            float dragFrac = dragCycles - Mth.floor(dragCycles);
            float speedFactor = Mth.clamp(downed.getClientDragSpeed(partialTick) / 1.45f, 0f, 1.25f);
            float dragHeave = downed.isBeingDragged()
                    ? (float) Math.pow(Math.max(0f, Mth.sin(dragFrac * Mth.PI)), 1.45) * Math.max(0.25f, speedFactor)
                    : 0f;

            float dropBounce = 0f;
            int dropTicks = downed.getDragDropPoseTicks();
            if (!downed.isBeingDragged() && dropTicks > 0) {
                float dr = Mth.clamp(1.0f - (dropTicks - partialTick) / 12.0f, 0f, 1f);
                dropBounce = Mth.sin(Mth.clamp((dr - 0.45f) / 0.55f, 0f, 1f) * Mth.PI) * (1f - dr) * 0.048f;
            }

            // 1. Evaluate base FallStyle multi-stage gravity collapse, floor slam & grounded agony idle
            MutablePose mp = new MutablePose();
            switch (style) {
                case WALL_SLUMP -> evalWallSlump(mp, u, td, side, downed.getWallBackDist(), breath, gasp, agonyPulse);
                case KNEE_COLLAPSE_SIDE -> evalKneeCollapseSide(mp, u, td, side, breath, gasp, agonyPulse);
                case POISON_CLUTCH -> evalPoisonClutch(mp, u, td, side, breath, gasp, agonyPulse);
                case BACK_SLUMP -> evalBackSlump(mp, u, td, side, breath, gasp, agonyPulse);
            }
            mp.floorBounceY += dropBounce;

            // 2. Blend into active hand-over-hand pulse crawling when moving
            if (crawlWeight > 0.005f) {
                blendCrawlPose(mp, style, side, crawlWeight, crawlPhase);
            }

            // 3. Blend into interactive rescue treatment posture (open chest, pain flinch, clasp forearm!)
            if (treatWeight > 0.005f) {
                float rescueYawOff = downed.getClientRescueYawOffset(partialTick);
                blendRescueTreatmentPose(mp, style, side, treatWeight, rescuePct, claspWeight, rescueYawOff, downed.isRescueUsingMedkit());
            }

            // 4. Blend into supine collar / ankle-hoist drag posture
            if (dragLift > 0.005f && u >= 0.78f) {
                blendSupineDragPose(mp, collar, dragLift, dragCycles, dragHeave, speedFactor, downed.isBeingDragged());
            }

            // 5. Exact 3D hull wall-contact & anti-clipping solver (keeps head, hat & shoulders 100% outside walls!)
            solveWallClearanceBackShift(mp, player, partialTick, style, fallYaw, downed.getWallBackDist(), u, crawlWeight, dragLift);

            float impactU = switch (style) {
                case BACK_SLUMP -> 0.55f;
                case KNEE_COLLAPSE_SIDE -> 0.56f;
                case WALL_SLUMP -> 0.58f;
                case POISON_CLUTCH -> 0.60f;
            };
            float groundLock = smoothstep(impactU - 0.04f, impactU + 0.06f, u);
            float rootY = solveGroundedHullRootY(mp, groundLock);
            return mp.toBodyPose(style, side, fallYaw, u, breath, gasp,
                    crawlWeight, crawlPhase, treatWeight, claspWeight, dragHeave, dragLift, rootY);
        }

        if (downed.isRising()) {
            return evalFourBeatRisingPose(downed, style, side, fallYaw, partialTick);
        }

        // Standing / Weak fallback
        return new BodyPose(
                style, side, player.getYRot(), 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
                0.08f, 0f, 0f, 0f, 0f, 0f, 0f,
                0f, 0f, 0f,
                0f, 0f, 0f, 0f, 0f, 0f,
                0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f
        );
    }

    /**
     * Evaluates multi-stage collapse -> completely limp lifeless corpse pose for {@code PlayerBodyEntity}.
     * Distinct from live downed survivors: arms drop slack onto floor (no chest clutch), head lolls completely limp, zero breathing.
     */
    public static BodyPose computeCorpseBodyPose(
            FallStyle style, int side, float fallYaw, float wallBackDist, float u, float deathRelax) {
        MutablePose mp = new MutablePose();
        switch (style) {
            case WALL_SLUMP -> evalWallSlump(mp, u, 0f, side, wallBackDist, 0f, 0f, 0f);
            case KNEE_COLLAPSE_SIDE -> evalKneeCollapseSide(mp, u, 0f, side, 0f, 0f, 0f);
            case POISON_CLUTCH -> evalPoisonClutch(mp, u, 0f, side, 0f, 0f, 0f);
            case BACK_SLUMP -> evalBackSlump(mp, u, 0f, side, 0f, 0f, 0f);
        }

        // Lifeless relaxation: clutching hands slide slack off chest onto carpet; head drops heavy & still
        float limp = smoothstep(0.0f, 1.0f, deathRelax) * smoothstep(0.60f, 1.0f, u);
        if (limp > 0.001f) {
            if (style == FallStyle.WALL_SLUMP) {
                mp.torsoPitchRad = Mth.lerp(limp, mp.torsoPitchRad, -0.86f);
                mp.torsoRollDeg = Mth.lerp(limp, mp.torsoRollDeg, side * 32.0f);
                mp.spineRollDeg = Mth.lerp(limp, mp.spineRollDeg, -side * 18.0f);
                mp.headXRot = Mth.lerp(limp, mp.headXRot, 0.74f);
                mp.headYRot = Mth.lerp(limp, mp.headYRot, side * 0.36f);
                mp.headZRot = Mth.lerp(limp, mp.headZRot, side * 0.32f);
                mp.rightArmXRot = Mth.lerp(limp, mp.rightArmXRot, 0.10f);
                mp.rightArmYRot = Mth.lerp(limp, mp.rightArmYRot, 0.10f);
                mp.rightArmZRot = Mth.lerp(limp, mp.rightArmZRot, 0.42f);
                mp.leftArmXRot = Mth.lerp(limp, mp.leftArmXRot, 0.12f);
                mp.leftArmZRot = Mth.lerp(limp, mp.leftArmZRot, -0.44f);
                mp.rightLegOffY = Mth.lerp(limp, mp.rightLegOffY, 0f);
                mp.rightLegOffZ = Mth.lerp(limp, mp.rightLegOffZ, 0f);
                mp.rightLegXRot = Mth.lerp(limp, mp.rightLegXRot, -1.52f - mp.torsoPitchRad);
            } else if (style == FallStyle.BACK_SLUMP) {
                // Fully flat supine dead sprawl (arms open outward on floor, head rolled limp to one side)
                mp.torsoPitchRad = Mth.lerp(limp, mp.torsoPitchRad, -1.53f);
                mp.spineRollDeg = Mth.lerp(limp, mp.spineRollDeg, -side * 7.0f);
                mp.pelvisY = Mth.lerp(limp, mp.pelvisY, 0.12f);
                mp.headXRot = Mth.lerp(limp, mp.headXRot, 0.08f);
                mp.headYRot = Mth.lerp(limp, mp.headYRot, side * 0.68f);
                mp.headZRot = Mth.lerp(limp, mp.headZRot, side * 0.22f);
                mp.rightArmXRot = Mth.lerp(limp, mp.rightArmXRot, 0.06f);
                mp.rightArmYRot = Mth.lerp(limp, mp.rightArmYRot, 0.0f);
                mp.rightArmZRot = Mth.lerp(limp, mp.rightArmZRot, 0.82f);
                mp.leftArmXRot = Mth.lerp(limp, mp.leftArmXRot, 0.05f);
                mp.leftArmYRot = Mth.lerp(limp, mp.leftArmYRot, 0.0f);
                mp.leftArmZRot = Mth.lerp(limp, mp.leftArmZRot, -0.74f);
                mp.rightLegOffY = Mth.lerp(limp, mp.rightLegOffY, 0f);
                mp.rightLegOffZ = Mth.lerp(limp, mp.rightLegOffZ, 0f);
                mp.rightLegXRot = Mth.lerp(limp, mp.rightLegXRot, -1.53f - mp.torsoPitchRad);
                mp.leftLegXRot = Mth.lerp(limp, mp.leftLegXRot, -1.53f - mp.torsoPitchRad);
            } else {
                // KNEE_COLLAPSE_SIDE / POISON_CLUTCH -> slack three-quarter prone sprawl flat on floor
                mp.torsoPitchRad = Mth.lerp(limp, mp.torsoPitchRad, 1.545f);
                mp.spineRollDeg = Mth.lerp(limp, mp.spineRollDeg, side * 42.0f);
                mp.pelvisY = Mth.lerp(limp, mp.pelvisY, 0.125f);
                mp.headXRot = Mth.lerp(limp, mp.headXRot, 0.12f);
                mp.headYRot = Mth.lerp(limp, mp.headYRot, -side * 0.58f);
                mp.headZRot = Mth.lerp(limp, mp.headZRot, side * 0.18f);
                mp.rightArmXRot = Mth.lerp(limp, mp.rightArmXRot, side > 0 ? -0.36f : -2.48f);
                mp.rightArmYRot = Mth.lerp(limp, mp.rightArmYRot, 0.0f);
                mp.rightArmZRot = Mth.lerp(limp, mp.rightArmZRot, 0.36f);
                mp.leftArmXRot = Mth.lerp(limp, mp.leftArmXRot, side > 0 ? -2.48f : -0.36f);
                mp.leftArmYRot = Mth.lerp(limp, mp.leftArmYRot, 0.0f);
                mp.leftArmZRot = Mth.lerp(limp, mp.leftArmZRot, -0.36f);
                mp.leftLegOffY = Mth.lerp(limp, mp.leftLegOffY, 0f);
                mp.leftLegOffZ = Mth.lerp(limp, mp.leftLegOffZ, 0f);
                mp.rightLegOffY = Mth.lerp(limp, mp.rightLegOffY, 0f);
                mp.rightLegOffZ = Mth.lerp(limp, mp.rightLegOffZ, 0f);
                mp.leftLegXRot = Mth.lerp(limp, mp.leftLegXRot, -0.06f);
                mp.rightLegXRot = Mth.lerp(limp, mp.rightLegXRot, -0.14f);
            }
        }

        if (style == FallStyle.WALL_SLUMP) {
            solveWallClearanceBackShift(mp, null, 0f, style, fallYaw, wallBackDist, u, 0f, 0f);
        }

        float impactU = switch (style) {
            case BACK_SLUMP -> 0.55f;
            case KNEE_COLLAPSE_SIDE -> 0.56f;
            case WALL_SLUMP -> 0.58f;
            case POISON_CLUTCH -> 0.60f;
        };
        float groundLock = smoothstep(impactU - 0.04f, impactU + 0.06f, u);
        float rootY = solveGroundedHullRootY(mp, groundLock);
        return mp.toBodyPose(style, side, fallYaw, u, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, rootY);
    }

    // =========================================================================
    // 1. FOUR GRAVITY-GROUNDED BIOMECHANICAL FALL & AGONY KEYFRAME EVALUATORS
    // =========================================================================

    /**
     * Style 0 — BACK_SLUMP (Front hit / gunshot / blast):
     * Beat 1 (0.00..0.17): Chest impact snap backward, knees unlock, free arm flings wide to catch balance
     * Beat 2 (0.14..0.55): Gravity-accelerated hip drop (u=0.45) whipping upper back flat onto floor (u=0.55, -87 deg!)
     * Beat 3 (0.55..0.82): Heavy back-slam rebound + delayed head whip, free-arm carpet slap & boot heel-slap
     * Beat 4 (0.82..1.00): Genuinely flat supine on floor, back/shoulders/head/heels grounded, clutching wound
     */
    private static void evalBackSlump(
            MutablePose mp, float u, float td, int side, float breath, float gasp, float agony) {
        float wHit = smoothstep(0.0f, 0.17f, u);
        float wHipDrop = easeInGravity(0.14f, 0.46f, u, 2.10f);
        float wBackSlam = easeInGravity(0.17f, 0.55f, u, 2.25f);
        float wSettle = smoothstep(0.72f, 1.0f, u);

        float backBounce = dampedImpactBounce(0.55f, 0.22f, u);
        float armBounce = dampedImpactBounce(0.68f, 0.16f, u);
        float legBounce = dampedImpactBounce(0.67f, 0.17f, u);

        mp.floorBounceY = backBounce * 0.038f;
        mp.pelvisY = Mth.lerp(wHipDrop, Mth.lerp(wHit, LEG_L, 0.57f), 0.125f) + breath * 0.006f;

        // True flat supine torso (-1.52 rad = -87.1 deg) so shoulders & upper back actually slam and lie on the floor!
        mp.torsoPitchRad = Mth.lerp(wBackSlam, Mth.lerp(wHit, 0.0f, -0.32f), -1.52f)
                + backBounce * 0.11f + breath * 0.022f + gasp * 0.08f;
        mp.torsoYawDeg = side * (Mth.sin(wHit * Mth.PI) * 10.0f + wBackSlam * 6.5f);
        mp.torsoRollDeg = side * Mth.lerp(wBackSlam, 3.5f * wHit, 4.5f);
        mp.spineRollDeg = -side * (11.0f * wBackSlam + backBounce * 6.5f);
        mp.rootBackShift = Mth.lerp(wBackSlam, 0.09f * wHit, -0.44f);
        mp.lateralX = side * 0.05f * wBackSlam;

        // Head: snaps back on shot -> tucks chin instinctively mid-fall -> whips back on floor slam -> rolls heavy to side
        float shotSnap = -Mth.sin(Mth.clamp(u / 0.18f, 0f, 1f) * Mth.PI) * 0.40f;
        float midTuck = smoothstep(0.16f, 0.50f, u) * (1.0f - smoothstep(0.53f, 0.66f, u)) * 0.30f;
        float floorHeadWhip = -dampedImpactBounce(0.54f, 0.18f, u) * 0.22f;
        mp.headXRot = shotSnap + midTuck + floorHeadWhip + Mth.lerp(wBackSlam, 0.04f, 0.26f) - gasp * 0.14f + breath * 0.03f;
        mp.headYRot = side * (0.38f * smoothstep(0.58f, 0.94f, u)) + Mth.sin(td * 0.55f) * 0.08f * wSettle;
        mp.headZRot = side * 0.15f * smoothstep(0.58f, 0.94f, u);

        // Right arm: snaps to clutch bleeding chest/ribs tightly, jolting slightly on back impact
        float clutchTight = wHit * (1.0f + agony * 0.08f + gasp * 0.12f);
        mp.rightArmXRot = Mth.lerp(wHit, 0.0f, -0.92f) - backBounce * 0.14f - agony * 0.08f;
        mp.rightArmYRot = Mth.lerp(wHit, 0.0f, -0.64f);
        mp.rightArmZRot = Mth.lerp(wHit, 0.0f, -0.16f) * clutchTight;

        // Left arm: flings wide/upward trying to catch balance, then whips down and slaps flat onto carpet beside body!
        float wArmSlap = easeInGravity(0.48f, 0.68f, u, 2.10f);
        mp.leftArmXRot = Mth.lerp(wArmSlap, -0.62f * wHit, 0.05f) - armBounce * 0.16f;
        mp.leftArmYRot = Mth.lerp(wArmSlap, 0.20f * wHit, 0.10f);
        mp.leftArmZRot = Mth.lerp(wArmSlap, -0.92f * wHit, -0.68f) - armBounce * 0.12f;

        // Legs: kick upward briefly as hips drop & hit at u=0.45, then whip down and slap flat onto carpet at u=0.67!
        float hipKick = (u > 0.24f && u < 0.66f)
                ? Mth.sin(((u - 0.24f) / 0.42f) * Mth.PI) * -0.44f : 0f;
        float wLegSlap = easeInGravity(0.46f, 0.67f, u, 2.15f);
        float flatWorldPitch = -1.52f;
        float flushLegX = flatWorldPitch - mp.torsoPitchRad;
        float baseLegX = Mth.lerp(wLegSlap, 0.18f * wHit + hipKick, flushLegX) - legBounce * 0.15f;

        mp.leftLegXRot = baseLegX;
        mp.leftLegYRot = -0.16f * wLegSlap;
        mp.leftLegZRot = -0.18f * wLegSlap;

        // Right leg splays outward & slightly bent onto the carpet (knee rolled outward so it rests low, never stiff)
        mp.rightLegXRot = baseLegX - 0.18f * wLegSlap + agony * 0.05f;
        mp.rightLegYRot = 0.34f * wLegSlap;
        mp.rightLegZRot = 0.24f * wLegSlap;
        mp.rightLegOffY = -0.85f * wLegSlap;
        mp.rightLegOffZ = -1.35f * wLegSlap;
    }

    /**
     * Style 2 — WALL_SLUMP (Direct rear-wall impact):
     * Beat 1 (0.00..0.20): Upper back slams into wooden bulkhead, head whips forward
     * Beat 2 (0.16..0.58): Legs give out completely; accelerating slide down wall into hard hip floor-impact
     * Beat 3 (0.46..0.92): Slumps heavily sideways against wall (-45 deg pitch + 26 deg roll, chin drooped to chest)
     */
    private static void evalWallSlump(
            MutablePose mp, float u, float td, int side, float wallDist, float breath, float gasp, float agony) {
        float wSlam = smoothstep(0.0f, 0.20f, u);
        float wSlide = easeInGravity(0.16f, 0.58f, u, 1.90f);
        float wSideCollapse = smoothstep(0.46f, 0.92f, u);
        float hipBounce = dampedImpactBounce(0.58f, 0.20f, u);

        mp.floorBounceY = hipBounce * 0.032f;
        mp.pelvisY = Mth.lerp(wSlide, Mth.lerp(wSlam, LEG_L, 0.62f), 0.125f) + breath * 0.006f;
        mp.torsoPitchRad = Mth.lerp(wSideCollapse, Mth.lerp(wSlide, Mth.lerp(wSlam, 0.0f, -0.22f), -0.68f), -0.78f)
                + hipBounce * 0.07f + breath * 0.020f + gasp * 0.07f;
        mp.torsoYawDeg = side * (4.0f * wSlide + 6.0f * wSideCollapse);
        mp.torsoRollDeg = side * (6.0f * wSlide + 20.0f * wSideCollapse);
        mp.spineRollDeg = -side * (5.0f * wSlide + 10.0f * wSideCollapse);

        // Exact back-shift is locked to the 3D wall hull solver in solveWallClearanceBackShift!
        mp.rootBackShift = 0.0f;
        mp.lateralX = side * (0.03f * wSlide + 0.09f * wSideCollapse);

        float wallJolt = Mth.sin(Mth.clamp(u / 0.20f, 0f, 1f) * Mth.PI) * 0.34f;
        mp.headXRot = wallJolt + Mth.lerp(wSlide, 0.10f, 0.62f) - gasp * 0.14f + breath * 0.03f;
        mp.headYRot = side * 0.22f * wSideCollapse + Mth.sin(td * 0.5f) * 0.06f * wSideCollapse;
        mp.headZRot = side * 0.26f * wSideCollapse;

        mp.rightArmXRot = Mth.lerp(wSlam, 0.0f, -0.88f) - agony * 0.07f;
        mp.rightArmYRot = Mth.lerp(wSlam, 0.0f, -0.62f);
        mp.rightArmZRot = Mth.lerp(wSlam, 0.0f, -0.16f);

        mp.leftArmXRot = Mth.lerp(wSlide, -0.42f * wSlam, 0.06f);
        mp.leftArmYRot = 0.12f * wSlide;
        mp.leftArmZRot = Mth.lerp(wSlide, -0.36f * wSlam, -0.50f);

        float seatedFlatLeg = -1.50f - mp.torsoPitchRad;
        mp.leftLegXRot = Mth.lerp(wSlide, 0.10f * wSlam, seatedFlatLeg) - hipBounce * 0.10f;
        mp.leftLegYRot = -0.20f * wSlide;
        mp.leftLegZRot = -0.14f * wSlide;

        mp.rightLegXRot = Mth.lerp(wSlide, -0.10f * wSlam, seatedFlatLeg - 0.16f) - hipBounce * 0.10f;
        mp.rightLegYRot = 0.28f * wSlide;
        mp.rightLegZRot = 0.18f * wSlide;
        mp.rightLegOffY = -1.0f * wSlide;
        mp.rightLegOffZ = -1.5f * wSlide;
    }

    /**
     * Style 1 — KNEE_COLLAPSE_SIDE (Backstab / rear blow / lateral bat / hypothermia):
     * Unified ankle-pivoted whole-body forward-lateral topple (legs, hips, and torso fall forward TOGETHER!):
     * Beat 1 (0.00..0.16): Rear blow jolts upper body slightly forward (+10 deg) with reflexive brace reach
     * Beat 2 (0.08..0.56): Continuous gravity-accelerated whole-body topple over planted feet (+88 deg pitch, 74 deg spine roll!)
     * Beat 3 (0.56..0.88): Chest, shoulder, hip & legs slam carpet TOGETHER; damped bounce + wounded top-leg curl on floor
     */
    private static void evalKneeCollapseSide(
            MutablePose mp, float u, float td, int side, float breath, float gasp, float agony) {
        float wHit = smoothstep(0.0f, 0.16f, u);
        float wTopple = easeInGravity(0.08f, 0.56f, u, 2.15f);
        float wCurl = smoothstep(0.54f, 0.84f, u);
        float sideBounce = dampedImpactBounce(0.56f, 0.22f, u);
        float armBounce = dampedImpactBounce(0.59f, 0.16f, u);
        float legBounce = dampedImpactBounce(0.61f, 0.17f, u);

        // Monotonic gravity-accelerated forward pitch: 0 -> 88.0 deg (1.535 rad) at u=0.56
        float basePitch = 0.18f * wHit * (1.0f - wTopple) + 1.535f * wTopple;

        // Pelvis follows natural rigid-leg arc LEG_L * cos(pitch) so feet pivot on floor and hips NEVER hit ahead of torso!
        float arcPelvisY = Math.max(0.13f, LEG_L * Mth.cos(basePitch));
        mp.floorBounceY = sideBounce * 0.036f;
        mp.pelvisY = Mth.lerp(smoothstep(0.48f, 0.58f, u), arcPelvisY, 0.13f) + breath * 0.006f;

        mp.torsoPitchRad = basePitch - sideBounce * 0.09f - breath * 0.020f - gasp * 0.08f;
        mp.torsoYawDeg = side * (Mth.sin(wHit * Mth.PI * 0.5f) * 10.0f * (1.0f - 0.55f * wTopple));
        mp.torsoRollDeg = side * Mth.lerp(wTopple, 4.5f * wHit, 3.5f);
        // True horizontal side-lying roll around spine (74 deg) + impact roll overshoot when chest/shoulder hits floor!
        mp.spineRollDeg = side * (Mth.lerp(wTopple, 14.0f * wHit, 74.0f) + sideBounce * 8.5f);
        mp.rootBackShift = 0.48f * Mth.sin(Mth.clamp(basePitch, 0f, Mth.HALF_PI));
        mp.lateralX = side * (0.03f * wHit + 0.10f * wTopple);

        // Head: jolts forward on blow, falls with torso, whips cheek-down onto carpet at u=0.57
        float headWhip = dampedImpactBounce(0.57f, 0.16f, u) * 0.18f;
        mp.headXRot = Mth.lerp(wTopple, 0.28f * wHit, 0.16f) - gasp * 0.12f;
        mp.headYRot = -side * Mth.lerp(wTopple, 0.08f * wHit, 0.28f) + Mth.sin(td * 0.6f) * 0.05f * wTopple;
        mp.headZRot = side * (0.14f * wTopple - headWhip);

        // Side-symmetric grounded arms: reach instinctively mid-fall, then tuck/slap onto carpet upon chest/shoulder impact
        float wArmSlap = easeInGravity(0.28f, 0.59f, u, 2.05f);
        if (side >= 0) {
            mp.rightArmXRot = Mth.lerp(wTopple, -0.86f * wHit, -0.78f) - agony * 0.06f;
            mp.rightArmYRot = Mth.lerp(wTopple, -0.44f * wHit, -0.52f);
            mp.rightArmZRot = -0.18f * wHit;

            mp.leftArmXRot = Mth.lerp(wArmSlap, -0.94f * wHit, -0.84f) + armBounce * 0.16f + breath * 0.025f;
            mp.leftArmYRot = Mth.lerp(wArmSlap, 0.12f * wHit, 0.48f);
            mp.leftArmZRot = Mth.lerp(wArmSlap, -0.34f * wHit, 0.28f);
        } else {
            mp.leftArmXRot = Mth.lerp(wTopple, -0.86f * wHit, -0.78f) - agony * 0.06f;
            mp.leftArmYRot = Mth.lerp(wTopple, 0.44f * wHit, 0.52f);
            mp.leftArmZRot = 0.18f * wHit;

            mp.rightArmXRot = Mth.lerp(wArmSlap, -0.94f * wHit, -0.84f) + armBounce * 0.16f - agony * 0.06f;
            mp.rightArmYRot = Mth.lerp(wArmSlap, -0.12f * wHit, -0.48f);
            mp.rightArmZRot = Mth.lerp(wArmSlap, 0.34f * wHit, -0.28f);
        }

        // Legs stay inline with falling torso (zero backward knee-fold onto floor first!), curling only once ON the ground!
        if (side >= 0) {
            mp.rightLegXRot = Mth.lerp(wTopple, 0.05f * wHit, -0.16f) + legBounce * 0.12f;
            mp.rightLegYRot = 0.08f * wCurl;
            mp.rightLegZRot = 0.08f * wCurl;

            mp.leftLegXRot = Mth.lerp(wCurl, -0.10f * wHit, -0.48f) + legBounce * 0.16f + agony * 0.06f;
            mp.leftLegYRot = -0.12f * wCurl;
            mp.leftLegZRot = 0.10f * wCurl;
            mp.leftLegOffY = -1.2f * wCurl;
            mp.leftLegOffZ = -2.1f * wCurl;
        } else {
            mp.leftLegXRot = Mth.lerp(wTopple, 0.05f * wHit, -0.16f) + legBounce * 0.12f;
            mp.leftLegYRot = -0.08f * wCurl;
            mp.leftLegZRot = -0.08f * wCurl;

            mp.rightLegXRot = Mth.lerp(wCurl, -0.10f * wHit, -0.48f) + legBounce * 0.16f + agony * 0.06f;
            mp.rightLegYRot = 0.12f * wCurl;
            mp.rightLegZRot = -0.10f * wCurl;
            mp.rightLegOffY = -1.2f * wCurl;
            mp.rightLegOffZ = -2.1f * wCurl;
        }
    }

    /**
     * Style 3 — POISON_CLUTCH (Poisoned cocktail / bed scorpion):
     * Beat 1 (0.00..0.22): Standing double-handed throat clutch + retching shudder (feet planted, hips upright!)
     * Beat 2 (0.20..0.60): Muscle failure — unified whole-body gravity topple flat onto carpet (+88.5 deg!)
     * Beat 3 (0.60..0.90): Heavy chest/shoulder/hip slam + topside arm sprawling forward flat along floor
     */
    private static void evalPoisonClutch(
            MutablePose mp, float u, float td, int side, float breath, float gasp, float agony) {
        float wChoke = smoothstep(0.0f, 0.22f, u);
        float wFall = easeInGravity(0.20f, 0.60f, u, 2.20f);
        float wCurl = smoothstep(0.58f, 0.86f, u);
        float wConvulse = (u < 0.48f) ? Mth.sin(u * 36.0f) * wChoke * (1.0f - smoothstep(0.28f, 0.48f, u)) : 0f;
        float slamBounce = dampedImpactBounce(0.60f, 0.22f, u);
        float legBounce = dampedImpactBounce(0.65f, 0.17f, u);

        float chokeHunch = 0.26f * wChoke + wConvulse * 0.07f;
        float basePitch = chokeHunch * (1.0f - wFall) + 1.545f * wFall;

        // Pelvis tracks natural ankle-pivoted topple arc so hips & legs crash onto carpet TOGETHER with torso at u=0.60!
        float arcPelvisY = Math.max(0.12f, LEG_L * Mth.cos(basePitch));
        mp.floorBounceY = slamBounce * 0.036f;
        mp.pelvisY = Mth.lerp(smoothstep(0.52f, 0.62f, u), arcPelvisY, 0.12f) + breath * 0.008f;

        mp.torsoPitchRad = basePitch - slamBounce * 0.09f - breath * 0.026f - gasp * 0.10f;
        mp.torsoYawDeg = side * (wConvulse * 8.5f + 7.5f * wFall);
        mp.torsoRollDeg = side * 3.0f * wFall;
        mp.spineRollDeg = side * (Mth.lerp(wFall, 6.0f * wChoke, 66.0f) + slamBounce * 7.5f);
        mp.rootBackShift = 0.48f * Mth.sin(Mth.clamp(basePitch, 0f, Mth.HALF_PI));
        mp.lateralX = side * 0.08f * wFall;

        mp.headXRot = Mth.lerp(wFall, 0.42f * wChoke + wConvulse * 0.14f, 0.14f) - gasp * 0.15f;
        mp.headYRot = -side * 0.36f * wFall + wConvulse * 0.12f;
        mp.headZRot = side * 0.12f * wFall;

        // Both hands clutch throat while standing; on floor crash underside hand tucks flush by collar, topside arm sprawls flat forward (-2.48 rad!)
        if (side >= 0) {
            mp.rightArmXRot = Mth.lerp(wFall, -1.48f * wChoke, -0.42f) + wConvulse * 0.10f;
            mp.rightArmYRot = Mth.lerp(wFall, -0.52f * wChoke, -0.34f);
            mp.rightArmZRot = Mth.lerp(wFall, -0.18f * wChoke, -0.12f);

            mp.leftArmXRot = Mth.lerp(wFall, -1.46f * wChoke, -2.48f) + slamBounce * 0.14f;
            mp.leftArmYRot = Mth.lerp(wFall, 0.52f * wChoke, 0.18f);
            mp.leftArmZRot = Mth.lerp(wFall, 0.12f * wChoke, -0.30f);
        } else {
            mp.leftArmXRot = Mth.lerp(wFall, -1.46f * wChoke, -0.42f) + wConvulse * 0.10f;
            mp.leftArmYRot = Mth.lerp(wFall, 0.52f * wChoke, 0.34f);
            mp.leftArmZRot = Mth.lerp(wFall, 0.18f * wChoke, 0.12f);

            mp.rightArmXRot = Mth.lerp(wFall, -1.48f * wChoke, -2.48f) + slamBounce * 0.14f;
            mp.rightArmYRot = Mth.lerp(wFall, -0.52f * wChoke, -0.18f);
            mp.rightArmZRot = Mth.lerp(wFall, -0.12f * wChoke, 0.30f);
        }

        // Keep legs upright under standing choke (-0.16 offsets waist hunch) and inline through the fall; curl top leg once on floor!
        float standComp = -0.16f * wChoke * (1.0f - wFall);
        if (side >= 0) {
            mp.rightLegXRot = standComp - 0.14f * wFall + legBounce * 0.12f;
            mp.leftLegXRot = Mth.lerp(wCurl, standComp * 0.6f - 0.10f * wFall, -0.40f) + legBounce * 0.14f;
            mp.leftLegOffY = -1.1f * wCurl;
            mp.leftLegOffZ = -1.9f * wCurl;
        } else {
            mp.leftLegXRot = standComp - 0.14f * wFall + legBounce * 0.12f;
            mp.rightLegXRot = Mth.lerp(wCurl, standComp * 0.6f - 0.10f * wFall, -0.40f) + legBounce * 0.14f;
            mp.rightLegOffY = -1.1f * wCurl;
            mp.rightLegOffZ = -1.9f * wCurl;
        }
    }

    // =========================================================================
    // 2. PULSE CRAWLING, INTERACTIVE RESCUE TREATMENT, DRAG & 4-BEAT RISING
    // =========================================================================

    private static void blendCrawlPose(MutablePose mp, FallStyle style, int side, float w, float phase) {
        float sL = Mth.sin(phase);
        float cL = Mth.cos(phase);
        float haulSurge = Math.abs(sL);

        if (style.isReclined()) {
            // Desperate wounded low-supine elbow/heel scoot along floor (zero 180-deg flip!)
            mp.pelvisY = Mth.lerp(w, mp.pelvisY, 0.135f + haulSurge * 0.024f);
            mp.torsoPitchRad = Mth.lerp(w, mp.torsoPitchRad, -1.22f + haulSurge * 0.08f);
            mp.spineRollDeg = Mth.lerp(w, mp.spineRollDeg, -12.0f + sL * 9.0f);
            mp.headXRot = Mth.lerp(w, mp.headXRot, 0.46f - haulSurge * 0.08f);

            // Left arm plants beside hip & pushes/pulls along floor; right arm guards chest/pushes hip
            mp.leftArmXRot = Mth.lerp(w, mp.leftArmXRot, 0.32f + sL * 0.36f);
            mp.leftArmZRot = Mth.lerp(w, mp.leftArmZRot, -0.48f);
            mp.rightArmXRot = Mth.lerp(w, mp.rightArmXRot, -0.78f - cL * 0.22f);
            mp.rightArmYRot = Mth.lerp(w, mp.rightArmYRot, -0.52f);

            // Alternating heel dig & push
            float baseLeg = -1.50f - mp.torsoPitchRad;
            mp.leftLegXRot = Mth.lerp(w, mp.leftLegXRot, baseLeg - Math.max(0f, sL) * 0.28f);
            mp.leftLegOffZ = Mth.lerp(w, mp.leftLegOffZ, -Math.max(0f, sL) * 2.4f);
            mp.rightLegXRot = Mth.lerp(w, mp.rightLegXRot, baseLeg - Math.max(0f, -sL) * 0.28f);
            mp.rightLegOffZ = Mth.lerp(w, mp.rightLegOffZ, -Math.max(0f, -sL) * 2.4f);
        } else {
            // Forward hand-over-hand low belly/forearm crawl flush on the carpet!
            mp.pelvisY = Mth.lerp(w, mp.pelvisY, 0.135f + haulSurge * 0.022f);
            mp.torsoPitchRad = Mth.lerp(w, mp.torsoPitchRad, 1.48f - haulSurge * 0.06f);
            mp.spineRollDeg = Mth.lerp(w, mp.spineRollDeg, sL * 14.0f);
            mp.torsoRollDeg = Mth.lerp(w, mp.torsoRollDeg, sL * 5.0f);
            mp.rootBackShift = Mth.lerp(w, mp.rootBackShift, 0.58f);

            mp.headXRot = Mth.lerp(w, mp.headXRot, -0.28f + haulSurge * 0.08f);
            mp.headYRot = Mth.lerp(w, mp.headYRot, sL * 0.14f);
            mp.headZRot = Mth.lerp(w, mp.headZRot, 0f);

            // Alternating reach-plant (-2.35 rad) -> claw-haul (-1.18 rad)
            mp.leftArmXRot = Mth.lerp(w, mp.leftArmXRot, -1.76f - sL * 0.56f);
            mp.leftArmYRot = Mth.lerp(w, mp.leftArmYRot, 0.18f - cL * 0.10f);
            mp.leftArmZRot = Mth.lerp(w, mp.leftArmZRot, -0.26f);

            mp.rightArmXRot = Mth.lerp(w, mp.rightArmXRot, -1.76f + sL * 0.56f);
            mp.rightArmYRot = Mth.lerp(w, mp.rightArmYRot, -0.18f + cL * 0.10f);
            mp.rightArmZRot = Mth.lerp(w, mp.rightArmZRot, 0.26f);

            // Alternating knee drive along floor
            mp.leftLegXRot = Mth.lerp(w, mp.leftLegXRot, -0.10f - Math.max(0f, -sL) * 0.26f);
            mp.leftLegOffZ = Mth.lerp(w, mp.leftLegOffZ, -Math.max(0f, -sL) * 2.6f);
            mp.rightLegXRot = Mth.lerp(w, mp.rightLegXRot, -0.10f - Math.max(0f, sL) * 0.26f);
            mp.rightLegOffZ = Mth.lerp(w, mp.rightLegOffZ, -Math.max(0f, sL) * 2.6f);
        }
    }

    /**
     * Victim interactive response during rescue:
     * - Rolls chest open upward on the floor so teammate treats chest/ribs rather than backpack/spine
     * - Subtle pain/compression flinch synced with treatment beats
     * - Right arm lifts up at p > 0.76 to clasp rescuer's forearm before pull-up!
     */
    private static void blendRescueTreatmentPose(
            MutablePose mp, FallStyle style, int side, float treatW, float pct,
            float claspW, float rescueYawOffDeg, boolean medkit) {
        // Compression / bandage-tighten reactive pulse on victim's chest
        float flinch = 0f;
        if (medkit) {
            float p1 = (float) Math.exp(-Math.pow((pct - 0.44f) / 0.07f, 2));
            float p2 = (float) Math.exp(-Math.pow((pct - 0.66f) / 0.07f, 2));
            flinch = Math.max(p1, p2 * 0.8f);
        } else if (pct > 0.16f && pct < 0.82f) {
            float cyc = ((pct - 0.16f) / 0.66f) * 4.0f;
            float frac = cyc - Mth.floor(cyc);
            flinch = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 3) * 0.85f;
        }

        if (style.isReclined()) {
            float targetPitch = (style == FallStyle.WALL_SLUMP) ? -0.84f : -1.48f;
            mp.torsoPitchRad = Mth.lerp(treatW, mp.torsoPitchRad, targetPitch + flinch * 0.06f);
            mp.torsoRollDeg = Mth.lerp(treatW, mp.torsoRollDeg, 0.0f);
            mp.spineRollDeg = Mth.lerp(treatW, mp.spineRollDeg, 0.0f);
            mp.pelvisY = Mth.lerp(treatW, mp.pelvisY, 0.125f + flinch * 0.014f);
        } else {
            // Log-roll smoothly from 74 deg side-lying to 152 deg open-chest supine on the floor!
            mp.torsoPitchRad = Mth.lerp(treatW, mp.torsoPitchRad, 1.50f - flinch * 0.05f);
            mp.spineRollDeg = Mth.lerp(treatW, mp.spineRollDeg, side * 152.0f);
            mp.pelvisY = Mth.lerp(treatW, mp.pelvisY, 0.135f + flinch * 0.014f);
        }

        // Turn head toward kneeling teammate
        float lookRad = Mth.clamp(rescueYawOffDeg * Mth.DEG_TO_RAD * 0.65f, -0.85f, 0.85f);
        mp.headYRot = Mth.lerp(treatW, mp.headYRot, lookRad);
        mp.headXRot = Mth.lerp(treatW, mp.headXRot, (style.isReclined() ? 0.28f : -0.20f) - flinch * 0.12f);

        // Open clutching arm slightly so rescuer has clear access to chest, then reach up to clasp wrist!
        float openArmX = style.isReclined() ? -0.36f : 0.36f;
        float claspArmX = style.isReclined() ? -1.36f : 1.24f;
        mp.rightArmXRot = Mth.lerp(claspW, Mth.lerp(treatW, mp.rightArmXRot, openArmX), claspArmX);
        mp.rightArmYRot = Mth.lerp(claspW, Mth.lerp(treatW, mp.rightArmYRot, -0.28f), -0.14f);
        mp.rightArmZRot = Mth.lerp(treatW, mp.rightArmZRot, 0.22f * (1.0f - claspW));
    }

    /**
     * Supine dragging pose:
     * - Collar grip: reclined face-up at -56 deg while shoulders hoist off carpet and boots trail forward
     * - Ankle grip: supine face-up (-83 deg) while ankles hoist up to ~0.46m into dragger's hands!
     */
    private static void blendSupineDragPose(
            MutablePose mp, boolean collar, float dragLift, float cycles, float heave, float speedFactor, boolean active) {
        float sway = active ? Mth.sin(cycles * Mth.PI) * 0.045f * speedFactor : 0f;
        mp.lateralX = Mth.lerp(dragLift, mp.lateralX, sway);
        mp.spineRollDeg = Mth.lerp(dragLift, mp.spineRollDeg, Mth.sin(cycles * Mth.PI) * 6.0f * speedFactor);
        mp.torsoYawDeg = Mth.lerp(dragLift, mp.torsoYawDeg, Mth.sin(cycles * Mth.PI) * 3.2f);
        mp.rootBackShift = Mth.lerp(dragLift, mp.rootBackShift, -0.36f);
        mp.rightLegOffY = Mth.lerp(dragLift, mp.rightLegOffY, 0f);
        mp.rightLegOffZ = Mth.lerp(dragLift, mp.rightLegOffZ, 0f);
        mp.leftLegOffY = Mth.lerp(dragLift, mp.leftLegOffY, 0f);
        mp.leftLegOffZ = Mth.lerp(dragLift, mp.leftLegOffZ, 0f);

        if (collar) {
            // Collar / under-arm drag: shoulders lifted off floor, heels scraping forward
            float targetPitch = -0.98f + heave * 0.04f;
            mp.torsoPitchRad = Mth.lerp(dragLift, mp.torsoPitchRad, targetPitch);
            mp.pelvisY = Mth.lerp(dragLift, mp.pelvisY, 0.16f + heave * 0.018f);
            mp.headXRot = Mth.lerp(dragLift, mp.headXRot, 0.34f);
            mp.headYRot = Mth.lerp(dragLift, mp.headYRot, sway * 2.5f);

            // Arms dangle down heavily toward carpet beside ribs
            mp.leftArmXRot = Mth.lerp(dragLift, mp.leftArmXRot, 0.54f);
            mp.rightArmXRot = Mth.lerp(dragLift, mp.rightArmXRot, 0.52f);
            mp.leftArmYRot = Mth.lerp(dragLift, mp.leftArmYRot, 0.08f);
            mp.rightArmYRot = Mth.lerp(dragLift, mp.rightArmYRot, -0.08f);
            mp.leftArmZRot = Mth.lerp(dragLift, mp.leftArmZRot, -0.24f);
            mp.rightArmZRot = Mth.lerp(dragLift, mp.rightArmZRot, 0.24f);

            float keepBootsFlat = -1.50f - mp.torsoPitchRad;
            mp.leftLegXRot = Mth.lerp(dragLift, mp.leftLegXRot, keepBootsFlat);
            mp.rightLegXRot = Mth.lerp(dragLift, mp.rightLegXRot, keepBootsFlat);
            mp.leftLegZRot = Mth.lerp(dragLift, mp.leftLegZRot, -0.10f);
            mp.rightLegZRot = Mth.lerp(dragLift, mp.rightLegZRot, 0.10f);
        } else {
            // Ankle drag: back slides on carpet while boots hoist up to ~0.46m into dragger's hands!
            float targetPitch = -1.48f;
            mp.torsoPitchRad = Mth.lerp(dragLift, mp.torsoPitchRad, targetPitch);
            mp.pelvisY = Mth.lerp(dragLift, mp.pelvisY, 0.22f + heave * 0.022f);
            mp.headXRot = Mth.lerp(dragLift, mp.headXRot, 0.42f);

            // Right arm clutches chest, left arm trails on carpet
            mp.rightArmXRot = Mth.lerp(dragLift, mp.rightArmXRot, -0.86f);
            mp.rightArmYRot = Mth.lerp(dragLift, mp.rightArmYRot, -0.58f);
            mp.leftArmXRot = Mth.lerp(dragLift, mp.leftArmXRot, 0.14f);
            mp.leftArmZRot = Mth.lerp(dragLift, mp.leftArmZRot, -0.48f);

            // Lift ankles upward (+forward & +up): world leg angle = -1.92 rad (35 deg above horizontal!)
            float hoistedWorldLeg = -1.92f - heave * 0.07f;
            float targetLegX = hoistedWorldLeg - mp.torsoPitchRad;
            mp.leftLegXRot = Mth.lerp(dragLift, mp.leftLegXRot, targetLegX);
            mp.rightLegXRot = Mth.lerp(dragLift, mp.rightLegXRot, targetLegX);
            mp.leftLegZRot = Mth.lerp(dragLift, mp.leftLegZRot, -0.07f);
            mp.rightLegZRot = Mth.lerp(dragLift, mp.rightLegZRot, 0.07f);
        }
    }

    /**
     * 4-Beat Biomechanical Pull-Up Stand-Up (RISING, 1.35s = 27 ticks):
     * Beat 1 (0.00..0.30): Left hand plants behind hip pushing torso up from flat supine to seated; right arm clasps rescuer!
     * Beat 2 (0.30..0.64): Tucks into a one-knee lunge (front knee raised, rear leg folded) as rescuer heaves!
     * Beat 3 (0.64..0.88): Drives off front leg to standing with forward momentum stumble; hands unclasp
     * Beat 4 (0.88..1.00): Settles into WEAK rib-guard stance with zero snap
     */
    private static BodyPose evalFourBeatRisingPose(
            PlayerDownedState downed, FallStyle style, int side, float fallYaw, float partialTick) {
        float sp = downed.getRiseProgress(partialTick);
        float wSit = smoothstep(0.0f, 0.32f, sp);
        float wKneel = smoothstep(0.26f, 0.64f, sp);
        float wStand = smootherstep(0.56f, 0.96f, sp);
        float claspW = 1.0f - smoothstep(0.60f, 0.78f, sp);

        // Pelvis height: flat floor (0.125) -> seated (0.26) -> one-knee lunge (0.50) -> standing (LEG_L = 0.703)
        float p1 = Mth.lerp(wSit, 0.125f, 0.26f);
        float p2 = Mth.lerp(wKneel, p1, 0.50f);
        float pelvisY = Mth.lerp(wStand, p2, LEG_L);

        // Torso pitch: flat supine (-1.46) -> upright seated (-0.10) -> forward lunge lean (+0.34) -> weak stance (+0.09)
        float t1 = Mth.lerp(wSit, -1.46f, -0.10f);
        float t2 = Mth.lerp(wKneel, t1, 0.34f);
        float torsoPitchRad = Mth.lerp(wStand, t2, 0.09f);

        float torsoRollDeg = Mth.sin(sp * Mth.PI) * -5.2f * (1.0f - wStand * 0.8f);
        float spineRollDeg = Mth.lerp(wSit, -8.0f, 0.0f);
        float torsoYawDeg = Mth.sin(sp * Mth.PI) * 5.0f * (1.0f - wStand);
        float rootBackShift = Mth.lerp(wStand, Mth.lerp(wKneel, -0.38f, -0.10f), 0.0f);
        float lateralX = Mth.sin(sp * Mth.PI) * 0.035f * (1.0f - wStand);

        // Head: looks at rescuer during pull, dips slightly during lunge effort, lifts to weak forward gaze
        float headX = Mth.lerp(wStand, Mth.lerp(wKneel, 0.30f, 0.24f), 0.10f);
        float headY = Mth.lerp(wStand, 0.18f * (1.0f - wKneel), 0.0f);
        float headZ = Mth.sin(sp * Mth.PI) * 0.08f * (1.0f - wStand);

        // Right arm: reaches forward/up clasping rescuer's forearm (0..70%), then tucks onto wounded ribs!
        float rArmX = Mth.lerp(1.0f - claspW, -1.28f + wKneel * 0.24f, -0.52f);
        float rArmY = Mth.lerp(1.0f - claspW, -0.14f, -0.38f);
        float rArmZ = Mth.lerp(1.0f - claspW, 0.05f, -0.08f);

        // Left arm: pushes off floor beside hip -> braces on front thigh during lunge -> relaxes to side
        float l1 = Mth.lerp(wSit, 0.22f, 0.48f);
        float l2 = Mth.lerp(wKneel, l1, -0.56f);
        float lArmX = Mth.lerp(wStand, l2, 0.04f);
        float lArmY = Mth.lerp(wStand, 0.24f * wKneel, 0.0f);
        float lArmZ = Mth.lerp(wStand, Mth.lerp(wKneel, -0.42f, -0.10f), -0.05f);

        // Asymmetric one-knee lunge legs!
        float lungeEnv = wKneel * (1.0f - wStand);
        float sitLegBase = -1.46f - torsoPitchRad;
        float lLegX = Mth.lerp(wStand, Mth.lerp(wKneel, sitLegBase, -0.68f - torsoPitchRad * 0.4f), 0.0f);
        float lLegOffY = -3.8f * lungeEnv;
        float lLegOffZ = -3.4f * lungeEnv;
        float rLegX = Mth.lerp(wStand, Mth.lerp(wKneel, sitLegBase - 0.15f, 0.92f - torsoPitchRad * 0.5f), 0.0f);
        float rLegOffY = -1.2f * wSit * (1.0f - wStand);
        float rLegOffZ = 1.8f * lungeEnv;

        MutablePose mp = new MutablePose();
        mp.pelvisY = pelvisY;
        mp.torsoPitchRad = torsoPitchRad;
        mp.torsoYawDeg = torsoYawDeg;
        mp.torsoRollDeg = torsoRollDeg;
        mp.spineRollDeg = spineRollDeg;
        mp.rootBackShift = rootBackShift;
        mp.lateralX = lateralX;
        mp.headXRot = headX;
        mp.headYRot = headY;
        mp.headZRot = headZ;
        mp.leftArmXRot = lArmX;
        mp.leftArmYRot = lArmY;
        mp.leftArmZRot = lArmZ;
        mp.rightArmXRot = rArmX;
        mp.rightArmYRot = rArmY;
        mp.rightArmZRot = rArmZ;
        mp.leftLegXRot = lLegX;
        mp.leftLegYRot = -0.06f * (1f - wStand);
        mp.leftLegZRot = -0.05f * (1f - wStand);
        mp.leftLegOffY = lLegOffY;
        mp.leftLegOffZ = lLegOffZ;
        mp.rightLegXRot = rLegX;
        mp.rightLegYRot = 0.06f * (1f - wStand);
        mp.rightLegZRot = 0.05f * (1f - wStand);
        mp.rightLegOffY = rLegOffY;
        mp.rightLegOffZ = rLegOffZ;

        float rootY = solveGroundedHullRootY(mp, 1.0f - smoothstep(0.15f, 0.55f, sp));
        return mp.toBodyPose(style, side, fallYaw, 1.0f, 0f, 0f, 0f, 0f, 0f, claspW, 0f, 0f, rootY);
    }

    // =========================================================================
    // 3. EXACT 3D MATRIX COORDINATE & MULTI-POINT HULL FLOOR CONTACT SOLVER
    // =========================================================================

    private static float evalPointYNoRoot(MutablePose mp, float px, float py, float pz) {
        float x = -px * PX;
        float y = (24.016f - py) * PX;
        float z = pz * PX;
        float sr = mp.spineRollDeg * Mth.DEG_TO_RAD;
        float cosSr = Mth.cos(sr);
        float sinSr = Mth.sin(sr);
        float x1 = x * cosSr + z * sinSr;
        float z1 = -x * sinSr + z * cosSr;
        float tr = mp.torsoRollDeg * Mth.DEG_TO_RAD;
        float y2 = x1 * Mth.sin(tr) + y * Mth.cos(tr);
        float tp = -mp.torsoPitchRad;
        return y2 * Mth.cos(tp) - z1 * Mth.sin(tp);
    }

    private static float evalLimbPointYNoRoot(
            MutablePose mp, float pivX, float pivY, float pivZ,
            float xRot, float yRot, float zRot,
            float lx, float ly, float lz, float padRadius) {
        float cx = Mth.cos(xRot), sx = Mth.sin(xRot);
        float y1 = ly * cx - lz * sx;
        float z1 = ly * sx + lz * cx;
        float cy = Mth.cos(yRot), sy = Mth.sin(yRot);
        float x2 = lx * cy + z1 * sy;
        float z2 = -lx * sy + z1 * cy;
        float cz = Mth.cos(zRot), sz = Mth.sin(zRot);
        float x3 = x2 * cz - y1 * sz;
        float y3 = x2 * sz + y1 * cz;
        return evalPointYNoRoot(mp, pivX + x3, pivY + y3, pivZ + z2) - padRadius;
    }

    /**
     * Computes exact {@code rootY} by sampling the physical 3D hull corners of torso, head, arms, and legs:
     * 1. Prevents any shoulder, elbow, hand, skull, knee, or boot from ever clipping underground ({@code Y < 0.006m}).
     * 2. Pulls floating mid-air rest poses flush onto the floor ({@code Y = 0.008m + floorBounceY}) once grounded!
     */
    private static float solveGroundedHullRootY(MutablePose mp, float groundLockWeight) {
        float naturalPelvisY = LEG_L * Mth.cos(mp.torsoPitchRad);
        float rootY = mp.pelvisY - naturalPelvisY;

        float minNoRoot = Float.POSITIVE_INFINITY;
        // 1. Torso 8 physical voxel corners (x in [-3.9, 3.9], y in [0.5, 11.8], z in [-1.95, 1.95])
        float[] tXs = {-3.9f, 3.9f};
        float[] tYs = {0.5f, 11.8f};
        float[] tZs = {-1.95f, 1.95f};
        for (float tx : tXs) {
            for (float ty : tYs) {
                for (float tz : tZs) {
                    minNoRoot = Math.min(minNoRoot, evalPointYNoRoot(mp, tx, ty, tz));
                }
            }
        }
        // 2. Head physical sphere/box (8x8x8 around (0, -4, 0))
        minNoRoot = Math.min(minNoRoot, evalLimbPointYNoRoot(
                mp, 0f, 0f, 0f, mp.headXRot, mp.headYRot, mp.headZRot, 0f, -4.0f, 0f, 3.85f * PX));

        // 3. Left & Right elbows and wrists (4x12x4 arms)
        float limbPad = 1.85f * PX;
        minNoRoot = Math.min(minNoRoot, evalLimbPointYNoRoot(
                mp, 5.0f, 2.0f, 0f, mp.leftArmXRot, mp.leftArmYRot, mp.leftArmZRot, 0f, 4.5f, 0f, limbPad));
        minNoRoot = Math.min(minNoRoot, evalLimbPointYNoRoot(
                mp, 5.0f, 2.0f, 0f, mp.leftArmXRot, mp.leftArmYRot, mp.leftArmZRot, 0f, 9.6f, 0f, limbPad));
        minNoRoot = Math.min(minNoRoot, evalLimbPointYNoRoot(
                mp, -5.0f, 2.0f, 0f, mp.rightArmXRot, mp.rightArmYRot, mp.rightArmZRot, 0f, 4.5f, 0f, limbPad));
        minNoRoot = Math.min(minNoRoot, evalLimbPointYNoRoot(
                mp, -5.0f, 2.0f, 0f, mp.rightArmXRot, mp.rightArmYRot, mp.rightArmZRot, 0f, 9.6f, 0f, limbPad));

        // 4. Left & Right knees and boot soles (10.15 + 1.85 = 12.00 px -> 0.000m when standing upright!)
        minNoRoot = Math.min(minNoRoot, evalLimbPointYNoRoot(
                mp, 1.9f, 12.0f + mp.leftLegOffY, mp.leftLegOffZ,
                mp.leftLegXRot, mp.leftLegYRot, mp.leftLegZRot, 0f, 5.8f, 0f, limbPad));
        minNoRoot = Math.min(minNoRoot, evalLimbPointYNoRoot(
                mp, 1.9f, 12.0f + mp.leftLegOffY, mp.leftLegOffZ,
                mp.leftLegXRot, mp.leftLegYRot, mp.leftLegZRot, 0f, 10.15f, 0f, limbPad));
        minNoRoot = Math.min(minNoRoot, evalLimbPointYNoRoot(
                mp, -1.9f, 12.0f + mp.rightLegOffY, mp.rightLegOffZ,
                mp.rightLegXRot, mp.rightLegYRot, mp.rightLegZRot, 0f, 5.8f, 0f, limbPad));
        minNoRoot = Math.min(minNoRoot, evalLimbPointYNoRoot(
                mp, -1.9f, 12.0f + mp.rightLegOffY, mp.rightLegOffZ,
                mp.rightLegXRot, mp.rightLegYRot, mp.rightLegZRot, 0f, 10.15f, 0f, limbPad));

        float desiredFloorY = 0.006f + mp.floorBounceY;
        float minWithRoot = minNoRoot + rootY;
        if (minWithRoot < desiredFloorY) {
            // Hard floor anti-clipping (plus physical floor-referenced impact bounce!)
            rootY += (desiredFloorY - minWithRoot);
        } else if (groundLockWeight > 0.001f && minWithRoot > desiredFloorY + 0.004f) {
            // Eliminate mid-air floating so downed bodies always rest flush on the carpet
            rootY -= (minWithRoot - desiredFloorY) * groundLockWeight;
        }
        return Mth.clamp(rootY, -0.55f, 0.55f);
    }

    /**
     * Evaluates local {@code +Z} (exact distance along backward axis toward rear wall before {@code rootBackShift})
     * mirroring {@code spineRoll -> torsoRoll -> -torsoPitch -> torsoYaw} 1:1 with {@link #modelPixelToWorld}.
     */
    private static float evalPointZNoShift(MutablePose mp, float px, float py, float pz) {
        float x0 = -px * PX;
        float y0 = (24.016f - py) * PX;
        float z0 = pz * PX;

        float sr = mp.spineRollDeg * Mth.DEG_TO_RAD;
        float cosSr = Mth.cos(sr);
        float sinSr = Mth.sin(sr);
        float x1 = x0 * cosSr + z0 * sinSr;
        float z1 = -x0 * sinSr + z0 * cosSr;

        float tr = mp.torsoRollDeg * Mth.DEG_TO_RAD;
        float cosTr = Mth.cos(tr);
        float sinTr = Mth.sin(tr);
        float x2 = x1 * cosTr - y0 * sinTr;
        float y2 = x1 * sinTr + y0 * cosTr;

        float tp = -mp.torsoPitchRad;
        float z3 = y2 * Mth.sin(tp) + z1 * Mth.cos(tp);

        float ty = mp.torsoYawDeg * Mth.DEG_TO_RAD;
        return -x2 * Mth.sin(ty) + z3 * Mth.cos(ty);
    }

    private static float evalLimbPointZNoShift(
            MutablePose mp, float pivX, float pivY, float pivZ,
            float xRot, float yRot, float zRot,
            float lx, float ly, float lz) {
        float cx = Mth.cos(xRot), sx = Mth.sin(xRot);
        float y1 = ly * cx - lz * sx;
        float z1 = ly * sx + lz * cx;
        float cy = Mth.cos(yRot), sy = Mth.sin(yRot);
        float x2 = lx * cy + z1 * sy;
        float z2 = -lx * sy + z1 * cy;
        float cz = Mth.cos(zRot), sz = Mth.sin(zRot);
        float x3 = x2 * cz - y1 * sz;
        float y3 = x2 * sz + y1 * cz;
        return evalPointZNoShift(mp, pivX + x3, pivY + y3, pivZ + z2);
    }

    /**
     * Computes exact {@code [minFrontZ, maxBackZ]} bounds across all 8 corners of the head+hat layer,
     * all 8 corners of the torso+jacket, and all 8 corners of both arms+sleeves.
     */
    private static void computeUpperHullZBoundsNoShift(MutablePose mp, float[] outMinMax) {
        float minZ = Float.POSITIVE_INFINITY;
        float maxZ = Float.NEGATIVE_INFINITY;

        // 1. All 8 corners of Head + Hat layer (8x8x8 + 0.65px outer margin around pivot (0, 0, 0))
        float[] hXs = {-4.65f, 4.65f};
        float[] hYs = {-8.65f, 0.55f};
        float[] hZs = {-4.65f, 4.65f};
        for (float hx : hXs) {
            for (float hy : hYs) {
                for (float hz : hZs) {
                    float z = evalLimbPointZNoShift(mp, 0f, 0f, 0f, mp.headXRot, mp.headYRot, mp.headZRot, hx, hy, hz);
                    if (z < minZ) minZ = z;
                    if (z > maxZ) maxZ = z;
                }
            }
        }

        // 2. All 8 corners of Torso + Jacket layer
        float[] tXs = {-4.30f, 4.30f};
        float[] tYs = {-0.30f, 12.30f};
        float[] tZs = {-2.40f, 2.40f};
        for (float tx : tXs) {
            for (float ty : tYs) {
                for (float tz : tZs) {
                    float z = evalPointZNoShift(mp, tx, ty, tz);
                    if (z < minZ) minZ = z;
                    if (z > maxZ) maxZ = z;
                }
            }
        }

        // 3. Left & Right Shoulders / Elbows / Wrists
        float[] aYs = {-2.25f, 10.25f};
        float[] aZs = {-2.25f, 2.25f};
        float[] lXs = {-1.25f, 3.25f};
        float[] rXs = {-3.25f, 1.25f};
        for (float ay : aYs) {
            for (float az : aZs) {
                for (float lx : lXs) {
                    float zl = evalLimbPointZNoShift(mp, 5.0f, 2.0f, 0f, mp.leftArmXRot, mp.leftArmYRot, mp.leftArmZRot, lx, ay, az);
                    if (zl < minZ) minZ = zl;
                    if (zl > maxZ) maxZ = zl;
                }
                for (float rx : rXs) {
                    float zr = evalLimbPointZNoShift(mp, -5.0f, 2.0f, 0f, mp.rightArmXRot, mp.rightArmYRot, mp.rightArmZRot, rx, ay, az);
                    if (zr < minZ) minZ = zr;
                    if (zr > maxZ) maxZ = zr;
                }
            }
        }

        outMinMax[0] = minZ;
        outMinMax[1] = maxZ;
    }

    private static float probeLiveWallDist(Player player, float partialTick, float fallYawDeg, boolean behind, float maxRange) {
        if (player == null || player.level() == null) {
            return Float.POSITIVE_INFINITY;
        }
        double ox = Mth.lerp(partialTick, player.xo, player.getX());
        double oy = Mth.lerp(partialTick, player.yo, player.getY());
        double oz = Mth.lerp(partialTick, player.zo, player.getZ());

        float yawRad = fallYawDeg * Mth.DEG_TO_RAD;
        double dirX = behind ? Mth.sin(yawRad) : -Mth.sin(yawRad);
        double dirZ = behind ? -Mth.cos(yawRad) : Mth.cos(yawRad);
        double rightX = -Mth.cos(yawRad);
        double rightZ = -Mth.sin(yawRad);

        double[] heights = {0.32, 0.95};
        double[] latOffsets = {0.0, -0.24, 0.24};
        float best = Float.POSITIVE_INFINITY;

        for (double h : heights) {
            for (double lat : latOffsets) {
                Vec3 start = new Vec3(ox + rightX * lat, oy + h, oz + rightZ * lat);
                Vec3 end = new Vec3(start.x + dirX * maxRange, start.y, start.z + dirZ * maxRange);
                BlockHitResult hit = player.level().clip(
                        new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                if (hit.getType() == HitResult.Type.BLOCK && hit.getDirection().getAxis().isHorizontal()) {
                    float along = (float) ((hit.getLocation().x - start.x) * dirX + (hit.getLocation().z - start.z) * dirZ);
                    if (along > 0.05f && along < best) {
                        best = along;
                    }
                }
            }
        }
        return best;
    }

    /**
     * Locks {@code WALL_SLUMP} upper back / occiput flush against the wall surface (zero penetration, zero clamp cutoff!)
     * and prevents head/shoulder clipping into nearby walls for all downed styles.
     */
    private static void solveWallClearanceBackShift(
            MutablePose mp, Player player, float partialTick,
            FallStyle style, float fallYawDeg, float recordedWallDist,
            float u, float crawlWeight, float dragLift) {
        float[] zBounds = new float[2];
        computeUpperHullZBoundsNoShift(mp, zBounds);
        float minFrontZ = zBounds[0];
        float maxBackZ = zBounds[1];

        if (style == FallStyle.WALL_SLUMP) {
            float liveRear = probeLiveWallDist(player, partialTick, fallYawDeg, true, 1.35f);
            float effectiveWallDist = Math.min(Mth.clamp(recordedWallDist, 0.24f, 0.90f), liveRear);
            float flushShift = (effectiveWallDist - 0.045f) - maxBackZ;
            float wallLock = smoothstep(0.0f, 0.18f, u) * (1.0f - Mth.clamp(crawlWeight * 1.5f + dragLift * 1.5f, 0f, 1f));
            mp.rootBackShift = Mth.lerp(wallLock, mp.rootBackShift, flushShift);
            // Hard wall barrier at every frame u in [0, 1] so head/hat can NEVER sink into the wall!
            if (maxBackZ + mp.rootBackShift > effectiveWallDist - 0.040f) {
                mp.rootBackShift = (effectiveWallDist - 0.040f) - maxBackZ;
            }
            return;
        }

        if (player != null && dragLift < 0.5f) {
            float liveRear = probeLiveWallDist(player, partialTick, fallYawDeg, true, 1.40f);
            if (liveRear < 1.40f && maxBackZ + mp.rootBackShift > liveRear - 0.045f) {
                mp.rootBackShift = (liveRear - 0.045f) - maxBackZ;
            }
            float liveFront = probeLiveWallDist(player, partialTick, fallYawDeg, false, 1.40f);
            if (liveFront < 1.40f && minFrontZ + mp.rootBackShift < -(liveFront - 0.045f)) {
                mp.rootBackShift = -(liveFront - 0.045f) - minFrontZ;
            }
        }
    }

    /**
     * Exact 1:1 mirror of {@code DownedPlayerRendererMixin.setupRotations} + {@code LivingEntityRenderer}
     * converting any {@code PlayerModel} pixel coordinate {@code (px, py, pz)} into 3D world space!
     */
    public static Vec3 modelPixelToWorld(Vec3 entityOrigin, BodyPose bp, float px, float py, float pz) {
        Vector3f v = new Vector3f(-px * PX, (24.016f - py) * PX, pz * PX);
        v.rotateY(bp.spineRollDeg() * Mth.DEG_TO_RAD);
        v.rotateZ(bp.torsoRollDeg() * Mth.DEG_TO_RAD);
        v.rotateX(-bp.torsoPitchRad());
        v.rotateY(bp.torsoYawDeg() * Mth.DEG_TO_RAD);
        v.add(bp.lateralX(), bp.rootY(), bp.rootBackShift());
        v.rotateY((180.0f - bp.fallYawDeg()) * Mth.DEG_TO_RAD);
        return entityOrigin.add(v.x, v.y, v.z);
    }

    /**
     * Transforms a point {@code (lx, ly, lz)} in a limb's local pixel space around pivot {@code (pivX, pivY, pivZ)}
     * with vanilla Euler rotations {@code (xRot, yRot, zRot)} directly into 3D world space.
     */
    public static Vec3 limbPointToWorld(
            Vec3 entityOrigin, BodyPose bp,
            float pivX, float pivY, float pivZ,
            float xRot, float yRot, float zRot,
            float lx, float ly, float lz) {
        Vector3f loc = new Vector3f(lx, ly, lz);
        loc.rotateX(xRot);
        loc.rotateY(yRot);
        loc.rotateZ(zRot);
        return modelPixelToWorld(entityOrigin, bp, pivX + loc.x, pivY + loc.y, pivZ + loc.z);
    }

    private static Vec3 clampAboveFloor(Vec3 pt, double floorY, double minClearance) {
        return pt.y < floorY + minClearance ? new Vec3(pt.x, floorY + minClearance, pt.z) : pt;
    }

    public static WorldAnchors computeVictimAnchors(Player victim, float partialTick) {
        PlayerDownedState downed = victim.getData(ModAttachments.PLAYER_DOWNED);
        BodyPose bp = computeVictimBodyPose(victim, downed, partialTick);

        double ex = Mth.lerp(partialTick, victim.xOld, victim.getX());
        double ey = Mth.lerp(partialTick, victim.yOld, victim.getY());
        double ez = Mth.lerp(partialTick, victim.zOld, victim.getZ());
        Vec3 origin = new Vec3(ex, ey, ez);

        float yawRad = (bp.fallYawDeg() + bp.torsoYawDeg() * 0.5f) * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yawRad), 0.0, Mth.cos(yawRad));
        Vec3 right = new Vec3(-Mth.cos(yawRad), 0.0, -Mth.sin(yawRad));

        Vec3 pelvis = clampAboveFloor(modelPixelToWorld(origin, bp, 0f, 12.0f, 0f), ey, 0.08);
        Vec3 torsoMid = clampAboveFloor(modelPixelToWorld(origin, bp, 0f, 6.0f, 0f), ey, 0.10);
        Vec3 chestWound = clampAboveFloor(modelPixelToWorld(origin, bp, -0.8f, 4.8f, -2.2f), ey, 0.14);
        Vec3 leftShoulder = clampAboveFloor(modelPixelToWorld(origin, bp, 5.0f, 2.0f, 0f), ey, 0.10);
        Vec3 rightShoulder = clampAboveFloor(modelPixelToWorld(origin, bp, -5.0f, 2.0f, 0f), ey, 0.10);

        Vec3 headCenter = clampAboveFloor(
                limbPointToWorld(origin, bp, 0f, 0f, 0f, bp.headXRot(), bp.headYRot(), bp.headZRot(), 0f, -4.0f, 0f),
                ey, 0.20);
        Vec3 eyeWorld = clampAboveFloor(
                limbPointToWorld(origin, bp, 0f, 0f, 0f, bp.headXRot(), bp.headYRot(), bp.headZRot(), 0f, -4.2f, -3.6f),
                ey, 0.22);

        Vec3 leftWrist = clampAboveFloor(
                limbPointToWorld(origin, bp, 5.0f, 2.0f, 0f,
                        bp.leftArmXRot(), bp.leftArmYRot(), bp.leftArmZRot(), 0f, 9.5f, 0f),
                ey, 0.06);
        Vec3 rightWrist = clampAboveFloor(
                limbPointToWorld(origin, bp, -5.0f, 2.0f, 0f,
                        bp.rightArmXRot(), bp.rightArmYRot(), bp.rightArmZRot(), 0f, 9.5f, 0f),
                ey, 0.06);
        Vec3 claspHand = clampAboveFloor(
                limbPointToWorld(origin, bp, -5.0f, 2.0f, 0f,
                        bp.rightArmXRot(), bp.rightArmYRot(), bp.rightArmZRot(), 0f, 8.2f, 0f),
                ey, 0.18);

        Vec3 leftAnkle = clampAboveFloor(
                limbPointToWorld(origin, bp, 1.9f, 12.0f + bp.leftLegOffY(), bp.leftLegOffZ(),
                        bp.leftLegXRot(), bp.leftLegYRot(), bp.leftLegZRot(), 0f, 11.2f, 0f),
                ey, 0.08);
        Vec3 rightAnkle = clampAboveFloor(
                limbPointToWorld(origin, bp, -1.9f, 12.0f + bp.rightLegOffY(), bp.rightLegOffZ(),
                        bp.rightLegXRot(), bp.rightLegYRot(), bp.rightLegZRot(), 0f, 11.2f, 0f),
                ey, 0.08);

        // Floor position right beside victim's ribs/hip for placing the openable 3D Medkit!
        Vec3 medkitSide = right.scale(0.42 * bp.side());
        Player rescuer = downed.getRescuerUuid() != null ? victim.level().getPlayerByUUID(downed.getRescuerUuid()) : null;
        if (rescuer != null) {
            Vec3 toResc = new Vec3(rescuer.getX() - torsoMid.x, 0.0, rescuer.getZ() - torsoMid.z);
            if (toResc.lengthSqr() > 0.02) {
                Vec3 dirToResc = toResc.normalize();
                Vec3 perp = new Vec3(-dirToResc.z, 0.0, dirToResc.x);
                medkitSide = dirToResc.scale(0.38).add(perp.scale(0.28));
            }
        }
        Vec3 medkitFloorPos = new Vec3(torsoMid.x + medkitSide.x, ey + 0.075, torsoMid.z + medkitSide.z);

        Vec3 ankleGripLeft = leftAnkle.add(0.0, 0.03, 0.0);
        Vec3 ankleGripRight = rightAnkle.add(0.0, 0.03, 0.0);
        Vec3 collarGripLeft = leftShoulder.add(0.0, 0.04, 0.0);
        Vec3 collarGripRight = rightShoulder.add(0.0, 0.04, 0.0);

        return new WorldAnchors(
                origin, forward, right, pelvis, torsoMid, chestWound,
                leftShoulder, rightShoulder, headCenter, eyeWorld,
                leftWrist, rightWrist, claspHand, medkitFloorPos,
                leftAnkle, rightAnkle,
                ankleGripLeft, ankleGripRight, collarGripLeft, collarGripRight
        );
    }

    private static final class MutablePose {
        float pelvisY = LEG_L;
        float floorBounceY = 0f;
        float torsoPitchRad = 0f;
        float torsoYawDeg = 0f;
        float torsoRollDeg = 0f;
        float spineRollDeg = 0f;
        float rootBackShift = 0f;
        float lateralX = 0f;

        float headXRot = 0f, headYRot = 0f, headZRot = 0f;
        float leftArmXRot = 0f, leftArmYRot = 0f, leftArmZRot = 0f;
        float rightArmXRot = 0f, rightArmYRot = 0f, rightArmZRot = 0f;
        float leftLegXRot = 0f, leftLegYRot = 0f, leftLegZRot = 0f, leftLegOffY = 0f, leftLegOffZ = 0f;
        float rightLegXRot = 0f, rightLegYRot = 0f, rightLegZRot = 0f, rightLegOffY = 0f, rightLegOffZ = 0f;

        BodyPose toBodyPose(
                FallStyle style, int side, float fallYaw, float u, float breath, float gasp,
                float crawlW, float crawlPhase, float treatW, float claspW, float dragHeave, float dragLift, float rootY) {
            return new BodyPose(
                    style, side, fallYaw, u, breath, gasp, crawlW, crawlPhase, treatW, claspW, dragHeave, dragLift,
                    torsoPitchRad, torsoYawDeg, torsoRollDeg, spineRollDeg, rootY, rootBackShift, lateralX,
                    headXRot, headYRot, headZRot,
                    leftArmXRot, leftArmYRot, leftArmZRot,
                    rightArmXRot, rightArmYRot, rightArmZRot,
                    leftLegXRot, leftLegYRot, leftLegZRot, leftLegOffY, leftLegOffZ,
                    rightLegXRot, rightLegYRot, rightLegZRot, rightLegOffY, rightLegOffZ
            );
        }
    }
}
