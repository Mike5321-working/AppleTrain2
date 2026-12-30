package com.mike5321.appletrain.mixin.client;

import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * 1:1 V8 rigid 6-part Minecraft limb animations for:
 * - Downed victim (grounded-boot weighted fall, flail -> reach -> sprawl, cheek turn, rescuer head-turn,
 *   breathing/gasp twitch, crawling, ankle-lift / collar-hoist drag)
 * - Rising victim (grounded boots lifting cleanly with torso)
 * - Rescuer 3P (smooth kneel_in -> treating -> lift_up lean with straight-arm 1-bone IK onto victim's back/shoulders)
 * - Dragger 3P (smooth crouch-in -> hoist -> haul -> stand-out lean with straight-arm 1-bone IK onto hoisted boots/shoulders)
 */
@Mixin(PlayerModel.class)
public abstract class DownedPlayerModelMixin<T extends LivingEntity> extends HumanoidModel<T> {
    @Shadow @Final public ModelPart leftSleeve;
    @Shadow @Final public ModelPart rightSleeve;
    @Shadow @Final public ModelPart leftPants;
    @Shadow @Final public ModelPart rightPants;
    @Shadow @Final public ModelPart jacket;

    protected DownedPlayerModelMixin(ModelPart root) {
        super(root);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void appletrain$applyDownedLimbPoses(
            T entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player)) {
            return;
        }
        // CRITICAL: Reset z-offsets for EVERY player! Vanilla HumanoidModel.setupAnim never resets body/head/arm z,
        // and all SLIM (or WIDE) players share one PlayerModel instance — without this, a crouching dragger/rescuer
        // leaks negative z-shift onto a prone victim's torso/head!
        this.body.z = 0.0f;
        this.head.z = 0.0f;
        this.leftArm.z = 0.0f;
        this.rightArm.z = 0.0f;
        this.jacket.z = 0.0f;
        this.hat.z = 0.0f;
        this.leftSleeve.z = 0.0f;
        this.rightSleeve.z = 0.0f;

        PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
        float pt = Mth.clamp(ageInTicks - player.tickCount, 0.0f, 1.0f);
        float tSec = ageInTicks / 20.0f;
        boolean modified = false;

        // =========================================================================
        // 1. DOWNED VICTIM 3P
        // =========================================================================
        if (downed.isDowned()) {
            modified = true;
            DownedPoseMath.BodyPose bp = DownedPoseMath.computeVictimBodyPose(player, downed, pt);
            float u = bp.u();
            float wStag = bp.wStag();
            float wDrop = bp.wDrop();
            float wSwing = DownedPoseMath.smoothstep(0.18f, 0.72f, u);
            float wArmSlam = DownedPoseMath.smoothstep(0.70f, 0.96f, u);
            float twitch = (u >= 1.0f)
                    ? (float) Math.pow(Math.max(0f, Mth.sin(tSec * 0.85f)), 6) * 0.08f + downed.clientGaspBoost * 0.14f
                    : 0f;

            // Grounded / hoisted straight rigid legs straight from shared DownedPoseMath solver
            float crawlAmp = (!downed.isBeingDragged() && downed.canCrawl())
                    ? Mth.clamp(limbSwingAmount * 2.5f, 0f, 1f) : 0f;
            float crawlCycle = limbSwing * 1.4f;
            this.leftLeg.xRot = bp.leftLegXRot() + Mth.sin(crawlCycle) * 0.24f * crawlAmp;
            this.rightLeg.xRot = bp.rightLegXRot() - Mth.sin(crawlCycle) * 0.24f * crawlAmp;
            this.leftLeg.zRot = bp.leftLegZRot();
            this.rightLeg.zRot = bp.rightLegZRot();

            // Head: hit whiplash -> lags chest slam -> turns sideways onto cheek, or watches rescuer
            float whiplash = -Mth.sin(Mth.clamp(u / 0.22f, 0f, 1f) * Mth.PI) * 0.28f;
            float baseHeadX = whiplash + 0.36f * wDrop - bp.headLag() + bp.breath() * 0.04f + bp.gaspLift() * 1.8f;
            float baseHeadY = -0.15f * wStag + 0.44f * bp.wSlam() + Mth.sin(tSec * 0.65f) * 0.03f;
            float baseHeadZ = 0.20f * bp.wSlam();

            float dragLift = bp.dragLift();
            boolean collar = downed.isBeingDragged() ? downed.isDragCollarGrip() : downed.clientLastDragCollar;
            if (dragLift > 0.01f) {
                float dragHeadX = collar ? Mth.lerp(dragLift, 0.36f, 0.16f) : 0.34f;
                float dragHeadY = collar ? 0.16f : 0.26f;
                float dragHeadZ = collar ? 0.10f : 0.16f;
                baseHeadX = Mth.lerp(dragLift, baseHeadX, dragHeadX);
                baseHeadY = Mth.lerp(dragLift, baseHeadY, dragHeadY);
                baseHeadZ = Mth.lerp(dragLift, baseHeadZ, dragHeadZ);
            }

            float rescueYawOff = downed.getClientRescueYawOffset(pt);
            if (downed.isBeingRescued() || Math.abs(rescueYawOff) > 0.5f) {
                float rescueRollScale = downed.getClientRescueRollScale(pt);
                float blend = Mth.clamp(1.0f - rescueRollScale, 0f, 1f);
                baseHeadY = Mth.lerp(blend, baseHeadY, rescueYawOff * Mth.DEG_TO_RAD * 0.65f + 0.22f);
                baseHeadZ *= rescueRollScale;
            }
            this.head.xRot = baseHeadX;
            this.head.yRot = baseHeadY;
            this.head.zRot = baseHeadZ;

            // Arms: V8 outward flail -> forward reach -> asymmetric flat carpet sprawl, blended smoothly into drag
            float lArmBaseX = Mth.lerp(wArmSlam, Mth.lerp(wSwing, -0.55f * wStag, -2.05f), -2.55f)
                    + Mth.sin(crawlCycle) * 0.42f * crawlAmp;
            float rArmBaseX = Mth.lerp(wArmSlam, Mth.lerp(wSwing, -0.45f * wStag, -2.15f), -2.82f - twitch)
                    - Mth.sin(crawlCycle) * 0.42f * crawlAmp;
            float lArmBaseZ = -0.42f * wArmSlam - 0.15f * wStag;
            float rArmBaseZ = 0.18f * wArmSlam + 0.15f * wStag;

            if (dragLift > 0.01f) {
                float jit = Mth.sin(tSec * 15f) * 0.04f * dragLift;
                if (!collar) {
                    // Ankle drag: straight arms trail loosely forward along carpet
                    this.leftArm.xRot = Mth.lerp(dragLift, lArmBaseX, -2.82f + jit);
                    this.rightArm.xRot = Mth.lerp(dragLift, rArmBaseX, -2.76f - jit);
                    this.leftArm.zRot = Mth.lerp(dragLift, lArmBaseZ, -0.22f);
                    this.rightArm.zRot = Mth.lerp(dragLift, rArmBaseZ, 0.22f);
                } else {
                    // Collar drag: straight arms hang limply downward toward carpet as shoulders hoist
                    this.leftArm.xRot = Mth.lerp(dragLift, lArmBaseX, -1.15f + jit);
                    this.rightArm.xRot = Mth.lerp(dragLift, rArmBaseX, -1.12f - jit);
                    this.leftArm.zRot = Mth.lerp(dragLift, lArmBaseZ, -0.16f);
                    this.rightArm.zRot = Mth.lerp(dragLift, rArmBaseZ, 0.16f);
                }
            } else {
                this.leftArm.xRot = lArmBaseX;
                this.rightArm.xRot = rArmBaseX;
                this.leftArm.zRot = lArmBaseZ;
                this.rightArm.zRot = rArmBaseZ;
            }
        }
        // =========================================================================
        // 2. RISING VICTIM 3P
        // =========================================================================
        else if (downed.isRising()) {
            modified = true;
            DownedPoseMath.BodyPose bp = DownedPoseMath.computeVictimBodyPose(player, downed, pt);
            float rise = DownedPoseMath.smoothstep(0.15f, 0.95f, downed.getRiseProgress(pt));
            this.leftLeg.xRot = bp.leftLegXRot();
            this.rightLeg.xRot = bp.rightLegXRot();
            this.leftLeg.zRot = bp.leftLegZRot();
            this.rightLeg.zRot = bp.rightLegZRot();

            this.leftArm.xRot = Mth.lerp(rise, -2.55f, 0.0f);
            this.rightArm.xRot = Mth.lerp(rise, -2.82f, 0.0f);
            this.leftArm.zRot = Mth.lerp(rise, -0.42f, 0.0f);
            this.rightArm.zRot = Mth.lerp(rise, 0.18f, 0.0f);

            this.head.xRot = Mth.lerp(rise, 0.34f, 0.05f);
            this.head.yRot = Mth.lerp(rise, 0.35f, 0.0f);
            this.head.zRot = Mth.lerp(rise, 0.16f, 0.0f);
        }
        // =========================================================================
        // 3. RESCUER 3P (Smooth kneel_in -> treating -> lift_up with straight-arm IK)
        // =========================================================================
        else if (downed.isActorInRescueVisual()) {
            modified = true;
            float kneel = downed.getActorRescueKneel(pt);
            float contact = downed.getActorRescueContact(pt);
            boolean lifting = downed.isActorLiftingUp();
            float work = downed.isRescuingSomeone() ? Mth.sin(tSec * 5.2f) : 0f;
            float workC = downed.isRescuingSomeone() ? Mth.cos(tSec * 5.2f) : 0f;

            // Pivot torso forward around hips so hips stay seamlessly sealed to straight braced legs!
            float lean = kneel * 0.92f;
            float hipShiftZ = 12.0f * Mth.sin(lean);
            float hipDropY = 12.0f * (1.0f - Mth.cos(lean));
            this.body.xRot = lean;
            this.body.y = hipDropY;
            this.body.z = -hipShiftZ;
            this.head.y = hipDropY;
            this.head.z = -hipShiftZ;
            this.head.xRot = Math.max(this.head.xRot, 0.35f * kneel);
            this.leftArm.y = 2.0f + hipDropY;
            this.leftArm.z = -hipShiftZ;
            this.rightArm.y = 2.0f + hipDropY;
            this.rightArm.z = -hipShiftZ;

            // Classic vanilla Shift-sneak braced wide straight legs (boots planted on floor)
            this.leftLeg.xRot = -0.32f * kneel;
            this.rightLeg.xRot = 0.34f * kneel;
            this.leftLeg.zRot = -0.08f * kneel;
            this.rightLeg.zRot = 0.08f * kneel;

            // Aim straight arms onto victim's back (treating) or rising shoulders (lift_up)
            UUID targetId = downed.getActorVisualRescueTargetUuid();
            Player victim = targetId != null ? player.level().getPlayerByUUID(targetId) : null;
            if (victim != null && contact > 0.01f && victim.distanceToSqr(player) <= 12.25) {
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, pt);
                float bodyYaw = Mth.rotLerp(pt, player.yBodyRotO, player.yBodyRot);
                float bodyYawRad = bodyYaw * Mth.DEG_TO_RAD;
                Vec3 aFwd = new Vec3(-Mth.sin(bodyYawRad), 0.0, Mth.cos(bodyYawRad));
                Vec3 aRight = new Vec3(-Mth.cos(bodyYawRad), 0.0, -Mth.sin(bodyYawRad));

                Vec3 targetL;
                Vec3 targetR;
                if (lifting) {
                    boolean rightIsPlus = anchors.rightShoulder().subtract(anchors.leftShoulder()).dot(aRight) >= 0.0;
                    targetL = (rightIsPlus ? anchors.leftShoulder() : anchors.rightShoulder()).add(0.0, 0.04, 0.0);
                    targetR = (rightIsPlus ? anchors.rightShoulder() : anchors.leftShoulder()).add(0.0, 0.04, 0.0);
                } else {
                    targetL = anchors.torsoMid().add(aRight.scale(-0.16)).add(0.0, 0.12 + Math.abs(work) * 0.015, 0.0);
                    targetR = anchors.torsoMid().add(aRight.scale(0.10 + work * 0.055)).add(aFwd.scale(workC * 0.045))
                            .add(0.0, 0.14 + Math.abs(work) * 0.025, 0.0);
                }
                double pelvisDip = -0.11 * kneel * 0.85;
                appletrain$aimArmAtWorld(player, pt, lean, pelvisDip, true, targetL, contact);
                appletrain$aimArmAtWorld(player, pt, lean, pelvisDip, false, targetR, contact);
            } else {
                this.leftArm.xRot = Mth.lerp(contact, this.leftArm.xRot, -1.12f + Math.abs(work) * 0.05f);
                this.leftArm.yRot = Mth.lerp(contact, this.leftArm.yRot, 0.18f);
                this.rightArm.xRot = Mth.lerp(contact, this.rightArm.xRot, -1.18f + work * 0.18f);
                this.rightArm.yRot = Mth.lerp(contact, this.rightArm.yRot, -0.18f);
            }
        }
        // =========================================================================
        // 4. DRAGGER 3P (Smooth crouch-in -> hoist -> haul -> stand-out with straight-arm IK)
        // =========================================================================
        else if (downed.isActorInDragVisual()) {
            modified = true;
            float crouch = downed.getActorDragCrouch(pt);
            float dragLean = downed.getActorDragLean(pt);
            float gripLock = downed.getActorDragGripLock(pt);
            float stepPhase = downed.getActorDragStepPhase(pt);
            float crouchFade = Mth.clamp(crouch * 2.0f, 0f, 1f);

            float lean = Mth.lerp(dragLean, 0.18f, 0.96f) * crouchFade;
            float hipShiftZ = 12.0f * Mth.sin(lean);
            float hipDropY = 12.0f * (1.0f - Mth.cos(lean));
            this.body.xRot = lean;
            this.body.y = hipDropY;
            this.body.z = -hipShiftZ;
            this.head.y = hipDropY;
            this.head.z = -hipShiftZ;
            this.head.xRot = Math.max(this.head.xRot, (0.28f + crouch * 0.18f) * crouchFade);
            this.leftArm.y = 2.0f + hipDropY;
            this.leftArm.z = -hipShiftZ;
            this.rightArm.y = 2.0f + hipDropY;
            this.rightArm.z = -hipShiftZ;

            // V8 braced drag stride straight legs
            float swing = Mth.sin(stepPhase) * 0.42f;
            this.leftLeg.xRot = -(swing * 0.48f + crouch * 0.24f);
            this.rightLeg.xRot = -(-swing * 0.48f - crouch * 0.22f);
            this.leftLeg.zRot = -0.08f * crouch;
            this.rightLeg.zRot = 0.08f * crouch;

            // Straight-arm 1-bone IK onto victim's hoisted boots or coat shoulders (non-crossing!)
            UUID targetId = downed.getActorVisualDragTargetUuid();
            Player victim = targetId != null ? player.level().getPlayerByUUID(targetId) : null;
            if (victim != null && gripLock > 0.01f && victim.distanceToSqr(player) <= 16.0) {
                boolean collar = downed.isActorVisualDragCollar();
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, pt);
                float bodyYawRad = Mth.rotLerp(pt, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
                Vec3 aRight = new Vec3(-Mth.cos(bodyYawRad), 0.0, -Mth.sin(bodyYawRad));
                Vec3 gL = anchors.gripLeft(collar);
                Vec3 gR = anchors.gripRight(collar);
                boolean rightIsPlus = gR.subtract(gL).dot(aRight) >= 0.0;
                Vec3 targetL = rightIsPlus ? gL : gR;
                Vec3 targetR = rightIsPlus ? gR : gL;

                float stepBob = Math.abs(Mth.sin(stepPhase)) * 0.032f * Mth.clamp(crouch * 1.4f, 0f, 1f);
                double pelvisDip = -0.11 * crouch + stepBob;
                appletrain$aimArmAtWorld(player, pt, lean, pelvisDip, true, targetL, gripLock);
                appletrain$aimArmAtWorld(player, pt, lean, pelvisDip, false, targetR, gripLock);
            } else {
                this.leftArm.xRot = Mth.lerp(gripLock, this.leftArm.xRot, -0.88f);
                this.rightArm.xRot = Mth.lerp(gripLock, this.rightArm.xRot, -0.88f);
                this.leftArm.yRot = 0.08f * gripLock;
                this.rightArm.yRot = -0.08f * gripLock;
            }
        }

        if (modified) {
            this.hat.copyFrom(this.head);
            this.jacket.copyFrom(this.body);
            this.leftSleeve.copyFrom(this.leftArm);
            this.rightSleeve.copyFrom(this.rightArm);
            this.leftPants.copyFrom(this.leftLeg);
            this.rightPants.copyFrom(this.rightLeg);
        }
    }

    /**
     * Exact 1-bone straight-arm analytical IK aiming a 3P player's arm directly at {@code targetWorld}
     * with zero gimbal lock across the entire 360-degree sphere.
     */
    @Unique
    private void appletrain$aimArmAtWorld(
            Player actor, float pt, float torsoLean, double pelvisDip,
            boolean isLeft, Vec3 targetWorld, float weight) {
        double ax = Mth.lerp(pt, actor.xo, actor.getX());
        double ay = Mth.lerp(pt, actor.yo, actor.getY());
        double az = Mth.lerp(pt, actor.zo, actor.getZ());
        float bodyYawRad = Mth.rotLerp(pt, actor.yBodyRotO, actor.yBodyRot) * Mth.DEG_TO_RAD;
        Vec3 aFwd = new Vec3(-Mth.sin(bodyYawRad), 0.0, Mth.cos(bodyYawRad));
        Vec3 aRight = new Vec3(-Mth.cos(bodyYawRad), 0.0, -Mth.sin(bodyYawRad));

        // Exact world position of actor's leaned shoulder socket (matches hip-anchored torso pivot)
        double shFwd = 0.703 * Mth.sin(torsoLean);
        double shY = 0.703 + 0.586 * Mth.cos(torsoLean) + pelvisDip;
        double shSide = isLeft ? -0.30 : 0.30;
        Vec3 shWorld = new Vec3(ax, ay + shY, az)
                .add(aFwd.scale(shFwd))
                .add(aRight.scale(shSide));

        Vec3 dir = targetWorld.subtract(shWorld);
        double len = dir.length();
        if (len < 0.05) {
            return;
        }
        // Project into PlayerModel space: +X = actor left (-aRight), +Y = down (-up), -Z = forward (aFwd)
        float ux = (float) (-dir.dot(aRight) / len);
        float uy = (float) (-dir.y / len);
        float uz = (float) (-dir.dot(aFwd) / len);

        float aimX = -(float) Math.acos(Mth.clamp(uy, -1.0f, 1.0f));
        float aimY = (float) Math.atan2(-ux, -uz);

        ModelPart arm = isLeft ? this.leftArm : this.rightArm;
        arm.xRot = Mth.lerp(weight, arm.xRot, aimX);
        arm.yRot = Mth.lerp(weight, arm.yRot, aimY);
        arm.zRot = Mth.lerp(weight, arm.zRot, 0.0f);
    }
}
