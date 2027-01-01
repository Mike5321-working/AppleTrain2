package com.mike5321.appletrain.client.downed;

import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.player.PlayerDownedState.FallStyle;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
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
    public static final float FALL_DURATION_SEC = 0.92f;
    public static final float FLOOR_EYE_Y = 0.24f;
    public static final float FINAL_ROLL_DEG = 14.0f;
    public static final float FINAL_PITCH_DEG = 6.0f;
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

            float breath = (u >= 0.85f) ? Mth.sin(td * 1.85f) * smoothstep(0.85f, 1.0f, u) : 0f;
            float gasp = (u >= 0.90f) ? downed.clientGaspBoost : 0f;
            float agonyPulse = (u >= 1.0f) ? (float) Math.pow(Math.max(0f, Mth.sin(td * 0.75f + 0.8f)), 4) : 0f;

            float crawlWeight = downed.getClientCrawlWeight(partialTick) * smoothstep(0.90f, 1.0f, u);
            float crawlPhase = downed.getClientCrawlPhase(partialTick);
            float treatWeight = downed.getClientRescueTreatWeight(partialTick) * smoothstep(0.85f, 1.0f, u);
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
                dropBounce = Mth.sin(Mth.clamp((dr - 0.50f) / 0.50f, 0f, 1f) * Mth.PI) * (1f - dr) * 0.055f;
            }

            // 1. Evaluate base FallStyle multi-stage collapse & agony idle
            MutablePose mp = new MutablePose();
            switch (style) {
                case WALL_SLUMP -> evalWallSlump(mp, u, td, side, downed.getWallBackDist(), breath, gasp, agonyPulse);
                case KNEE_COLLAPSE_SIDE -> evalKneeCollapseSide(mp, u, td, side, breath, gasp, agonyPulse);
                case POISON_CLUTCH -> evalPoisonClutch(mp, u, td, side, breath, gasp, agonyPulse);
                case BACK_SLUMP -> evalBackSlump(mp, u, td, side, breath, gasp, agonyPulse);
            }
            mp.pelvisY += dropBounce * 0.55f;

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
            if (dragLift > 0.005f && u >= 0.85f) {
                blendSupineDragPose(mp, collar, dragLift, dragCycles, dragHeave, speedFactor, downed.isBeingDragged());
            }

            float rootY = solveGroundedRootY(mp.pelvisY, mp.torsoPitchRad, mp.spineRollDeg);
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
        float limp = smoothstep(0.0f, 1.0f, deathRelax) * smoothstep(0.65f, 1.0f, u);
        if (limp > 0.001f) {
            if (style == FallStyle.WALL_SLUMP) {
                mp.torsoPitchRad = Mth.lerp(limp, mp.torsoPitchRad, -0.44f);
                mp.torsoRollDeg = Mth.lerp(limp, mp.torsoRollDeg, side * 19.0f);
                mp.headXRot = Mth.lerp(limp, mp.headXRot, 0.72f);
                mp.headYRot = Mth.lerp(limp, mp.headYRot, side * 0.35f);
                mp.headZRot = Mth.lerp(limp, mp.headZRot, side * 0.32f);
                mp.rightArmXRot = Mth.lerp(limp, mp.rightArmXRot, 0.14f);
                mp.rightArmYRot = Mth.lerp(limp, mp.rightArmYRot, 0.12f);
                mp.rightArmZRot = Mth.lerp(limp, mp.rightArmZRot, 0.34f);
                mp.leftArmXRot = Mth.lerp(limp, mp.leftArmXRot, 0.18f);
                mp.leftArmZRot = Mth.lerp(limp, mp.leftArmZRot, -0.36f);
                mp.rightLegOffY = Mth.lerp(limp, mp.rightLegOffY, 0f);
                mp.rightLegOffZ = Mth.lerp(limp, mp.rightLegOffZ, 0f);
                mp.rightLegXRot = Mth.lerp(limp, mp.rightLegXRot, -1.48f - mp.torsoPitchRad);
            } else if (style == FallStyle.BACK_SLUMP) {
                // Fully flat supine dead sprawl (arms open outward on floor, head rolled limp to one side)
                mp.torsoPitchRad = Mth.lerp(limp, mp.torsoPitchRad, -1.48f);
                mp.spineRollDeg = Mth.lerp(limp, mp.spineRollDeg, side * 8.0f);
                mp.pelvisY = Mth.lerp(limp, mp.pelvisY, 0.125f);
                mp.headXRot = Mth.lerp(limp, mp.headXRot, -0.10f);
                mp.headYRot = Mth.lerp(limp, mp.headYRot, side * 0.68f);
                mp.headZRot = Mth.lerp(limp, mp.headZRot, side * 0.22f);
                mp.rightArmXRot = Mth.lerp(limp, mp.rightArmXRot, 0.18f);
                mp.rightArmYRot = Mth.lerp(limp, mp.rightArmYRot, 0.0f);
                mp.rightArmZRot = Mth.lerp(limp, mp.rightArmZRot, 0.85f);
                mp.leftArmXRot = Mth.lerp(limp, mp.leftArmXRot, 0.12f);
                mp.leftArmYRot = Mth.lerp(limp, mp.leftArmYRot, 0.0f);
                mp.leftArmZRot = Mth.lerp(limp, mp.leftArmZRot, -0.72f);
                mp.rightLegOffY = Mth.lerp(limp, mp.rightLegOffY, 0f);
                mp.rightLegOffZ = Mth.lerp(limp, mp.rightLegOffZ, 0f);
                mp.rightLegXRot = Mth.lerp(limp, mp.rightLegXRot, -1.50f - mp.torsoPitchRad);
                mp.leftLegXRot = Mth.lerp(limp, mp.leftLegXRot, -1.50f - mp.torsoPitchRad);
            } else {
                // KNEE_COLLAPSE_SIDE / POISON_CLUTCH -> slack face-sideways slump, arms limp on floor
                mp.torsoPitchRad = Mth.lerp(limp, mp.torsoPitchRad, 1.46f);
                mp.spineRollDeg = Mth.lerp(limp, mp.spineRollDeg, side * 34.0f);
                mp.pelvisY = Mth.lerp(limp, mp.pelvisY, 0.13f);
                mp.headXRot = Mth.lerp(limp, mp.headXRot, 0.18f);
                mp.headYRot = Mth.lerp(limp, mp.headYRot, side * 0.62f);
                mp.headZRot = Mth.lerp(limp, mp.headZRot, side * 0.25f);
                mp.rightArmXRot = Mth.lerp(limp, mp.rightArmXRot, -0.55f);
                mp.rightArmYRot = Mth.lerp(limp, mp.rightArmYRot, 0.0f);
                mp.rightArmZRot = Mth.lerp(limp, mp.rightArmZRot, 0.48f);
                mp.leftArmXRot = Mth.lerp(limp, mp.leftArmXRot, -1.95f);
                mp.leftArmYRot = Mth.lerp(limp, mp.leftArmYRot, 0.0f);
                mp.leftArmZRot = Mth.lerp(limp, mp.leftArmZRot, -0.52f);
                mp.rightLegOffY = Mth.lerp(limp, mp.rightLegOffY, 0f);
                mp.rightLegOffZ = Mth.lerp(limp, mp.rightLegOffZ, 0f);
            }
        }

        float rootY = solveGroundedRootY(mp.pelvisY, mp.torsoPitchRad, mp.spineRollDeg);
        return mp.toBodyPose(style, side, fallYaw, u, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, rootY);
    }

    // =========================================================================
    // 1. FOUR BIOMECHANICAL FALL & AGONY KEYFRAME EVALUATORS
    // =========================================================================

    /**
     * Style 0 — BACK_SLUMP (Front hit / gunshot / blast):
     * Beat 1 (0..0.24): Chest impact snap backward + right hand clutches wound
     * Beat 2 (0.24..0.78): Knees give out, hips drop onto carpet, leans back onto left forearm
     * Beat 3 (0.78..1.00): Settles semi-supine (-64 deg), right arm clutching chest, right leg drawn up
     */
    private static void evalBackSlump(
            MutablePose mp, float u, float td, int side, float breath, float gasp, float agony) {
        float wHit = smoothstep(0.0f, 0.24f, u);
        float wDrop = (float) Math.pow(smoothstep(0.18f, 0.80f, u), 1.38);
        float wSettle = smoothstep(0.76f, 1.0f, u);
        float impactBounce = (u > 0.76f && u < 0.98f)
                ? Mth.sin(((u - 0.76f) / 0.22f) * Mth.PI) * (1f - (u - 0.76f) / 0.22f) * 0.055f : 0f;

        mp.pelvisY = Mth.lerp(wDrop, Mth.lerp(wHit, LEG_L, 0.58f), 0.145f) + impactBounce + breath * 0.008f;
        mp.torsoPitchRad = Mth.lerp(wDrop, Mth.lerp(wHit, 0.0f, -0.34f), -1.12f)
                + impactBounce * 0.9f + breath * 0.028f + gasp * 0.09f;
        mp.torsoYawDeg = side * (Mth.sin(wHit * Mth.PI) * 9.0f + wDrop * 5.5f);
        mp.torsoRollDeg = side * Mth.lerp(wDrop, 3.0f * wHit, 7.5f);
        mp.spineRollDeg = -18.0f * wDrop; // Leans slightly onto bracing left arm
        mp.rootBackShift = Mth.lerp(wDrop, 0.08f * wHit, -0.34f);
        mp.lateralX = side * 0.04f * wDrop;

        // Head: snaps back on gunshot, then tilts forward looking down chest toward corridor
        float snapBack = -Mth.sin(Mth.clamp(u / 0.24f, 0f, 1f) * Mth.PI) * 0.34f;
        mp.headXRot = snapBack + Mth.lerp(wDrop, 0.05f, 0.62f) - gasp * 0.18f + breath * 0.035f;
        mp.headYRot = Mth.sin(td * 0.55f) * 0.08f * wSettle - 0.10f * wDrop;
        mp.headZRot = 0.14f * wSettle;

        // Right arm: clutches bleeding chest/ribs tightly, trembling with gasps & agony
        float clutchTight = wHit * (1.0f + agony * 0.08f + gasp * 0.12f);
        mp.rightArmXRot = Mth.lerp(wHit, 0.0f, -0.94f) - agony * 0.08f;
        mp.rightArmYRot = Mth.lerp(wHit, 0.0f, -0.66f);
        mp.rightArmZRot = Mth.lerp(wHit, 0.0f, -0.18f) * clutchTight;

        // Left arm: reaches back to catch fall -> props body up behind/beside left hip on carpet
        mp.leftArmXRot = Mth.lerp(wDrop, -0.35f * wHit, 0.74f);
        mp.leftArmYRot = Mth.lerp(wDrop, 0.15f * wHit, 0.24f);
        mp.leftArmZRot = Mth.lerp(wDrop, -0.52f * wHit, -0.38f);

        // Legs: left leg stretched out on carpet; right leg drawn up at hip in wounded asymmetry
        float flatWorldPitch = -1.48f;
        float baseLegX = Mth.lerp(wDrop, 0.16f * wHit, flatWorldPitch - mp.torsoPitchRad);
        mp.leftLegXRot = baseLegX;
        mp.leftLegYRot = -0.14f * wDrop;
        mp.leftLegZRot = -0.12f * wDrop;

        mp.rightLegXRot = baseLegX - 0.22f * wDrop + agony * 0.05f;
        mp.rightLegYRot = 0.20f * wDrop;
        mp.rightLegZRot = 0.16f * wDrop;
        mp.rightLegOffY = -1.9f * wDrop;
        mp.rightLegOffZ = -2.6f * wDrop;
    }

    /**
     * Style 2 — WALL_SLUMP (Near train corridor wall / compartment bulkhead):
     * Beat 1 (0..0.26): Back slams into wooden train wall
     * Beat 2 (0.26..0.82): Slides down wall with friction into a low seated slump (-33 deg)
     * Beat 3 (0.82..1.00): Chin droops heavy, right hand clutches abdomen, legs sprawled into corridor
     */
    private static void evalWallSlump(
            MutablePose mp, float u, float td, int side, float wallDist, float breath, float gasp, float agony) {
        float wSlam = smoothstep(0.0f, 0.26f, u);
        float wSlide = smootherstep(0.22f, 0.84f, u);
        float wRest = smoothstep(0.80f, 1.0f, u);

        mp.pelvisY = Mth.lerp(wSlide, Mth.lerp(wSlam, LEG_L, 0.64f), 0.155f) + breath * 0.007f;
        mp.torsoPitchRad = Mth.lerp(wSlide, Mth.lerp(wSlam, 0.0f, -0.22f), -0.56f)
                + breath * 0.025f + gasp * 0.08f;
        mp.torsoYawDeg = side * 6.0f * wSlide;
        mp.torsoRollDeg = side * 8.5f * wSlide;
        mp.spineRollDeg = side * -8.0f * wSlide;

        // Place upper back & head flush against the detected wall face while hips & boots slide out into the corridor!
        float backReach = 1.52f * Mth.sin(Math.abs(mp.torsoPitchRad)) + 0.18f;
        float flushShift = Mth.clamp(wallDist - backReach, -0.82f, 0.15f);
        mp.rootBackShift = Mth.lerp(wSlide, Mth.lerp(wSlam, 0.0f, Mth.clamp(wallDist - 0.52f, -0.35f, 0.15f)), flushShift);
        mp.lateralX = side * 0.03f * wSlide;

        // Head: jolts forward on wall impact, then hangs heavy looking out across floor
        float wallJolt = Mth.sin(Mth.clamp(u / 0.26f, 0f, 1f) * Mth.PI) * 0.28f;
        mp.headXRot = wallJolt + Mth.lerp(wSlide, 0.08f, 0.44f) - gasp * 0.16f + breath * 0.03f;
        mp.headYRot = side * 0.14f * wRest + Mth.sin(td * 0.5f) * 0.06f * wRest;
        mp.headZRot = side * 0.16f * wRest;

        // Right arm: clutches stomach/ribs wound
        mp.rightArmXRot = Mth.lerp(wSlam, 0.0f, -0.88f) - agony * 0.07f;
        mp.rightArmYRot = Mth.lerp(wSlam, 0.0f, -0.64f);
        mp.rightArmZRot = Mth.lerp(wSlam, 0.0f, -0.16f);

        // Left arm: slides down wall -> rests weakly on floor beside hip
        mp.leftArmXRot = Mth.lerp(wSlide, -0.45f * wSlam, -0.16f);
        mp.leftArmYRot = 0.12f * wSlide;
        mp.leftArmZRot = Mth.lerp(wSlide, -0.35f * wSlam, -0.32f);

        // Seated corridor legs: stretched out along floor with one knee slightly drawn up
        float seatedFlatLeg = -1.46f - mp.torsoPitchRad;
        mp.leftLegXRot = Mth.lerp(wSlide, 0.10f * wSlam, seatedFlatLeg);
        mp.leftLegYRot = -0.18f * wSlide;
        mp.leftLegZRot = -0.10f * wSlide;

        mp.rightLegXRot = Mth.lerp(wSlide, -0.12f * wSlam, seatedFlatLeg - 0.18f);
        mp.rightLegYRot = 0.22f * wSlide;
        mp.rightLegZRot = 0.14f * wSlide;
        mp.rightLegOffY = -1.6f * wSlide;
        mp.rightLegOffZ = -2.2f * wSlide;
    }

    /**
     * Style 1 — KNEE_COLLAPSE_SIDE (Backstab / rear blow / lateral bat hit):
     * Beat 1 (0..0.34): Knees buckle first! Pelvis drops to 0.34m while torso hunches clutching gut
     * Beat 2 (0.34..0.52): Brief weight-hang on knees as body tips sideways
     * Beat 3 (0.52..1.00): Side-shoulder impact -> protective lateral agony curl (64 deg spine roll!)
     */
    private static void evalKneeCollapseSide(
            MutablePose mp, float u, float td, int side, float breath, float gasp, float agony) {
        float wKnees = smoothstep(0.0f, 0.36f, u);
        float wTip = smoothstep(0.32f, 0.58f, u);
        float wSideSlam = (float) Math.pow(smoothstep(0.46f, 0.96f, u), 1.25);
        float shoulderBounce = (u > 0.80f && u < 0.99f)
                ? Mth.sin(((u - 0.80f) / 0.19f) * Mth.PI) * (1f - (u - 0.80f) / 0.19f) * 0.045f : 0f;

        // Two-beat vertical drop: standing (0.703) -> kneeling pause (0.35) -> side hip on carpet (0.165)
        float kneelY = Mth.lerp(wKnees, LEG_L, 0.35f);
        mp.pelvisY = Mth.lerp(wSideSlam, kneelY, 0.165f) + shoulderBounce + breath * 0.008f;

        // Torso hunches forward onto knees (0.52 rad), then pitches down onto side (1.30 rad)
        mp.torsoPitchRad = Mth.lerp(wSideSlam, Mth.lerp(wKnees, 0.04f, 0.52f), 1.30f)
                - shoulderBounce * 0.7f - breath * 0.024f - gasp * 0.10f;
        mp.torsoYawDeg = side * (Mth.lerp(wTip, 0f, 12.0f) - 4.0f * wSideSlam);
        mp.torsoRollDeg = side * Mth.lerp(wSideSlam, 6.0f * wTip, 10.0f);
        // True log-roll around spine so player lies on their side (64 deg), NOT face-down plank!
        mp.spineRollDeg = side * Mth.lerp(wSideSlam, 16.0f * wTip, 64.0f);
        mp.rootBackShift = Mth.lerp(wSideSlam, 0.10f * wKnees, 0.54f);
        mp.lateralX = side * (0.04f * wTip + 0.08f * wSideSlam);

        // Head: pitches down in pain on knee-buckle, then turns cheek-up off carpet
        mp.headXRot = Mth.lerp(wSideSlam, 0.36f * wKnees, 0.22f) - gasp * 0.15f;
        mp.headYRot = -side * Mth.lerp(wSideSlam, 0.12f * wTip, 0.36f) + Mth.sin(td * 0.6f) * 0.05f * wSideSlam;
        mp.headZRot = -side * 0.16f * wSideSlam;

        // Protective curled arms (zero Superman overhead stretch!):
        // Right arm wraps tightly across chest/gut wound
        mp.rightArmXRot = Mth.lerp(wKnees, 0.0f, -1.04f) - agony * 0.08f;
        mp.rightArmYRot = Mth.lerp(wKnees, 0.0f, -0.56f);
        mp.rightArmZRot = -0.14f * wKnees;

        // Left arm braces carpet in front of chest/face
        mp.leftArmXRot = Mth.lerp(wSideSlam, -0.65f * wKnees, -1.46f) + breath * 0.03f;
        mp.leftArmYRot = Mth.lerp(wSideSlam, 0.10f, 0.34f);
        mp.leftArmZRot = Mth.lerp(wSideSlam, -0.28f * wKnees, -0.22f);

        // Legs: fold back during knee-drop, then curl asymmetrically on side
        float kneeFold = Mth.sin(wKnees * Mth.PI * 0.85f) * (1.0f - wSideSlam) * 0.72f;
        mp.leftLegXRot = kneeFold - 0.18f * wSideSlam;
        mp.leftLegYRot = -0.08f * wSideSlam;
        mp.leftLegZRot = -0.12f * wSideSlam;

        mp.rightLegXRot = kneeFold - 0.42f * wSideSlam + agony * 0.06f;
        mp.rightLegYRot = 0.14f * wSideSlam;
        mp.rightLegZRot = 0.12f * wSideSlam;
        mp.rightLegOffY = -1.6f * wSideSlam;
        mp.rightLegOffZ = -2.8f * wSideSlam;
    }

    /**
     * Style 3 — POISON_CLUTCH (Poisoned cocktail / bed scorpion):
     * Beat 1 (0..0.44): Double-handed throat clutch + violent retching convulsion on knees
     * Beat 2 (0.44..1.00): Collapses sideways clutching collar, deep ragged gasps
     */
    private static void evalPoisonClutch(
            MutablePose mp, float u, float td, int side, float breath, float gasp, float agony) {
        float wChoke = smoothstep(0.0f, 0.38f, u);
        float wConvulse = (u < 0.56f) ? Mth.sin(u * 34.0f) * wChoke * (1.0f - smoothstep(0.38f, 0.56f, u)) : 0f;
        float wFall = (float) Math.pow(smoothstep(0.42f, 0.98f, u), 1.3);

        mp.pelvisY = Mth.lerp(wFall, Mth.lerp(wChoke, LEG_L, 0.40f), 0.165f) + breath * 0.010f;
        mp.torsoPitchRad = Mth.lerp(wFall, 0.64f * wChoke + wConvulse * 0.09f, 1.28f)
                - breath * 0.032f - gasp * 0.12f;
        mp.torsoYawDeg = side * (wConvulse * 8.0f + 8.0f * wFall);
        mp.torsoRollDeg = side * 9.0f * wFall;
        mp.spineRollDeg = side * Mth.lerp(wFall, 6.0f * wChoke, 58.0f);
        mp.rootBackShift = Mth.lerp(wFall, 0.08f * wChoke, 0.52f);
        mp.lateralX = side * 0.07f * wFall;

        mp.headXRot = Mth.lerp(wFall, 0.48f * wChoke + wConvulse * 0.14f, 0.26f) - gasp * 0.18f;
        mp.headYRot = -side * 0.30f * wFall + wConvulse * 0.12f;
        mp.headZRot = -side * 0.14f * wFall;

        // Both hands clutch throat during choke, right hand stays at throat while left braces carpet
        mp.rightArmXRot = Mth.lerp(wFall, -1.74f * wChoke, -1.46f) + wConvulse * 0.10f;
        mp.rightArmYRot = Mth.lerp(wFall, -0.46f * wChoke, -0.42f);
        mp.rightArmZRot = -0.12f * wChoke;

        mp.leftArmXRot = Mth.lerp(wFall, -1.70f * wChoke, -1.32f);
        mp.leftArmYRot = Mth.lerp(wFall, 0.46f * wChoke, 0.28f);
        mp.leftArmZRot = Mth.lerp(wFall, 0.12f * wChoke, -0.24f);

        float kneeBend = (1.0f - wFall) * wChoke * 0.65f;
        mp.leftLegXRot = kneeBend - 0.16f * wFall;
        mp.rightLegXRot = kneeBend - 0.38f * wFall;
        mp.rightLegOffY = -1.5f * wFall;
        mp.rightLegOffZ = -2.5f * wFall;
    }

    // =========================================================================
    // 2. PULSE CRAWLING, INTERACTIVE RESCUE TREATMENT, DRAG & 4-BEAT RISING
    // =========================================================================

    private static void blendCrawlPose(MutablePose mp, FallStyle style, int side, float w, float phase) {
        float sL = Mth.sin(phase);
        float cL = Mth.cos(phase);
        float haulSurge = Math.abs(sL);

        if (style.isReclined()) {
            // Desperate wounded semi-supine elbow/heel scoot! (Zero 180-deg flip!)
            mp.pelvisY = Mth.lerp(w, mp.pelvisY, 0.155f + haulSurge * 0.028f);
            mp.torsoPitchRad = Mth.lerp(w, mp.torsoPitchRad, -0.96f + haulSurge * 0.08f);
            mp.spineRollDeg = Mth.lerp(w, mp.spineRollDeg, -14.0f + sL * 9.0f);
            mp.headXRot = Mth.lerp(w, mp.headXRot, 0.52f - haulSurge * 0.08f);

            // Left arm plants behind & pushes/pulls along floor; right arm guards chest/pushes hip
            mp.leftArmXRot = Mth.lerp(w, mp.leftArmXRot, 0.65f + sL * 0.42f);
            mp.leftArmZRot = Mth.lerp(w, mp.leftArmZRot, -0.40f);
            mp.rightArmXRot = Mth.lerp(w, mp.rightArmXRot, -0.78f - cL * 0.22f);
            mp.rightArmYRot = Mth.lerp(w, mp.rightArmYRot, -0.52f);

            // Alternating heel dig & push
            float baseLeg = -1.46f - mp.torsoPitchRad;
            mp.leftLegXRot = Mth.lerp(w, mp.leftLegXRot, baseLeg - Math.max(0f, sL) * 0.28f);
            mp.leftLegOffZ = Mth.lerp(w, mp.leftLegOffZ, -Math.max(0f, sL) * 2.4f);
            mp.rightLegXRot = Mth.lerp(w, mp.rightLegXRot, baseLeg - Math.max(0f, -sL) * 0.28f);
            mp.rightLegOffZ = Mth.lerp(w, mp.rightLegOffZ, -Math.max(0f, -sL) * 2.4f);
        } else {
            // Forward hand-over-hand elbow haul! Rolls down from side-curl onto forearms
            mp.pelvisY = Mth.lerp(w, mp.pelvisY, 0.165f + haulSurge * 0.025f);
            mp.torsoPitchRad = Mth.lerp(w, mp.torsoPitchRad, 1.36f - haulSurge * 0.07f);
            mp.spineRollDeg = Mth.lerp(w, mp.spineRollDeg, sL * 14.0f);
            mp.torsoRollDeg = Mth.lerp(w, mp.torsoRollDeg, sL * 5.0f);
            mp.rootBackShift = Mth.lerp(w, mp.rootBackShift, 0.58f);

            mp.headXRot = Mth.lerp(w, mp.headXRot, -0.22f + haulSurge * 0.08f);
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
            mp.leftLegXRot = Mth.lerp(w, mp.leftLegXRot, -0.12f - Math.max(0f, -sL) * 0.26f);
            mp.leftLegOffZ = Mth.lerp(w, mp.leftLegOffZ, -Math.max(0f, -sL) * 2.6f);
            mp.rightLegXRot = Mth.lerp(w, mp.rightLegXRot, -0.12f - Math.max(0f, sL) * 0.26f);
            mp.rightLegOffZ = Mth.lerp(w, mp.rightLegOffZ, -Math.max(0f, sL) * 2.6f);
        }
    }

    /**
     * Victim interactive response during rescue:
     * - Rolls chest open upward so teammate treats chest/ribs rather than backpack/spine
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
            float targetPitch = (style == FallStyle.WALL_SLUMP) ? -0.64f : -1.26f;
            mp.torsoPitchRad = Mth.lerp(treatW, mp.torsoPitchRad, targetPitch + flinch * 0.06f);
            mp.spineRollDeg = Mth.lerp(treatW, mp.spineRollDeg, 0.0f);
            mp.pelvisY = Mth.lerp(treatW, mp.pelvisY, 0.145f + flinch * 0.014f);
        } else {
            // Log-roll smoothly from 64 deg side-curl to 148 deg open-chest supine! (Zero head/foot flip!)
            mp.torsoPitchRad = Mth.lerp(treatW, mp.torsoPitchRad, 1.38f - flinch * 0.05f);
            mp.spineRollDeg = Mth.lerp(treatW, mp.spineRollDeg, side * 148.0f);
            mp.pelvisY = Mth.lerp(treatW, mp.pelvisY, 0.155f + flinch * 0.014f);
        }

        // Turn head toward kneeling teammate
        float lookRad = Mth.clamp(rescueYawOffDeg * Mth.DEG_TO_RAD * 0.65f, -0.85f, 0.85f);
        mp.headYRot = Mth.lerp(treatW, mp.headYRot, lookRad);
        mp.headXRot = Mth.lerp(treatW, mp.headXRot, (style.isReclined() ? 0.36f : -0.24f) - flinch * 0.12f);

        // Open clutching arm slightly so rescuer has clear access to chest, then reach up to clasp wrist!
        float openArmX = style.isReclined() ? -0.52f : 0.42f;
        float claspArmX = style.isReclined() ? -1.28f : 1.18f;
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
            mp.pelvisY = Mth.lerp(dragLift, mp.pelvisY, 0.17f + heave * 0.018f);
            mp.headXRot = Mth.lerp(dragLift, mp.headXRot, 0.34f);
            mp.headYRot = Mth.lerp(dragLift, mp.headYRot, sway * 2.5f);

            // Arms dangle down heavily toward carpet beside ribs
            mp.leftArmXRot = Mth.lerp(dragLift, mp.leftArmXRot, 0.62f);
            mp.rightArmXRot = Mth.lerp(dragLift, mp.rightArmXRot, 0.58f);
            mp.leftArmYRot = Mth.lerp(dragLift, mp.leftArmYRot, 0.08f);
            mp.rightArmYRot = Mth.lerp(dragLift, mp.rightArmYRot, -0.08f);
            mp.leftArmZRot = Mth.lerp(dragLift, mp.leftArmZRot, -0.24f);
            mp.rightArmZRot = Mth.lerp(dragLift, mp.rightArmZRot, 0.24f);

            float keepBootsFlat = -1.48f - mp.torsoPitchRad;
            mp.leftLegXRot = Mth.lerp(dragLift, mp.leftLegXRot, keepBootsFlat);
            mp.rightLegXRot = Mth.lerp(dragLift, mp.rightLegXRot, keepBootsFlat);
            mp.leftLegZRot = Mth.lerp(dragLift, mp.leftLegZRot, -0.10f);
            mp.rightLegZRot = Mth.lerp(dragLift, mp.rightLegZRot, 0.10f);
        } else {
            // Ankle drag: back slides on carpet while boots hoist up to ~0.46m into dragger's hands!
            float targetPitch = -1.45f;
            mp.torsoPitchRad = Mth.lerp(dragLift, mp.torsoPitchRad, targetPitch);
            mp.pelvisY = Mth.lerp(dragLift, mp.pelvisY, 0.23f + heave * 0.022f);
            mp.headXRot = Mth.lerp(dragLift, mp.headXRot, 0.48f);

            // Right arm clutches chest, left arm trails on carpet
            mp.rightArmXRot = Mth.lerp(dragLift, mp.rightArmXRot, -0.86f);
            mp.rightArmYRot = Mth.lerp(dragLift, mp.rightArmYRot, -0.58f);
            mp.leftArmXRot = Mth.lerp(dragLift, mp.leftArmXRot, 0.25f);
            mp.leftArmZRot = Mth.lerp(dragLift, mp.leftArmZRot, -0.42f);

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
     * Beat 1 (0.00..0.30): Left hand plants behind hip pushing torso up to seated; right arm clasps rescuer!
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

        // Pelvis height: floor (0.15) -> seated (0.26) -> one-knee lunge (0.50) -> standing (LEG_L = 0.703)
        float p1 = Mth.lerp(wSit, 0.15f, 0.26f);
        float p2 = Mth.lerp(wKneel, p1, 0.50f);
        float pelvisY = Mth.lerp(wStand, p2, LEG_L);

        // Torso pitch: reclined (-1.05) -> upright seated (-0.12) -> forward lunge lean (+0.34) -> weak stance (+0.09)
        float t1 = Mth.lerp(wSit, -1.05f, -0.10f);
        float t2 = Mth.lerp(wKneel, t1, 0.34f);
        float torsoPitchRad = Mth.lerp(wStand, t2, 0.09f);

        float torsoRollDeg = Mth.sin(sp * Mth.PI) * -5.2f * (1.0f - wStand * 0.8f);
        float spineRollDeg = Mth.lerp(wSit, -10.0f, 0.0f);
        float torsoYawDeg = Mth.sin(sp * Mth.PI) * 5.0f * (1.0f - wStand);
        float rootBackShift = Mth.lerp(wStand, Mth.lerp(wKneel, -0.30f, -0.10f), 0.0f);
        float lateralX = Mth.sin(sp * Mth.PI) * 0.035f * (1.0f - wStand);

        // Head: looks at rescuer during pull, dips slightly during lunge effort, lifts to weak forward gaze
        float headX = Mth.lerp(wStand, Mth.lerp(wKneel, 0.30f, 0.24f), 0.10f);
        float headY = Mth.lerp(wStand, 0.18f * (1.0f - wKneel), 0.0f);
        float headZ = Mth.sin(sp * Mth.PI) * 0.08f * (1.0f - wStand);

        // Right arm: reaches forward/up clasping rescuer's forearm (0..70%), then tucks onto wounded ribs!
        float rArmX = Mth.lerp(1.0f - claspW, -1.24f + wKneel * 0.22f, -0.52f);
        float rArmY = Mth.lerp(1.0f - claspW, -0.14f, -0.38f);
        float rArmZ = Mth.lerp(1.0f - claspW, 0.05f, -0.08f);

        // Left arm: pushes off floor behind hip -> braces on front thigh during lunge -> relaxes to side
        float l1 = Mth.lerp(wSit, 0.72f, 0.52f);
        float l2 = Mth.lerp(wKneel, l1, -0.56f);
        float lArmX = Mth.lerp(wStand, l2, 0.04f);
        float lArmY = Mth.lerp(wStand, 0.24f * wKneel, 0.0f);
        float lArmZ = Mth.lerp(wStand, Mth.lerp(wKneel, -0.36f, -0.10f), -0.05f);

        // Asymmetric one-knee lunge legs!
        float lungeEnv = wKneel * (1.0f - wStand);
        float sitLegBase = -1.42f - torsoPitchRad;
        // Left leg steps forward as raised front lunge knee
        float lLegX = Mth.lerp(wStand, Mth.lerp(wKneel, sitLegBase, -0.68f - torsoPitchRad * 0.4f), 0.0f);
        float lLegOffY = -3.8f * lungeEnv;
        float lLegOffZ = -3.4f * lungeEnv;
        // Right leg tucks backward onto knee during lunge, then steps up under hip
        float rLegX = Mth.lerp(wStand, Mth.lerp(wKneel, sitLegBase - 0.15f, 0.92f - torsoPitchRad * 0.5f), 0.0f);
        float rLegOffY = -1.2f * wSit * (1.0f - wStand);
        float rLegOffZ = 1.8f * lungeEnv;

        float rootY = solveGroundedRootY(pelvisY, torsoPitchRad, spineRollDeg);
        return new BodyPose(
                style, side, fallYaw, 1.0f, 0f, 0f, 0f, 0f, 0f, claspW, 0f, 0f,
                torsoPitchRad, torsoYawDeg, torsoRollDeg, spineRollDeg, rootY, rootBackShift, lateralX,
                headX, headY, headZ,
                lArmX, lArmY, lArmZ, rArmX, rArmY, rArmZ,
                lLegX, -0.06f * (1f - wStand), -0.05f * (1f - wStand), lLegOffY, lLegOffZ,
                rLegX, 0.06f * (1f - wStand), 0.05f * (1f - wStand), rLegOffY, rLegOffZ
        );
    }

    // =========================================================================
    // 3. EXACT 3D MATRIX COORDINATE & WORLD ANCHOR SOLVER
    // =========================================================================

    private static float solveGroundedRootY(float desiredPelvisY, float torsoPitchRad, float spineRollDeg) {
        // Pelvis sits at model (0, 12, 0) -> local (0, LEG_L, 0) before XP(-torsoPitch)
        float naturalPelvisY = LEG_L * Mth.cos(torsoPitchRad);
        return Math.max(-0.45f, desiredPelvisY - naturalPelvisY);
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
