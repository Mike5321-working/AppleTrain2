package com.mike5321.appletrain.mixin.client;

import com.mike5321.appletrain.client.cold.ColdClientController;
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
 * Pure vanilla 6-part multi-stage keyframe limb poses:
 * - Downed victim (directional/wall-adaptive collapse, chest-clutch, drawn-up knee, pulse crawl, supine drag)
 * - Rising victim (4-beat floor-plant -> one-knee lunge -> clasped forearm pull-up -> weak rib-guard)
 * - Rescuer 3P (true asymmetric one-knee kneel, 3-beat floor-medkit / stacked-hand CPR choreography, counterweight pull-up)
 * - Dragger 3P (low hauling crouch + straight-arm 1-bone IK onto hoisted ankles or collar)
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
        // Reset pivot offsets for every player so shared SLIM/WIDE PlayerModel singletons never leak onto healthy players
        this.body.y = 0.0f;
        this.body.z = 0.0f;
        this.head.y = 0.0f;
        this.head.z = 0.0f;
        this.leftArm.y = 2.0f;
        this.leftArm.z = 0.0f;
        this.rightArm.y = 2.0f;
        this.rightArm.z = 0.0f;
        this.leftLeg.y = 12.0f;
        this.leftLeg.z = 0.0f;
        this.rightLeg.y = 12.0f;
        this.rightLeg.z = 0.0f;
        this.jacket.y = 0.0f;
        this.jacket.z = 0.0f;
        this.hat.y = 0.0f;
        this.hat.z = 0.0f;
        this.leftSleeve.y = 2.0f;
        this.leftSleeve.z = 0.0f;
        this.rightSleeve.y = 2.0f;
        this.rightSleeve.z = 0.0f;
        this.leftPants.y = 12.0f;
        this.leftPants.z = 0.0f;
        this.rightPants.y = 12.0f;
        this.rightPants.z = 0.0f;

        PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
        float pt = Mth.clamp(ageInTicks - player.tickCount, 0.0f, 1.0f);
        float tSec = ageInTicks / 20.0f;
        boolean modified = false;

        // =========================================================================
        // 1. DOWNED OR 4-BEAT RISING VICTIM 3P
        // =========================================================================
        if (downed.isDowned() || downed.isRising()) {
            modified = true;
            DownedPoseMath.BodyPose bp = DownedPoseMath.computeVictimBodyPose(player, downed, pt);

            this.head.xRot = bp.headXRot();
            this.head.yRot = bp.headYRot();
            this.head.zRot = bp.headZRot();

            this.leftArm.xRot = bp.leftArmXRot();
            this.leftArm.yRot = bp.leftArmYRot();
            this.leftArm.zRot = bp.leftArmZRot();

            this.rightArm.xRot = bp.rightArmXRot();
            this.rightArm.yRot = bp.rightArmYRot();
            this.rightArm.zRot = bp.rightArmZRot();

            this.leftLeg.xRot = bp.leftLegXRot();
            this.leftLeg.yRot = bp.leftLegYRot();
            this.leftLeg.zRot = bp.leftLegZRot();
            this.leftLeg.y = 12.0f + bp.leftLegOffY();
            this.leftLeg.z = bp.leftLegOffZ();

            this.rightLeg.xRot = bp.rightLegXRot();
            this.rightLeg.yRot = bp.rightLegYRot();
            this.rightLeg.zRot = bp.rightLegZRot();
            this.rightLeg.y = 12.0f + bp.rightLegOffY();
            this.rightLeg.z = bp.rightLegOffZ();
        }
        // =========================================================================
        // 2. WEAK POST-REVIVE RIB-GUARD 3P
        // =========================================================================
        else if (downed.isWeak()) {
            float fade = Mth.clamp((downed.getWeaknessTicks() - pt) / 80.0f, 0f, 1f);
            if (fade > 0.01f && this.attackTime <= 0.01f && !player.isUsingItem()) {
                modified = true;
                float guardW = fade * 0.72f;
                this.rightArm.xRot = Mth.lerp(guardW, this.rightArm.xRot, -0.56f);
                this.rightArm.yRot = Mth.lerp(guardW, this.rightArm.yRot, -0.42f);
                this.rightArm.zRot = Mth.lerp(guardW, this.rightArm.zRot, -0.08f);
                this.head.xRot += 0.14f * fade;
            }
        }
        // =========================================================================
        // 3. RESCUER 3P (True one-knee kneel + 3-beat tactical treatment + two-person hand-clasp pull-up!)
        // =========================================================================
        else if (downed.isActorInRescueVisual()) {
            modified = true;
            float kneel = downed.getActorRescueKneel(pt);
            float contact = downed.getActorRescueContact(pt);
            boolean lifting = downed.isActorLiftingUp();
            boolean medkit = downed.isActorVisualRescueMedkit();

            UUID targetId = downed.getActorVisualRescueTargetUuid();
            Player victim = targetId != null ? player.level().getPlayerByUUID(targetId) : null;
            float pct = 0.5f;
            if (victim != null) {
                PlayerDownedState vs = victim.getData(ModAttachments.PLAYER_DOWNED);
                pct = lifting ? 1.0f : vs.getRescueProgress(pt);
            }

            // Compute staged compression / pressure lean pulse
            float compPulse = 0f;
            if (!lifting && downed.isRescuingSomeone()) {
                if (medkit && pct >= 0.36f && pct < 0.78f) {
                    float cyc = ((pct - 0.36f) / 0.42f) * 2.0f;
                    float frac = cyc - Mth.floor(cyc);
                    compPulse = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 2.2) * 0.09f;
                } else if (!medkit && pct >= 0.16f && pct < 0.82f) {
                    float cyc = ((pct - 0.16f) / 0.66f) * 4.0f;
                    float frac = cyc - Mth.floor(cyc);
                    compPulse = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 3.0) * 0.17f;
                }
            }

            float liftP = lifting ? downed.getActorLiftProgress(pt) : 0f;
            float haulLeanOffset = lifting ? -Mth.sin(Mth.clamp(liftP / 0.82f, 0f, 1f) * Mth.PI) * 0.28f : 0f;
            float lean = Mth.clamp(kneel * 0.84f + compPulse + haulLeanOffset, -0.18f, 1.12f);

            float hipShiftZ = 12.0f * Mth.sin(Math.max(0f, lean));
            float hipDropY = 12.0f * (1.0f - Mth.cos(lean));
            this.body.xRot = lean;
            this.body.y = hipDropY;
            this.body.z = -hipShiftZ;
            this.head.y = hipDropY;
            this.head.z = -hipShiftZ;
            this.head.xRot = Math.max(this.head.xRot, 0.44f * kneel + compPulse * 0.5f);
            this.leftArm.y = 2.0f + hipDropY;
            this.leftArm.z = -hipShiftZ;
            this.rightArm.y = 2.0f + hipDropY;
            this.rightArm.z = -hipShiftZ;

            // Natural vanilla braced crouch: legs slightly apart laterally + subtle half-step stagger (no splits!)
            this.leftLeg.xRot = -0.14f * kneel;
            this.leftLeg.yRot = -0.08f * kneel;
            this.leftLeg.zRot = -0.10f * kneel;
            this.leftLeg.y = 12.0f - 2.1f * kneel;
            this.leftLeg.z = -0.4f * kneel;

            this.rightLeg.xRot = 0.16f * kneel;
            this.rightLeg.yRot = 0.08f * kneel;
            this.rightLeg.zRot = 0.10f * kneel;
            this.rightLeg.y = 12.0f - 2.1f * kneel;
            this.rightLeg.z = 0.4f * kneel;

            if (victim != null && contact > 0.01f && victim.distanceToSqr(player) <= 12.25) {
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, pt);
                float rawBodyYaw = Mth.rotLerp(pt, player.yBodyRotO, player.yBodyRot);
                double vdx = Mth.lerp(pt, victim.xo, victim.getX()) - Mth.lerp(pt, player.xo, player.getX());
                double vdz = Mth.lerp(pt, victim.zo, victim.getZ()) - Mth.lerp(pt, player.zo, player.getZ());
                float effBodyYaw = rawBodyYaw;
                if (vdx * vdx + vdz * vdz > 0.01) {
                    float toVictimYaw = (float) (Math.atan2(-vdx, vdz) * Mth.RAD_TO_DEG);
                    float faceWeight = Mth.clamp(Math.max(kneel, contact) * 1.25f, 0f, 1f);
                    effBodyYaw = rawBodyYaw + Mth.wrapDegrees(toVictimYaw - rawBodyYaw) * faceWeight;
                }
                // Keep 3P rescuer head looking down at victim along the aligned torso!
                this.head.yRot = 0.0f;
                this.head.xRot = (0.46f * kneel + 0.18f * contact) + compPulse * 0.5f;

                float bodyYawRad = effBodyYaw * Mth.DEG_TO_RAD;
                Vec3 aRight = new Vec3(-Mth.cos(bodyYawRad), 0.0, -Mth.sin(bodyYawRad));
                Vec3 aFwd = new Vec3(-Mth.sin(bodyYawRad), 0.0, Mth.cos(bodyYawRad));

                boolean rightIsPlus = anchors.rightShoulder().subtract(anchors.leftShoulder()).dot(aRight) >= 0.0;
                Vec3 farShoulder = rightIsPlus ? anchors.leftShoulder() : anchors.rightShoulder();
                Vec3 nearShoulder = rightIsPlus ? anchors.rightShoulder() : anchors.leftShoulder();

                Vec3 targetL;
                Vec3 targetR;

                if (lifting) {
                    // Coordinated two-person pull-up: right hand pulls clasped wrist up; left hand steadies shoulder!
                    targetL = nearShoulder.add(0.0, 0.04, 0.0);
                    targetR = anchors.claspHand().add(0.0, 0.04, 0.0);
                } else if (medkit) {
                    // 3-Beat Floor-Medkit Tactical First Aid (2.0s)
                    targetL = farShoulder.add(0.0, 0.06, 0.0);
                    if (pct < 0.24f) {
                        // Beat 1: Place 3D Medkit down onto carpet beside victim & snap lid open
                        float placeK = DownedPoseMath.smoothstep(0.0f, 0.20f, pct);
                        Vec3 carryStart = anchors.chestWound().add(aRight.scale(0.18)).add(0.0, 0.28, 0.0);
                        targetR = carryStart.lerp(anchors.medkitFloorPos().add(0.0, 0.11, 0.0), placeK);
                    } else if (pct < 0.38f) {
                        // Beat 2a: Dip hand into open floor medkit to pull gauze/syringe
                        float dipK = DownedPoseMath.smoothstep(0.24f, 0.36f, pct);
                        targetR = anchors.medkitFloorPos().add(0.0, 0.08, 0.0)
                                .lerp(anchors.chestWound().add(0.0, 0.16, 0.0), DownedPoseMath.smoothstep(0.65f, 1.0f, dipK));
                    } else if (pct < 0.78f) {
                        // Beat 2b: Firm two-stroke compress & bandage wrap directly over chest wound
                        float wrapPhase = ((pct - 0.38f) / 0.40f) * Mth.TWO_PI * 2.0f;
                        targetR = anchors.chestWound()
                                .add(aRight.scale(Mth.cos(wrapPhase) * 0.065))
                                .add(aFwd.scale(Mth.sin(wrapPhase) * 0.055))
                                .add(0.0, 0.05 - compPulse * 0.22, 0.0);
                    } else {
                        // Beat 3: Lock forearm clasp with victim's rising hand!
                        float claspK = DownedPoseMath.smoothstep(0.78f, 0.95f, pct);
                        targetR = anchors.chestWound().add(0.0, 0.06, 0.0).lerp(anchors.claspHand(), claspK);
                    }
                } else {
                    // 3-Beat Barehanded Emergency Stabilization (5.0s)
                    if (pct < 0.16f) {
                        // Beat 1: Grip & shake shoulders twice to rouse victim
                        float shake = Mth.sin((pct / 0.16f) * Mth.TWO_PI * 2.0f) * 0.035f;
                        targetL = farShoulder.add(aFwd.scale(shake)).add(0.0, 0.05, 0.0);
                        targetR = nearShoulder.add(aFwd.scale(-shake)).add(0.0, 0.05, 0.0);
                    } else if (pct < 0.82f) {
                        // Beat 2: Both hands stacked over chest wound performing 4 heavy body-weight compressions!
                        Vec3 pressPt = anchors.chestWound().add(0.0, 0.05 - compPulse * 0.20, 0.0);
                        targetL = pressPt.add(aRight.scale(-0.04));
                        targetR = pressPt.add(aRight.scale(0.04)).add(0.0, 0.02, 0.0);
                    } else {
                        // Beat 3: Brace shoulder + clasp victim's forearm ready for heave!
                        float claspK = DownedPoseMath.smoothstep(0.82f, 0.96f, pct);
                        targetL = anchors.chestWound().lerp(nearShoulder.add(0.0, 0.04, 0.0), claspK);
                        targetR = anchors.chestWound().lerp(anchors.claspHand(), claspK);
                    }
                }

                double pelvisDip = -0.14 * kneel - compPulse * 0.18;
                appletrain$aimArmAtWorld(player, pt, effBodyYaw, Math.max(0f, lean), pelvisDip, true, targetL, contact);
                appletrain$aimArmAtWorld(player, pt, effBodyYaw, Math.max(0f, lean), pelvisDip, false, targetR, contact);
            } else {
                float work = downed.isRescuingSomeone() ? Mth.sin(tSec * 5.2f) : 0f;
                this.leftArm.xRot = Mth.lerp(contact, this.leftArm.xRot, -1.12f + Math.abs(work) * 0.05f);
                this.leftArm.yRot = Mth.lerp(contact, this.leftArm.yRot, 0.18f);
                this.rightArm.xRot = Mth.lerp(contact, this.rightArm.xRot, -1.18f + work * 0.18f);
                this.rightArm.yRot = Mth.lerp(contact, this.rightArm.yRot, -0.18f);
            }
        }
        // =========================================================================
        // 4. DRAGGER 3P (Low hauling crouch + straight-arm 1-bone IK onto hoisted boots/shoulders)
        // =========================================================================
        else if (downed.isActorInDragVisual()) {
            modified = true;
            float crouch = downed.getActorDragCrouch(pt);
            float dragLean = downed.getActorDragLean(pt);
            float gripLock = downed.getActorDragGripLock(pt);
            float stepPhase = downed.getActorDragStepPhase(pt);
            float crouchFade = Mth.clamp(crouch * 2.0f, 0f, 1f);

            float lean = Mth.lerp(dragLean, 0.20f, 0.94f) * crouchFade;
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

            float swing = Mth.sin(stepPhase) * 0.46f;
            this.leftLeg.xRot = -(swing * 0.52f + crouch * 0.28f);
            this.rightLeg.xRot = -(-swing * 0.52f - crouch * 0.24f);
            this.leftLeg.zRot = -0.09f * crouch;
            this.rightLeg.zRot = 0.09f * crouch;

            UUID targetId = downed.getActorVisualDragTargetUuid();
            Player victim = targetId != null ? player.level().getPlayerByUUID(targetId) : null;
            double distSq = victim != null ? victim.distanceToSqr(player) : Double.MAX_VALUE;
            float rangeFade = victim != null
                    ? 1.0f - DownedPoseMath.smoothstep(12.25f, 16.0f, (float) distSq)
                    : 0.0f;
            float fallbackW = gripLock * (1.0f - rangeFade);
            if (fallbackW > 0.001f) {
                this.leftArm.xRot = Mth.lerp(fallbackW, this.leftArm.xRot, -0.88f);
                this.rightArm.xRot = Mth.lerp(fallbackW, this.rightArm.xRot, -0.88f);
                this.leftArm.yRot = Mth.lerp(fallbackW, this.leftArm.yRot, 0.08f);
                this.rightArm.yRot = Mth.lerp(fallbackW, this.rightArm.yRot, -0.08f);
            }
            float effGripLock = gripLock * rangeFade;
            if (victim != null && effGripLock > 0.01f) {
                boolean collar = downed.isActorVisualDragCollar();
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, pt);
                float effBodyYaw = Mth.rotLerp(pt, player.yBodyRotO, player.yBodyRot);
                float bodyYawRad = effBodyYaw * Mth.DEG_TO_RAD;
                Vec3 aRight = new Vec3(-Mth.cos(bodyYawRad), 0.0, -Mth.sin(bodyYawRad));
                Vec3 gL = anchors.gripLeft(collar);
                Vec3 gR = anchors.gripRight(collar);
                double dot = gR.subtract(gL).dot(aRight);
                if (dot > 0.05) {
                    downed.clientDrag3PHandFlipped = false;
                } else if (dot < -0.05) {
                    downed.clientDrag3PHandFlipped = true;
                }
                Vec3 targetL = downed.clientDrag3PHandFlipped ? gR : gL;
                Vec3 targetR = downed.clientDrag3PHandFlipped ? gL : gR;

                float stepBob = Math.abs(Mth.sin(stepPhase)) * 0.034f * Mth.clamp(crouch * 1.4f, 0f, 1f);
                double pelvisDip = -0.14 * crouch + stepBob;
                appletrain$aimArmAtWorld(player, pt, effBodyYaw, lean, pelvisDip, true, targetL, effGripLock);
                appletrain$aimArmAtWorld(player, pt, effBodyYaw, lean, pelvisDip, false, targetR, effGripLock);
            }
        }
        // =========================================================================
        // 5. IN-GAME SHOVE 3P & COLD EXPOSURE 3P / F5
        // =========================================================================
        else {
            boolean shoveHandled = false;
            if (player.hasData(ModAttachments.PLAYER_SHOVE)) {
                var shove = player.getData(ModAttachments.PLAYER_SHOVE);
                if (shove.isPushing()) {
                    shoveHandled = true;
                    modified = true;
                    float p = shove.getPushProgress(pt);
                    // Crisp fast wind-up (0..0.09) -> explosive thrust peaking at tick 2.5..5 (0.06..0.22) -> smooth recovery (0.44..1.0)
                    float coil = DownedPoseMath.smoothstep(0.0f, 0.08f, p)
                            * (1.0f - DownedPoseMath.smoothstep(0.08f, 0.16f, p));
                    float thrust = DownedPoseMath.smoothstep(0.06f, 0.21f, p)
                            * (1.0f - DownedPoseMath.smoothstep(0.44f, 1.0f, p));
                    float poseW = Mth.clamp(coil + thrust * 1.15f, 0.0f, 1.0f);

                    // Hip-hinged forward torso lean (shifts shoulders forward/down so waist stays seamlessly connected to hips!)
                    float torsoLean = Mth.clamp(-0.06f * coil + 0.22f * thrust, -0.10f, 0.30f);
                    float hipShiftZ = 12.0f * Mth.sin(torsoLean);
                    float hipDropY = 12.0f * (1.0f - Mth.cos(torsoLean));
                    this.body.xRot = Mth.lerp(poseW, this.body.xRot, torsoLean);
                    this.body.y = hipDropY;
                    this.body.z = -hipShiftZ;
                    this.body.yRot += 0.10f * thrust;
                    this.head.y = hipDropY;
                    this.head.z = -hipShiftZ;
                    this.head.xRot = Mth.lerp(poseW, this.head.xRot, this.head.xRot - 0.10f * thrust);

                    // Two-handed arms: snappy coil then punch straight forward with palms converging slightly
                    float armX = -0.62f * coil + (-1.58f) * thrust;
                    float leftArmTargetX = armX + 0.05f * thrust;
                    float rightArmTargetX = armX - 0.06f * thrust;
                    this.leftArm.xRot = Mth.lerp(poseW, this.leftArm.xRot, leftArmTargetX);
                    this.rightArm.xRot = Mth.lerp(poseW, this.rightArm.xRot, rightArmTargetX);
                    this.leftArm.yRot = Mth.lerp(poseW, this.leftArm.yRot, -0.16f * coil + 0.24f * thrust);
                    this.rightArm.yRot = Mth.lerp(poseW, this.rightArm.yRot, 0.16f * coil - 0.24f * thrust);
                    this.leftArm.zRot = Mth.lerp(poseW, this.leftArm.zRot, -0.24f * coil - 0.08f * thrust);
                    this.rightArm.zRot = Mth.lerp(poseW, this.rightArm.zRot, 0.24f * coil + 0.08f * thrust);
                    this.leftArm.y = 2.0f + hipDropY;
                    this.rightArm.y = 2.0f + hipDropY;
                    this.leftArm.z = -hipShiftZ + 0.4f * coil - 1.1f * thrust;
                    this.rightArm.z = -hipShiftZ + 0.4f * coil - 1.5f * thrust;

                    // Athletic braced lunge stride
                    this.leftLeg.xRot = Mth.lerp(thrust * 0.85f, this.leftLeg.xRot, -0.32f);
                    this.rightLeg.xRot = Mth.lerp(thrust * 0.85f, this.rightLeg.xRot, 0.28f);
                    this.leftLeg.z = -0.7f * thrust;
                    this.rightLeg.z = 0.7f * thrust;
                } else if (shove.isHitStaggering()) {
                    shoveHandled = true;
                    modified = true;
                    float h = shove.getHitProgress(pt);
                    float effBodyYaw = Mth.rotLerp(pt, player.yBodyRotO, player.yBodyRot);
                    float bodyYawRad = effBodyYaw * Mth.DEG_TO_RAD;
                    float fwdX = -Mth.sin(bodyYawRad);
                    float fwdZ = Mth.cos(bodyYawRad);
                    float rightX = -Mth.cos(bodyYawRad);
                    float rightZ = -Mth.sin(bodyYawRad);
                    float front = Mth.clamp(-(shove.getHitDirX() * fwdX + shove.getHitDirZ() * fwdZ), -1.0f, 1.0f);
                    float side = Mth.clamp(shove.getHitDirX() * rightX + shove.getHitDirZ() * rightZ, -1.0f, 1.0f);

                    float imp = com.mike5321.appletrain.client.shove.ShoveClientController.impactImpulse(h);
                    float catchW = DownedPoseMath.smoothstep(0.18f, 0.44f, h)
                            * (1.0f - DownedPoseMath.smoothstep(0.62f, 1.0f, h));
                    float poseW = Mth.clamp(imp * 1.15f + catchW * 0.85f, 0.0f, 1.0f);

                    // Head whip on impact, then nod forward to regain balance
                    float headKick = front >= 0f ? (-0.36f * imp + 0.18f * catchW) : (-0.24f * imp + 0.30f * catchW);
                    this.head.xRot += headKick;
                    this.head.yRot -= side * 0.28f * imp;
                    this.head.zRot -= side * 0.16f * imp;

                    // Hip-hinged subtle torso recoil complementing PlayerRenderer body rotation (zero waist gap)
                    float bodyLean = -0.10f * front * imp + 0.07f * catchW;
                    float hipShiftZ = 12.0f * Mth.sin(bodyLean);
                    float hipDropY = 12.0f * (1.0f - Mth.cos(bodyLean));
                    this.body.xRot += bodyLean;
                    this.body.y = hipDropY;
                    this.body.z = -hipShiftZ;
                    this.head.y = hipDropY;
                    this.head.z = -hipShiftZ;
                    this.leftArm.y = 2.0f + hipDropY;
                    this.leftArm.z = -hipShiftZ;
                    this.rightArm.y = 2.0f + hipDropY;
                    this.rightArm.z = -hipShiftZ;

                    // Arms fling outward & upward on impact, then sweep wide/down to steady balance
                    float armLift = (front >= 0f ? -1.16f : -1.32f) * imp + (-0.42f) * catchW;
                    float flare = 0.62f * imp + 0.28f * catchW;
                    float sideAsym = side * 0.22f * imp;
                    this.leftArm.xRot = Mth.lerp(poseW, this.leftArm.xRot, armLift + sideAsym);
                    this.rightArm.xRot = Mth.lerp(poseW, this.rightArm.xRot, armLift - sideAsym - 0.10f * imp);
                    this.leftArm.zRot = Mth.lerp(poseW, this.leftArm.zRot, -flare - Math.max(0f, side) * 0.25f * imp);
                    this.rightArm.zRot = Mth.lerp(poseW, this.rightArm.zRot, flare + Math.max(0f, -side) * 0.25f * imp);
                    this.leftArm.yRot = Mth.lerp(poseW, this.leftArm.yRot, -0.22f * imp);
                    this.rightArm.yRot = Mth.lerp(poseW, this.rightArm.yRot, 0.22f * imp);

                    // Quick stumbling catch-step in the legs
                    float stumble = Mth.sin(h * Mth.PI * 2.2f) * (1.0f - DownedPoseMath.smoothstep(0.55f, 1.0f, h));
                    float dirSign = front >= 0f ? 1.0f : -1.0f;
                    this.leftLeg.xRot += (0.38f * imp + 0.34f * stumble) * dirSign;
                    this.rightLeg.xRot += (-0.34f * imp - 0.34f * stumble) * dirSign;
                    this.leftLeg.zRot -= 0.11f * catchW;
                    this.rightLeg.zRot += 0.11f * catchW;
                }
            }
            if (!shoveHandled && !player.isSleeping()) {
                boolean weaponModified = com.mike5321.appletrain.client.weapon.WeaponAnimationController.applyThirdPersonPlayerPose(
                        player, (PlayerModel<?>) (Object) this, pt);
                if (weaponModified) {
                    modified = true;
                }

                if (!player.isPassenger()) {
                    float fatigue = com.mike5321.appletrain.client.stamina.StaminaClientController.getPlayerFatigue(player, pt);
                    float cough = com.mike5321.appletrain.client.stamina.StaminaClientController.getPlayerCoughPulse(player, pt);
                    float shiver = ColdClientController.getPlayerShiverIntensity(player, pt);
                    float rubBlend = ColdClientController.getPlayerRubBlend(player, pt);
                    boolean canPoseArms = !weaponModified && this.attackTime <= 0.01f && !player.isUsingItem();

                    if (fatigue > 0.01f || cough > 0.01f) {
                        modified = true;
                        float breathPh = com.mike5321.appletrain.client.stamina.StaminaClientController.getPlayerBreathPhase(player, pt);
                        float breathWave = Mth.sin(breathPh);
                        float walkAmt = Mth.clamp(limbSwingAmount, 0.0f, 1.0f);

                        // Subtle hip-hinged weary forward droop + chest breathing heave + brief cough contraction
                        float torsoLean = Mth.clamp(
                                fatigue * 0.165f + breathWave * 0.022f * fatigue + cough * 0.055f,
                                0.0f, 0.25f
                        );
                        if (!weaponModified && !player.isCrouching() && torsoLean > 0.002f) {
                            float hipShiftZ = 12.0f * Mth.sin(torsoLean);
                            float hipDropY = 12.0f * (1.0f - Mth.cos(torsoLean));
                            this.body.xRot += torsoLean;
                            this.body.y = hipDropY;
                            this.body.z = -hipShiftZ;
                            this.head.y = hipDropY;
                            this.head.z = -hipShiftZ;
                            this.leftArm.y = 2.0f + hipDropY;
                            this.leftArm.z = -hipShiftZ;
                            this.rightArm.y = 2.0f + hipDropY;
                            this.rightArm.z = -hipShiftZ;
                        }

                        // Tired downward head droop + soft footstep sway + restrained double-beat cough nod
                        this.head.xRot += 0.115f * fatigue - breathWave * 0.018f * fatigue;
                        this.head.zRot += Mth.sin(limbSwing * 0.6662f) * 0.032f * fatigue * walkAmt;
                        if (cough > 0.01f) {
                            float coughBeat = 0.72f + 0.28f * Mth.sin(cough * Mth.PI * 3.0f);
                            this.head.xRot += cough * 0.145f * coughBeat;
                        }

                        // Heavy, listless arm pendulum: dampen brisk swing & let arms hang slightly forward under gravity
                        if (canPoseArms) {
                            boolean mainRight = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT;
                            boolean holdingGun = player.getMainHandItem().is(com.mike5321.appletrain.registry.ModItemTags.GUNS);
                            float swingDamp = 1.0f - 0.56f * fatigue;
                            float gravityHang = 0.085f * fatigue + breathWave * 0.018f * fatigue + cough * 0.045f;

                            if (!holdingGun || mainRight) {
                                this.leftArm.xRot = this.leftArm.xRot * swingDamp + gravityHang;
                                this.leftArm.zRot -= 0.036f * fatigue;
                            }
                            if (!holdingGun || !mainRight) {
                                float rightDamp = this.rightArmPose == ArmPose.EMPTY ? swingDamp : (1.0f - 0.35f * fatigue);
                                this.rightArm.xRot = this.rightArm.xRot * rightDamp + gravityHang;
                                this.rightArm.zRot += 0.036f * fatigue;
                            }
                        }

                        // Slightly shorter, heavier leg stride matching exhausted speed decay
                        if (!player.isCrouching()) {
                            float legKeep = 1.0f - 0.26f * fatigue;
                            this.leftLeg.xRot *= legKeep;
                            this.rightLeg.xRot *= legKeep;
                            this.leftLeg.zRot -= 0.022f * fatigue;
                            this.rightLeg.zRot += 0.022f * fatigue;
                        }
                    }

                    if ((shiver > 0.02f || rubBlend > 0.02f) && canPoseArms) {
                        modified = true;
                        if (rubBlend > 0.02f) {
                            float rubStroke = Mth.sin(ColdClientController.getPlayerRubPhase(player, pt)) * 0.14f * rubBlend;
                            this.leftArm.xRot = Mth.lerp(rubBlend, this.leftArm.xRot, -0.82f - rubStroke);
                            this.leftArm.yRot = Mth.lerp(rubBlend, this.leftArm.yRot, 0.44f);
                            this.leftArm.zRot = Mth.lerp(rubBlend, this.leftArm.zRot, -0.10f);
                            this.rightArm.xRot = Mth.lerp(rubBlend, this.rightArm.xRot, -0.82f + rubStroke);
                            this.rightArm.yRot = Mth.lerp(rubBlend, this.rightArm.yRot, -0.44f);
                            this.rightArm.zRot = Mth.lerp(rubBlend, this.rightArm.zRot, 0.10f);
                        }
                        if (shiver > 0.02f) {
                            float ph = ageInTicks * 1.9f;
                            float armJitterX = Mth.sin(ph * 1.8f) * 0.055f * shiver;
                            float armJitterZ = Mth.cos(ph * 2.3f) * 0.045f * shiver;
                            float headJitter = Mth.sin(ph * 2.1f + 0.7f) * 0.032f * shiver;
                            float hunch = Math.min(0.18f, shiver * 0.11f);
                            this.head.xRot += hunch * 0.6f;
                            this.head.yRot += headJitter;
                            this.leftArm.xRot += armJitterX - hunch * 0.5f;
                            this.leftArm.zRot += armJitterZ - hunch * 0.35f;
                            this.rightArm.xRot -= armJitterX + hunch * 0.5f;
                            this.rightArm.zRot -= armJitterZ - hunch * 0.35f;
                        }
                    }
                }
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
     * Exact 1-bone straight-arm analytical IK aiming a 3P player's arm directly at {@code targetWorld}.
     */
    @Unique
    private void appletrain$aimArmAtWorld(
            Player actor, float pt, float effectiveBodyYawDeg, float torsoLean, double pelvisDip,
            boolean isLeft, Vec3 targetWorld, float weight) {
        double ax = Mth.lerp(pt, actor.xOld, actor.getX());
        double ay = Mth.lerp(pt, actor.yOld, actor.getY());
        double az = Mth.lerp(pt, actor.zOld, actor.getZ());
        float bodyYawRad = effectiveBodyYawDeg * Mth.DEG_TO_RAD;
        Vec3 aFwd = new Vec3(-Mth.sin(bodyYawRad), 0.0, Mth.cos(bodyYawRad));
        Vec3 aRight = new Vec3(-Mth.cos(bodyYawRad), 0.0, -Mth.sin(bodyYawRad));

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
        float ux = (float) (-dir.dot(aRight) / len);
        float uy = (float) (-dir.y / len);
        float uz = (float) (-dir.dot(aFwd) / len);

        float aimX = -(float) Math.acos(Mth.clamp(uy, -1.0f, 1.0f));
        float aimY = (float) Math.atan2(-ux, -uz);

        ModelPart arm = isLeft ? this.leftArm : this.rightArm;
        arm.xRot = Mth.lerp(weight, arm.xRot, aimX);
        float yDeltaRad = Mth.wrapDegrees((aimY - arm.yRot) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        arm.yRot = arm.yRot + yDeltaRad * weight;
        arm.zRot = Mth.lerp(weight, arm.zRot, 0.0f);
    }
}
