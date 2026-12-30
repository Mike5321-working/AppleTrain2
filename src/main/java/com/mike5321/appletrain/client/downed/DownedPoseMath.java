package com.mike5321.appletrain.client.downed;

import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Shared V8 rigid 6-part Minecraft kinematics & world-space anchor solver.
 * Guarantees exact 1:1 alignment across 3P body rendering, 3P limb poses,
 * 1P world-anchored straight arms, 3D Medkit placement, and camera choreography.
 */
public final class DownedPoseMath {
    public static final float FALL_DURATION_SEC = 0.86f;
    public static final float FLOOR_EYE_Y = 0.16f;
    public static final float FINAL_ROLL_DEG = 17.0f;
    public static final float FINAL_PITCH_DEG = 3.0f;
    public static final float FORWARD_DIST = 1.0f;
    public static final float PRONE_CENTER_SHIFT = 0.82f;

    // Vanilla scaled player proportions (PlayerRenderer scale = 0.9375)
    public static final float LEG_L = 0.703f;
    public static final float TORSO_MID_H = 1.055f;
    public static final float SHOULDER_H = 1.289f;
    public static final float HEAD_H = 1.56f;

    private DownedPoseMath() {
    }

    public record BodyPose(
            float fallYawDeg,
            float u,
            float wStag,
            float wDrop,
            float wSlam,
            float chestBounce,
            float headLag,
            float breath,
            float gaspLift,
            float torsoPitchRad,
            float torsoYawDeg,
            float torsoRollDeg,
            float rootY,
            float rootBackShift,
            float lateralX,
            float leftLegXRot,
            float rightLegXRot,
            float leftLegZRot,
            float rightLegZRot,
            float dragHeave,
            float dragLift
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
            Vec3 leftShoulder,
            Vec3 rightShoulder,
            Vec3 headCenter,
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
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /**
     * Evaluates V8's weighted forward collapse, ankle/collar drag hoist, smooth carpet drop,
     * and grounded rising body pose for a victim player.
     */
    public static BodyPose computeVictimBodyPose(Player player, PlayerDownedState downed, float partialTick) {
        float fallYaw = downed.getFallYaw();

        if (downed.isDowned()) {
            float tSec = (downed.getDownedTicks() + partialTick) / 20.0f;
            float u = Mth.clamp(tSec / FALL_DURATION_SEC, 0f, 1f);
            float td = Math.max(0f, tSec - FALL_DURATION_SEC);

            float wStag = smoothstep(0.0f, 0.22f, u);
            float wDrop = (float) Math.pow(smoothstep(0.16f, 0.78f, u), 1.48);
            float wSlam = smoothstep(0.76f, 1.00f, u);
            float chestBounce = (u > 0.78f && u < 0.99f)
                    ? Mth.sin(((u - 0.78f) / 0.21f) * Mth.PI) * (1f - (u - 0.78f) / 0.21f) * 0.062f
                    : 0f;
            float headLag = (u > 0.84f && u < 1.0f)
                    ? Mth.sin(((u - 0.84f) / 0.16f) * Mth.PI) * 0.24f
                    : 0f;
            float breath = (u >= 1.0f) ? Mth.sin(td * 1.65f) : 0f;
            float gaspLift = (u >= 1.0f) ? downed.clientGaspBoost * 0.045f : 0f;

            float dragLift = downed.getClientDragLift(partialTick);
            boolean collar = downed.isBeingDragged() ? downed.isDragCollarGrip() : downed.clientLastDragCollar;
            float cycles = downed.getClientDragCycles(partialTick);
            float frac = cycles - Mth.floor(cycles);
            float speedFactor = Mth.clamp(downed.clientDragSpeed / 1.45f, 0f, 1.25f);
            float dragHeave = downed.isBeingDragged()
                    ? (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 1.45) * Math.max(0.25f, speedFactor)
                    : 0f;

            // Smooth carpet drop bounce after drag release
            float dropBounce = 0f;
            if (!downed.isBeingDragged() && downed.getDragDropTicks() > 0) {
                float dr = Mth.clamp(1.0f - (downed.getDragDropTicks() - partialTick) / 12.0f, 0f, 1f);
                dropBounce = Mth.sin(Mth.clamp((dr - 0.55f) / 0.45f, 0f, 1f) * Mth.PI) * (1f - dr) * 0.055f;
            }

            float torsoPitchRad;
            float pelvisY;
            float torsoYawDeg;
            float torsoRollDeg;
            float rootBackShift;
            float lateralX;
            float lLegXRot;
            float rLegXRot;
            float lLegZRot;
            float rLegZRot;

            if (dragLift > 0.01f && u >= 0.95f) {
                // Dragging or smooth drag-drop settling (interpolates seamlessly with prone rest at dragLift == 0)
                float swayX = downed.isBeingDragged() ? Mth.sin(cycles * Mth.PI) * 0.05f * speedFactor : 0f;
                lateralX = swayX;
                rootBackShift = PRONE_CENTER_SHIFT;
                torsoYawDeg = Mth.lerp(dragLift, 2.8f, Mth.sin(cycles * Mth.PI) * 2.4f);

                if (!collar) {
                    // ANKLE GRIP: chest stays heavy on carpet while heels rise cleanly to ~0.44m!
                    torsoPitchRad = Mth.lerp(dragLift, 1.54f, 1.61f);
                    pelvisY = Mth.lerp(dragLift, 0.135f, 0.22f) + dragHeave * 0.020f + dropBounce * 0.5f;
                    torsoRollDeg = Mth.lerp(dragLift, 4.0f, Mth.sin(cycles * Mth.PI) * 4.5f * Math.max(0.25f, speedFactor) + 2.2f);
                    // Positive xRot lifts legs UPWARD away from floor into dragger's hands (y ~ 0.46m)!
                    float ankleLiftRad = 0.32f * dragLift + dragHeave * 0.06f;
                    lLegXRot = ankleLiftRad;
                    rLegXRot = ankleLiftRad;
                    lLegZRot = Mth.lerp(dragLift, -0.16f, -0.07f);
                    rLegZRot = Mth.lerp(dragLift, 0.06f, 0.07f);
                } else {
                    // COLLAR GRIP: shoulders hoist ~29 deg off carpet while boots trail flat on carpet!
                    torsoPitchRad = Mth.lerp(dragLift, 1.54f, 1.06f) - dragHeave * 0.04f;
                    pelvisY = Mth.lerp(dragLift, 0.135f, 0.20f) + dragHeave * 0.016f + dropBounce * 0.5f;
                    torsoRollDeg = Mth.lerp(dragLift, 4.0f, Mth.sin(cycles * Mth.PI) * 3.5f * Math.max(0.25f, speedFactor));
                    // Positive xRot keeps boots trailing flat along carpet (total world angle ~ 1.54 rad)
                    float keepFlatRad = Math.max(0f, 1.54f - torsoPitchRad);
                    lLegXRot = keepFlatRad;
                    rLegXRot = keepFlatRad;
                    lLegZRot = -0.10f;
                    rLegZRot = 0.10f;
                }
            } else {
                // V8 Weighted Vanilla 6-Part Forward Fall & Prone Rest
                pelvisY = Mth.lerp(wDrop, Mth.lerp(wStag, LEG_L, 0.62f), 0.135f)
                        + chestBounce * 0.48f + breath * 0.009f + dropBounce * 0.5f;
                torsoPitchRad = Mth.lerp((float) Math.pow(wDrop, 0.88), Mth.lerp(wStag, 0.04f, 0.44f), 1.54f)
                        - chestBounce * 1.15f - breath * 0.022f - gaspLift * 1.3f;
                torsoYawDeg = (Mth.sin(smoothstep(0.0f, 0.70f, u) * Mth.PI) * 0.20f + wDrop * 0.05f) * Mth.RAD_TO_DEG;
                torsoRollDeg = (Mth.sin(smoothstep(0.0f, 0.84f, u) * Mth.PI) * 0.16f + wSlam * 0.07f) * Mth.RAD_TO_DEG;
                lateralX = Mth.sin(wStag * Mth.PI) * 0.045f + wDrop * 0.02f;
                rootBackShift = Mth.lerp(wDrop, -0.05f * wStag, PRONE_CENTER_SHIFT);

                // Ground-clearance leg kinematics: boots stay planted during stagger & glide smoothly onto carpet
                float floorOff = Mth.lerp(wDrop, 0.0f, 0.125f);
                float minBackPitch = (float) Math.acos(Mth.clamp((pelvisY - floorOff) / LEG_L, 0.0f, 1.0f));
                float worldLegBack = Math.max(minBackPitch, Mth.lerp(wDrop, 0.0f, 1.54f));
                float stagSep = wStag * (1.0f - wDrop);
                // Relative to body tilted by torsoPitchRad: negative xRot swings leg forward toward vertical!
                lLegXRot = -(torsoPitchRad - worldLegBack) - stagSep * 0.24f;
                rLegXRot = -(torsoPitchRad - worldLegBack) + stagSep * 0.26f;
                lLegZRot = -0.16f * wDrop;
                rLegZRot = 0.06f * wDrop;
            }

            // Solve exact rootY so pelvis lands at exact pelvisY above floor
            float rootY = Math.max(0.0f, pelvisY - LEG_L * Mth.cos(torsoPitchRad));
            return new BodyPose(
                    fallYaw, u, wStag, wDrop, wSlam, chestBounce, headLag, breath, gaspLift,
                    torsoPitchRad, torsoYawDeg, torsoRollDeg, rootY, rootBackShift, lateralX,
                    lLegXRot, rLegXRot, lLegZRot, rLegZRot, dragHeave, dragLift
            );
        }

        if (downed.isRising()) {
            float sp = downed.getRiseProgress(partialTick);
            float rise = smoothstep(0.0f, 1.0f, sp);
            float pelvisY = Mth.lerp((float) Math.pow(rise, 0.85), 0.135f, LEG_L);
            float torsoPitchRad = Mth.lerp((float) Math.pow(rise, 0.90), 1.54f, 0.08f);
            float torsoRollDeg = Mth.sin(sp * Mth.PI) * -5.8f;
            float torsoYawDeg = Mth.lerp(Mth.sin(sp * Mth.PI), 2.8f, 5.7f) * (1f - rise * 0.85f);
            float rootBackShift = Mth.lerp(rise, PRONE_CENTER_SHIFT, 0.0f);
            float lateralX = Mth.sin(sp * Mth.PI) * 0.03f;

            float floorOff = Mth.lerp(rise, 0.125f, 0.0f);
            float backAng = (float) Math.acos(Mth.clamp((pelvisY - floorOff) / LEG_L, 0.0f, 1.0f));
            float lLegXRot = -(torsoPitchRad - backAng * (1.0f - rise * 0.15f));
            float rLegXRot = -(torsoPitchRad - backAng);
            float lLegZRot = Mth.lerp(rise, -0.16f, -0.03f);
            float rLegZRot = Mth.lerp(rise, 0.06f, 0.03f);
            float rootY = Math.max(0.0f, pelvisY - LEG_L * Mth.cos(torsoPitchRad));

            return new BodyPose(
                    fallYaw, 1.0f, 1.0f, 1.0f - rise, 1.0f - rise, 0f, 0f, 0f, 0f,
                    torsoPitchRad, torsoYawDeg, torsoRollDeg, rootY, rootBackShift, lateralX,
                    lLegXRot, rLegXRot, lLegZRot, rLegZRot, 0f, 0f
            );
        }

        // Standing / Weak fallback
        return new BodyPose(
                player.getYRot(), 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
                0.08f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f
        );
    }

    /**
     * Computes exact world-space 3D coordinates of a victim's torso, shoulders, head, ankles,
     * and straight-arm physical grip anchors so 1P & 3P arms press directly onto the target with zero gap.
     */
    public static WorldAnchors computeVictimAnchors(Player victim, float partialTick) {
        PlayerDownedState downed = victim.getData(ModAttachments.PLAYER_DOWNED);
        BodyPose bp = computeVictimBodyPose(victim, downed, partialTick);

        double ex = Mth.lerp(partialTick, victim.xo, victim.getX());
        double ey = Mth.lerp(partialTick, victim.yo, victim.getY());
        double ez = Mth.lerp(partialTick, victim.zo, victim.getZ());
        Vec3 origin = new Vec3(ex, ey, ez);

        float yawRad = (bp.fallYawDeg() + bp.torsoYawDeg() * 0.5f) * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yawRad), 0.0, Mth.cos(yawRad));
        // Player's right side when facing forward: F x Up = (-cos, 0, -sin)
        Vec3 right = new Vec3(-Mth.cos(yawRad), 0.0, -Mth.sin(yawRad));
        Vec3 up = new Vec3(0.0, 1.0, 0.0);

