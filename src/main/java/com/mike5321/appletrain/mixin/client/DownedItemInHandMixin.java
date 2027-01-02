package com.mike5321.appletrain.mixin.client;

import com.mike5321.appletrain.client.cold.ColdClientController;
import com.mike5321.appletrain.client.downed.DownedClientController;
import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.client.downed.DownedWorldEffects;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.player.PlayerDownedState.FallStyle;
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
 * Fixed-proportion vanilla 1P arm & tactical rescue prop renderer (zero 2x rubber arm stretching!):
 * - Victim 1P: style-aware hit recoil/throat-clutch -> chest-wound clutch pulsing with heartbeat ->
 *   alternating hand-over-hand carpet haul when crawling -> forearm clasp lock during teammate pull-up!
 * - Rescuer 1P: Beat 1 places 3D Medkit onto floor -> Beat 2 dips into open floor kit & presses bandage compress
 *   (or stacked-hand heavy CPR compressions) -> Beat 3 & Lift-Up clasps victim's wrist and hauls them up!
 * - Dragger 1P: crisp fixed-length vanilla arms locking onto hoisted boots or coat collar.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class DownedItemInHandMixin {
    private static final float VANILLA_ARM_LEN = 0.72f;

    @Inject(method = "renderHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/player/LocalPlayer;I)V",
            at = @At("HEAD"), cancellable = true)
    private void appletrain$renderDownedFirstPersonHands(
            float partialTick, PoseStack poseStack, MultiBufferSource.BufferSource buffer,
            LocalPlayer player, int packedLight, CallbackInfo ci) {
        PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
        Minecraft mc = Minecraft.getInstance();
        Camera cam = mc.gameRenderer.getMainCamera();
        float t = (player.tickCount + partialTick) / 20.0f;

        double worldBaseFov = Mth.clamp(mc.options.fov().get(), 30.0, 110.0);
        float fovRatio = (float) (Math.tan(Math.toRadians(35.0)) / Math.tan(Math.toRadians(worldBaseFov * 0.5)));

        // =========================================================================
        // 1. VICTIM 1P: Wound-Clutch, Hand-Over-Hand Pulse Crawl, & Pull-Up Clasp!
        // =========================================================================
        if (downed.isDowned() || downed.isRising()) {
            if (downed.isRising()) {
                float sp = downed.getRiseProgress(partialTick);
                if (sp < 0.76f) {
                    float fadeOut = 1.0f - DownedPoseMath.smoothstep(0.56f, 0.76f, sp);
                    // Left hand pushes firmly off floor during sit-up (0..38%)
                    if (sp < 0.40f) {
                        float pushOut = DownedPoseMath.smoothstep(0.0f, 0.40f, sp);
                        Vector3f pAL = new Vector3f(-0.38f, -0.34f - pushOut * 0.14f, -0.06f);
                        Vector3f pBL = new Vector3f(-0.26f, -0.46f - pushOut * 0.24f, -0.58f + pushOut * 0.12f);
                        appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, true, pAL, pBL, 0.155f);
                    }
                    // Right arm reaches forward/up locked in pull-up clasp!
                    Vector3f shR = new Vector3f(0.36f, -0.30f - (1.0f - fadeOut) * 0.18f, -0.04f);
                    Vector3f claspTip = new Vector3f(0.12f, -0.04f - sp * 0.24f, -0.64f);
                    appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, false, shR, claspTip, 0.155f);
                    buffer.endBatch();
                }
                ci.cancel();
                return;
            }

            FallStyle style = downed.getFallStyle();
            float tSec = (downed.getDownedTicks() + partialTick) / 20.0f;
            float u = Mth.clamp(tSec / DownedPoseMath.FALL_DURATION_SEC, 0f, 1f);
            float settle = DownedPoseMath.smoothstep(0.65f, 1.0f, u);
            float heartPulse = DownedClientController.getCurrentHeartPulse();
            float gasp = downed.clientGaspBoost;
            float crawlW = downed.getClientCrawlWeight(partialTick) * settle;
            float crawlPhase = downed.getClientCrawlPhase(partialTick);
            float dragLift = downed.getClientDragLift(partialTick);
            boolean collarDrag = downed.isBeingDragged() ? downed.isDragCollarGrip() : downed.clientLastDragCollar;

            float rescuePct = downed.isBeingRescued() ? downed.getRescueProgress(partialTick) : 0f;
            float treatW = downed.getClientRescueTreatWeight(partialTick);
            float claspW = downed.isBeingRescued() ? DownedPoseMath.smoothstep(0.76f, 0.96f, rescuePct) * treatW : 0f;

            // Right Arm (camera space):
            // Base idle = clutched tightly across lower chest/ribs, trembling with heartbeat & gasps!
            float impactU = (style == FallStyle.BACK_SLUMP || style == FallStyle.WALL_SLUMP) ? 0.55f : 0.63f;
            float slamJolt = DownedPoseMath.dampedImpactBounce(impactU, 0.20f, u);
            float tremorX = Mth.sin(t * 17.0f) * 0.004f * (0.4f + heartPulse);
            float pulseLift = heartPulse * 0.014f + gasp * 0.032f + slamJolt * 0.055f;
            Vector3f shR = new Vector3f(0.40f, -0.34f, -0.04f);
            Vector3f clutchTipR = new Vector3f(-0.04f + tremorX, -0.25f + pulseLift, -0.50f + slamJolt * 0.04f);

            if (u < 0.72f) {
                float hitW = 1.0f - DownedPoseMath.smoothstep(0.24f, 0.70f, u);
                if (style == FallStyle.POISON_CLUTCH) {
                    // Snap up toward throat during poison convulsion
                    Vector3f chokeR = new Vector3f(0.06f, -0.08f + Mth.sin(u * 36f) * 0.025f, -0.44f);
                    clutchTipR.lerp(chokeR, hitW);
                } else if (style == FallStyle.KNEE_COLLAPSE_SIDE) {
                    // Reach out desperately toward the floor before side-impact!
                    Vector3f reachR = new Vector3f(0.24f, -0.18f, -0.64f);
                    clutchTipR.lerp(reachR, hitW);
                }
            }

            // During active rescue treatment: open clutching right hand slightly downward, then lift to clasp rescuer's forearm!
            if (treatW > 0.01f) {
                Vector3f openForTreatR = new Vector3f(0.24f, -0.38f, -0.48f);
                clutchTipR.lerp(openForTreatR, treatW * (1.0f - claspW));
                if (claspW > 0.01f) {
                    Vector3f claspReachR = new Vector3f(0.10f, -0.05f, -0.64f);
                    Player rescuer = downed.getRescuerUuid() != null ? player.level().getPlayerByUUID(downed.getRescuerUuid()) : null;
                    if (rescuer != null) {
                        DownedPoseMath.WorldAnchors anc = DownedPoseMath.computeVictimAnchors(player, partialTick);
                        Vector3f camClasp = appletrain$worldToCamera(anc.claspHand(), cam, fovRatio);
                        if (camClasp.z < -0.18f) {
                            claspReachR.set(
                                    Mth.clamp(camClasp.x, -0.28f, 0.34f),
                                    Mth.clamp(camClasp.y, -0.28f, 0.16f),
                                    Mth.clamp(camClasp.z, -0.74f, -0.42f)
                            );
                        }
                    }
                    clutchTipR.lerp(claspReachR, claspW);
                }
            }

            // Left Arm (camera space):
            // Reaches out during fall -> slaps & compresses against carpet on floor slam -> braces low on floor!
            Vector3f shL = new Vector3f(-0.40f, -0.34f, -0.04f);
            Vector3f braceTipL = new Vector3f(-0.24f, -0.34f + gasp * 0.018f + slamJolt * 0.075f, -0.56f + slamJolt * 0.05f);
            boolean showLeft = (u < 0.88f) || (!style.isReclined() && dragLift < 0.3f) || crawlW > 0.03f || (!collarDrag && dragLift > 0.1f);
            if (u < 0.72f) {
                float hitW = 1.0f - DownedPoseMath.smoothstep(0.28f, 0.70f, u);
                if (style == FallStyle.POISON_CLUTCH) {
                    braceTipL.lerp(new Vector3f(-0.06f, -0.09f - Mth.sin(u * 36f) * 0.025f, -0.44f), hitW);
                } else {
                    braceTipL.lerp(new Vector3f(-0.28f, -0.19f, -0.64f), hitW);
                }
            }

            // Hand-Over-Hand Pulse Crawling (1P!): alternating reach -> plant on carpet -> forceful backward haul!
            if (crawlW > 0.02f) {
                showLeft = true;
                float sL = Mth.sin(crawlPhase);
                float cL = Mth.cos(crawlPhase);
                // Left hand reach-plant-pull loop
                Vector3f crawlTipL = new Vector3f(
                        -0.22f + Math.max(0f, sL) * 0.04f,
                        -0.31f + Math.max(0f, cL) * 0.075f, // lifts during forward reach, presses flat during backward pull
                        -0.56f - sL * 0.18f
                );
                // Right hand opposite phase reach-plant-pull loop
                Vector3f crawlTipR = new Vector3f(
                        0.22f - Math.max(0f, -sL) * 0.04f,
                        -0.31f + Math.max(0f, -cL) * 0.075f,
                        -0.56f + sL * 0.18f
                );
                braceTipL.lerp(crawlTipL, crawlW);
                clutchTipR.lerp(crawlTipR, crawlW);
            }

            // Dragging adjustments
            if (dragLift > 0.05f) {
                float jit = Mth.sin(t * 16.0f) * 0.010f * dragLift;
                if (collarDrag) {
                    // Collar drag: hands hang low out of upper view
                    clutchTipR.lerp(new Vector3f(0.26f, -0.44f, -0.46f), dragLift);
                    showLeft = false;
                } else {
                    // Ankle drag: right hand clutches chest while left forearm slides defensively along carpet
                    clutchTipR.lerp(new Vector3f(0.02f + jit, -0.26f, -0.48f), dragLift);
                    braceTipL.lerp(new Vector3f(-0.28f - jit, -0.35f, -0.58f), dragLift);
                    showLeft = true;
                }
            }

            appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, false, shR, clutchTipR, 0.15f);
            if (showLeft) {
                appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, true, shL, braceTipL, 0.15f);
            }

            buffer.endBatch();
            ci.cancel();
            return;
        }

        // =========================================================================
        // 2. DRAGGER 1P: Crisp Fixed-Proportion Vanilla Arms Gripping Boots/Collar
        // =========================================================================
        if (downed.isActorInDragVisual()) {
            float lock = downed.getActorDragGripLock(partialTick);
            boolean collar = downed.isActorVisualDragCollar();
            UUID targetId = downed.getActorVisualDragTargetUuid();
            Player victim = targetId != null ? player.level().getPlayerByUUID(targetId) : null;

            Vector3f shL = new Vector3f(-0.36f, -0.30f, -0.02f);
            Vector3f shR = new Vector3f(0.36f, -0.30f, -0.02f);
            Vector3f targetL = new Vector3f(-0.26f, -0.42f, -0.50f);
            Vector3f targetR = new Vector3f(0.26f, -0.42f, -0.50f);

            if (victim != null && lock > 0.005f) {
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, partialTick);
                Vector3f camGL = appletrain$worldToCamera(anchors.gripLeft(collar), cam, fovRatio);
                Vector3f camGR = appletrain$worldToCamera(anchors.gripRight(collar), cam, fovRatio);

                float sepX = camGR.x - camGL.x;
                if (sepX > 0.06f) {
                    downed.clientDrag1PHandFlipped = false;
                } else if (sepX < -0.06f) {
                    downed.clientDrag1PHandFlipped = true;
                }
                Vector3f worldGripL = downed.clientDrag1PHandFlipped ? camGR : camGL;
                Vector3f worldGripR = downed.clientDrag1PHandFlipped ? camGL : camGR;

                float maxZ = Math.max(worldGripL.z, worldGripR.z);
                float vis = DownedPoseMath.smoothstep(-0.02f, -0.24f, maxZ);
                float effLock = lock * vis;
                if (effLock > 0.001f) {
                    appletrain$clampReach(shL, worldGripL, 1.12f);
                    appletrain$clampReach(shR, worldGripR, 1.12f);
                    targetL.lerp(worldGripL, effLock);
                    targetR.lerp(worldGripR, effLock);
                }
            }

            appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, true, shL, targetL, 0.16f);
            appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, false, shR, targetR, 0.16f);

            buffer.endBatch();
            ci.cancel();
            return;
        }

        // =========================================================================
        // 3. RESCUER 1P: 3-Beat Floor-Medkit / CPR Compressions + Hand-Clasp Pull-Up!
        // =========================================================================
        if (downed.isActorInRescueVisual()) {
            float contact = downed.getActorRescueContact(partialTick);
            boolean lifting = downed.isActorLiftingUp();
            boolean medkit = downed.isActorVisualRescueMedkit();

            UUID targetId = downed.getActorVisualRescueTargetUuid();
            Player victim = targetId != null ? player.level().getPlayerByUUID(targetId) : null;
            float pct = 0.5f;
            if (victim != null) {
                pct = lifting ? 1.0f : victim.getData(ModAttachments.PLAYER_DOWNED).getRescueProgress(partialTick);
            }

            Vector3f shL = new Vector3f(-0.36f, -0.30f, -0.02f);
            Vector3f shR = new Vector3f(0.36f, -0.30f, -0.02f);
            Vector3f targetL = new Vector3f(-0.26f, -0.40f, -0.46f);
            Vector3f targetR = new Vector3f(0.26f, -0.40f, -0.46f);
            boolean holdingCarryKit = false;
            boolean holdingCompressPad = false;

            if (victim != null && contact > 0.005f) {
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, partialTick);
                Vector3f sL = appletrain$worldToCamera(anchors.leftShoulder().add(0.0, 0.05, 0.0), cam, fovRatio);
                Vector3f sR = appletrain$worldToCamera(anchors.rightShoulder().add(0.0, 0.05, 0.0), cam, fovRatio);
                boolean rightIsPlusX = sR.x >= sL.x;
                Vector3f leftSideShoulder = rightIsPlusX ? sL : sR;
                Vector3f rightSideShoulder = rightIsPlusX ? sR : sL;

                Vector3f ptL;
                Vector3f ptR;

                if (lifting) {
                    // Hand-clasp pull-up heave! Right hand hauls victim's clasped forearm while left steadies shoulder
                    ptL = leftSideShoulder;
                    ptR = appletrain$worldToCamera(anchors.claspHand().add(0.0, 0.04, 0.0), cam, fovRatio);
                } else if (medkit) {
                    ptL = leftSideShoulder;
                    if (pct < 0.16f) {
                        // Beat 1: Bring closed 3D Medkit down onto carpet beside victim
                        holdingCarryKit = true;
                        float placeK = DownedPoseMath.smoothstep(0.0f, 0.15f, pct);
                        Vec3 carryStart = anchors.chestWound().add(0.0, 0.24, 0.0);
                        Vec3 worldR = carryStart.lerp(anchors.medkitFloorPos().add(0.0, 0.09, 0.0), placeK);
                        ptR = appletrain$worldToCamera(worldR, cam, fovRatio);
                    } else if (pct < 0.36f) {
                        // Beat 2a: Dip right hand into open floor Medkit to pull bandage compress
                        holdingCompressPad = pct >= 0.26f;
                        float toChest = DownedPoseMath.smoothstep(0.25f, 0.36f, pct);
                        Vec3 worldR = anchors.medkitFloorPos().add(0.0, 0.08, 0.0)
                                .lerp(anchors.chestWound().add(0.0, 0.12, 0.0), toChest);
                        ptR = appletrain$worldToCamera(worldR, cam, fovRatio);
                    } else if (pct < 0.78f) {
                        // Beat 2b: Two firm bandage press-and-wrap strokes directly on victim's chest wound!
                        holdingCompressPad = true;
                        float cyc = ((pct - 0.36f) / 0.42f) * 2.0f;
                        float frac = cyc - Mth.floor(cyc);
                        float press = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 2.2);
                        float wrapAng = cyc * Mth.TWO_PI;
                        Vec3 worldR = anchors.chestWound()
                                .add(anchors.right().scale(Mth.cos(wrapAng) * 0.06))
                                .add(anchors.forward().scale(Mth.sin(wrapAng) * 0.05))
                                .add(0.0, 0.05 - press * 0.03, 0.0);
                        ptR = appletrain$worldToCamera(worldR, cam, fovRatio);
                    } else {
                        // Beat 3: Reach down and clasp victim's raised forearm!
                        float claspK = DownedPoseMath.smoothstep(0.78f, 0.94f, pct);
                        Vec3 worldR = anchors.chestWound().add(0.0, 0.05, 0.0).lerp(anchors.claspHand(), claspK);
                        ptR = appletrain$worldToCamera(worldR, cam, fovRatio);
                    }
                } else {
                    // Barehanded 3-beat emergency stabilization (5.0s)
                    if (pct < 0.16f) {
                        float shake = Mth.sin((pct / 0.16f) * Mth.TWO_PI * 2.0f) * 0.03f;
                        ptL = new Vector3f(leftSideShoulder.x, leftSideShoulder.y, leftSideShoulder.z + shake);
                        ptR = new Vector3f(rightSideShoulder.x, rightSideShoulder.y, rightSideShoulder.z - shake);
                    } else if (pct < 0.82f) {
                        // Stacked hands driving 4 heavy body-weight compressions!
                        float cyc = ((pct - 0.16f) / 0.66f) * 4.0f;
                        float frac = cyc - Mth.floor(cyc);
                        float comp = (float) Math.pow(Math.max(0f, Mth.sin(frac * Mth.PI)), 3.0);
                        Vec3 wPress = anchors.chestWound().add(0.0, 0.05 - comp * 0.04, 0.0);
                        Vector3f cPress = appletrain$worldToCamera(wPress, cam, fovRatio);
                        ptL = new Vector3f(cPress.x - 0.045f, cPress.y, cPress.z);
                        ptR = new Vector3f(cPress.x + 0.045f, cPress.y + 0.018f, cPress.z - 0.01f);
                    } else {
                        float claspK = DownedPoseMath.smoothstep(0.82f, 0.96f, pct);
                        Vector3f cChest = appletrain$worldToCamera(anchors.chestWound(), cam, fovRatio);
                        Vector3f cClasp = appletrain$worldToCamera(anchors.claspHand(), cam, fovRatio);
                        ptL = new Vector3f(cChest).lerp(leftSideShoulder, claspK);
                        ptR = new Vector3f(cChest).lerp(cClasp, claspK);
                    }
                }

                if (ptL.z < -0.14f && ptR.z < -0.14f) {
                    appletrain$clampReach(shL, ptL, 1.08f);
                    appletrain$clampReach(shR, ptR, 1.08f);
                    targetL.lerp(ptL, contact);
                    targetR.lerp(ptR, contact);
                }
            }

            appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, true, shL, targetL, 0.15f);
            appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, false, shR, targetR, 0.15f);

            // Render carried Medkit while placing onto carpet (pct < 0.16), or sterile compress pad in hand (0.26..0.78)!
            if (holdingCarryKit || holdingCompressPad) {
                poseStack.pushPose();
                poseStack.translate(targetR.x, targetR.y + 0.03f, targetR.z - 0.03f);
                poseStack.mulPose(new Quaternionf(cam.rotation()).conjugate());
                float actorYawRad = Mth.rotLerp(partialTick, player.yRotO, player.getYRot()) * Mth.DEG_TO_RAD;
                poseStack.mulPose(Axis.YP.rotation(-actorYawRad + 0.35f));
                if (holdingCarryKit) {
                    DownedWorldEffects.renderOpenableMedkit3D(poseStack, buffer, packedLight, 0.88f, 0.0f);
                } else {
                    DownedWorldEffects.renderBandageCompress3D(poseStack, buffer, packedLight, 1.0f);
                }
                poseStack.popPose();
            }

            buffer.endBatch();
            ci.cancel();
            return;
        }

        // =========================================================================
        // 4. IN-GAME SHOVE 1P: Two-Handed Shove Thrust & Victim Balance-Catch Flinch
        // =========================================================================
        if (player.hasData(ModAttachments.PLAYER_SHOVE) && !player.isInvisible() && !player.isSpectator()) {
            var shove = player.getData(ModAttachments.PLAYER_SHOVE);
            if (shove.isPushing()) {
                float p = shove.getPushProgress(partialTick);
                // Phase 1 (0..0.09): brisk raise & coil hands near chest
                // Phase 2 (0.07..0.22): explosive two-handed forward thrust landing right at contact
                // Phase 3 (0.24..0.52): impact hold + outward follow-through flare
                // Phase 4 (0.50..1.00): smooth drop recovery below frame
                float rise = DownedPoseMath.smoothstep(0.0f, 0.09f, p);
                float thrust = DownedPoseMath.smoothstep(0.07f, 0.22f, p);
                float follow = DownedPoseMath.smoothstep(0.28f, 0.52f, p);
                float drop = DownedPoseMath.smoothstep(0.50f, 1.0f, p);

                float xSpread = Mth.lerp(rise, 0.42f, 0.28f);
                xSpread = Mth.lerp(thrust, xSpread, 0.145f);
                xSpread = Mth.lerp(follow, xSpread, 0.22f);
                xSpread = Mth.lerp(drop, xSpread, 0.42f);

                float yHeight = Mth.lerp(rise, -0.52f, -0.24f);
                yHeight = Mth.lerp(thrust, yHeight, -0.14f);
                yHeight = Mth.lerp(follow, yHeight, -0.19f);
                yHeight = Mth.lerp(drop, yHeight, -0.60f);

                float zReach = Mth.lerp(rise, -0.32f, -0.35f);
                zReach = Mth.lerp(thrust, zReach, -0.78f);
                zReach = Mth.lerp(follow, zReach, -0.72f);
                zReach = Mth.lerp(drop, zReach, -0.34f);

                // Slight natural right-hand lead during the shove drive
                float rightLead = 0.045f * thrust * (1.0f - drop);
                Vector3f shL = new Vector3f(-0.38f, -0.34f - 0.10f * drop, -0.02f);
                Vector3f shR = new Vector3f(0.38f, -0.34f - 0.10f * drop, -0.02f);
                Vector3f tipL = new Vector3f(-xSpread, yHeight, zReach);
                Vector3f tipR = new Vector3f(xSpread, yHeight + 0.015f * thrust * (1.0f - drop), zReach - rightLead);

                appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, true, shL, tipL, 0.155f);
                appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, false, shR, tipR, 0.155f);
                buffer.endBatch();
                ci.cancel();
                return;
            } else if (shove.isHitStaggering()) {
                float h = shove.getHitProgress(partialTick);
                if (h < 0.78f) {
                    float flinchUp = DownedPoseMath.smoothstep(0.0f, 0.15f, h);
                    float dropOut = DownedPoseMath.smoothstep(0.42f, 0.78f, h);
                    float vis = flinchUp * (1.0f - dropOut);
                    if (vis > 0.02f) {
                        float side = com.mike5321.appletrain.client.shove.ShoveClientController.computeSideImpactFactor(player, shove);
                        float sway = com.mike5321.appletrain.client.shove.ShoveClientController.staggerRecoverySway(h);
                        float shiftX = side * 0.06f * vis + sway * 0.03f;
                        float liftY = Mth.lerp(vis, -0.56f, -0.25f);
                        float reachZ = Mth.lerp(vis, -0.34f, -0.54f);

                        Vector3f shL = new Vector3f(-0.40f, -0.38f, -0.02f);
                        Vector3f shR = new Vector3f(0.40f, -0.38f, -0.02f);
                        Vector3f tipL = new Vector3f(-0.27f + shiftX, liftY + Math.max(0f, -side) * 0.04f * vis, reachZ);
                        Vector3f tipR = new Vector3f(0.27f + shiftX, liftY + Math.max(0f, side) * 0.04f * vis, reachZ);

                        appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, true, shL, tipL, 0.15f);
                        appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, false, shR, tipR, 0.15f);
                        buffer.endBatch();
                        ci.cancel();
                        return;
                    }
                }
            }
        }

        // =========================================================================
        // 5. COLD EXPOSURE 1P: Smooth sprint-safe hand rubbing + progressive tremor & chill shudders
        // =========================================================================
        float rubBlend = ColdClientController.getRubBlend(partialTick);
        Vector3f coldShake = new Vector3f();
        ColdClientController.computeHandShakeOffset(player, partialTick, coldShake);
        float coldRoll = ColdClientController.computeHandShakeRollDegrees(player, partialTick);

        if (rubBlend > 0.005f) {
            var vars = player.getData(ModAttachments.PLAYER_VARS);
            float severeT = Mth.clamp((vars.getCold() - ColdExposure.SEVERE) / (float) (ColdExposure.MAX - ColdExposure.SEVERE), 0f, 1f);
            float rubPhase = ColdClientController.getRubPhase(partialTick);
            float rub = Mth.sin(rubPhase) * (0.042f + severeT * 0.008f) * rubBlend;
            float pressZ = Mth.cos(rubPhase) * 0.024f * rubBlend;

            float targetX = Mth.lerp(severeT, 0.081f, 0.068f);
            float targetY = Mth.lerp(severeT, -0.165f, -0.205f);
            float rightX = Mth.lerp(rubBlend, 0.36f, targetX);
            float leftX = Mth.lerp(rubBlend, -0.38f, -targetX);
            float rightY = Mth.lerp(rubBlend, -0.44f, targetY) + coldShake.y;
            float leftY = Mth.lerp(rubBlend, -0.56f, targetY) + coldShake.y;
            float zBase = -0.54f + coldShake.z;

            appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, true,
                    new Vector3f(-0.40f, -0.39f, -0.04f),
                    new Vector3f(leftX + coldShake.x, leftY - rub, zBase - pressZ), 0.155f);
            appletrain$renderFixedVanillaArm(poseStack, buffer, packedLight, player, false,
                    new Vector3f(0.40f, -0.39f, -0.04f),
                    new Vector3f(rightX + coldShake.x, rightY + rub, zBase + pressZ), 0.155f);
            buffer.endBatch();
            ci.cancel();
        } else if (coldShake.lengthSquared() > 1e-8f || Math.abs(coldRoll) > 0.01f) {
            poseStack.translate(coldShake.x, coldShake.y, coldShake.z);
            poseStack.mulPose(Axis.ZP.rotationDegrees(coldRoll));
        }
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

    /**
     * Renders the player's skinned Minecraft arm + outer sleeve with authentic fixed vanilla 1:1 pixel proportions!
     * Instead of stretching the 12px cube when reaching far targets, shifts the off-screen shoulder root along
     * the arm vector so the wrist lands right on {@code handTip} while keeping crisp square voxel pixels.
     */
    @Unique
    private static void appletrain$renderFixedVanillaArm(
            PoseStack poseStack, MultiBufferSource buffer, int packedLight,
            LocalPlayer player, boolean isLeft, Vector3f shoulderHint, Vector3f handTip, float width) {
        Vector3f diff = new Vector3f(handTip).sub(shoulderHint);
        float rawLen = diff.length();
        if (rawLen < 0.04f) {
            return;
        }
        Vector3f dir = new Vector3f(diff).div(rawLen);
        float renderLen = Mth.clamp(rawLen, 0.56f, VANILLA_ARM_LEN);
        Vector3f pB = new Vector3f(handTip).add(new Vector3f(dir).mul(0.025f));
        Vector3f pA = new Vector3f(pB).sub(new Vector3f(dir).mul(renderLen));

        Minecraft mc = Minecraft.getInstance();
        EntityRenderer<? super AbstractClientPlayer> renderer = mc.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) {
            return;
        }

        Vector3f axisY = new Vector3f(dir);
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
        float sy = renderLen / (12.0f / 16.0f);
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