        float sp = Mth.sin(bp.torsoPitchRad());
        float cp = Mth.cos(bp.torsoPitchRad());

        Vec3 root = origin
                .add(right.scale(bp.lateralX()))
                .add(up.scale(bp.rootY()))
                .add(forward.scale(-bp.rootBackShift()));

        Vec3 pelvis = root.add(forward.scale(LEG_L * sp)).add(up.scale(LEG_L * cp));
        Vec3 torsoMid = root.add(forward.scale(TORSO_MID_H * sp)).add(up.scale(TORSO_MID_H * cp));
        Vec3 shoulderC = root.add(forward.scale(SHOULDER_H * sp)).add(up.scale(SHOULDER_H * cp));
        Vec3 leftShoulder = shoulderC.add(right.scale(-0.30));
        Vec3 rightShoulder = shoulderC.add(right.scale(0.30));

        Vec3 headRaw = root.add(forward.scale(HEAD_H * sp)).add(up.scale(HEAD_H * cp));
        Vec3 headCenter = new Vec3(headRaw.x, Math.max(ey + 0.24, headRaw.y), headRaw.z);

        // Compute rigid straight leg ankle endpoints from pelvis using exact world leg tilt
        float lWorldAng = bp.torsoPitchRad() + bp.leftLegXRot();
        float rWorldAng = bp.torsoPitchRad() + bp.rightLegXRot();
        Vec3 lHip = pelvis.add(right.scale(-0.13));
        Vec3 rHip = pelvis.add(right.scale(0.13));
        Vec3 lAnkleRaw = lHip
                .add(forward.scale(-0.68 * Mth.sin(lWorldAng)))
                .add(up.scale(-0.68 * Mth.cos(lWorldAng)))
                .add(right.scale(-0.08 * bp.wDrop()));
        Vec3 rAnkleRaw = rHip
                .add(forward.scale(-0.68 * Mth.sin(rWorldAng)))
                .add(up.scale(-0.68 * Mth.cos(rWorldAng)))
                .add(right.scale(0.04 * bp.wDrop()));
        Vec3 leftAnkle = new Vec3(lAnkleRaw.x, Math.max(ey + 0.08, lAnkleRaw.y), lAnkleRaw.z);
        Vec3 rightAnkle = new Vec3(rAnkleRaw.x, Math.max(ey + 0.08, rAnkleRaw.y), rAnkleRaw.z);

        // Exact V8 grip anchors (boots/lower ankles vs shoulders)
        Vec3 ankleGripLeft = leftAnkle.add(right.scale(-0.02)).add(up.scale(0.03)).add(forward.scale(0.04));
        Vec3 ankleGripRight = rightAnkle.add(right.scale(0.02)).add(up.scale(0.03)).add(forward.scale(0.04));
        Vec3 collarGripLeft = leftShoulder.add(right.scale(0.03)).add(up.scale(0.05)).add(forward.scale(0.02));
        Vec3 collarGripRight = rightShoulder.add(right.scale(-0.03)).add(up.scale(0.05)).add(forward.scale(0.02));

        return new WorldAnchors(
                origin, forward, right, pelvis, torsoMid,
                leftShoulder, rightShoulder, headCenter,
                leftAnkle, rightAnkle,
                ankleGripLeft, ankleGripRight, collarGripLeft, collarGripRight
        );
    }
}
