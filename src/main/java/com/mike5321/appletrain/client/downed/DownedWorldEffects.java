package com.mike5321.appletrain.client.downed;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModParticles;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Renders floor blood pools, smeared drag/crawl blood trails, hinged openable floor 3D Medkit,
 * 3P held bandage compress, soft carpet dust, and warm emerald healing sparkles.
 * Uses standard entity solid/translucent passes for 100% Vanilla, Sodium, and Iris compatibility.
 */
public final class DownedWorldEffects {
    private static final ResourceLocation BLOOD_POOL_TEX = AppleTrainMod.id("textures/misc/blood_pool.png");
    private static final ResourceLocation DRAG_TRAIL_TEX = AppleTrainMod.id("textures/misc/drag_blood_trail.png");
    private static final ResourceLocation MEDKIT_TEX = AppleTrainMod.id("textures/item/medkit.png");

    private static final int MAX_DECALS = 96;
    private static final long DECAL_LIFETIME_TICKS = 20L * 95L;

    private static final class BloodDecal {
        final double x, y, z;
        final float yawDeg;
        final float maxScaleX, maxScaleZ;
        final boolean isTrail;
        final long createdTick;
        float growTicks;

        BloodDecal(double x, double y, double z, float yawDeg, float maxScaleX, float maxScaleZ, boolean isTrail, long createdTick) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.yawDeg = yawDeg;
            this.maxScaleX = maxScaleX;
            this.maxScaleZ = maxScaleZ;
            this.isTrail = isTrail;
            this.createdTick = createdTick;
            this.growTicks = isTrail ? 100f : 0f;
        }
    }

    private static final Deque<BloodDecal> DECALS = new ArrayDeque<>();
    private static final Map<UUID, BloodDecal> ACTIVE_POOLS = new HashMap<>();
    private static final Map<UUID, Vec3> LAST_TRAIL_POS = new HashMap<>();

    private DownedWorldEffects() {
    }

    public static void clear() {
        DECALS.clear();
        ACTIVE_POOLS.clear();
        LAST_TRAIL_POS.clear();
    }

    public static void tick(ClientLevel level) {
        long gameTime = level.getGameTime();
        RandomSource rand = level.random;

        Iterator<BloodDecal> it = DECALS.iterator();
        while (it.hasNext()) {
            BloodDecal d = it.next();
            if (gameTime - d.createdTick > DECAL_LIFETIME_TICKS) {
                it.remove();
            } else if (!d.isTrail && d.growTicks < 100f) {
                d.growTicks += 1.0f;
            }
        }

        Minecraft mc = Minecraft.getInstance();
        for (Player player : level.players()) {
            PlayerDownedState state = player.getData(ModAttachments.PLAYER_DOWNED);
            UUID uuid = player.getUUID();

            if (!state.isDowned()) {
                ACTIVE_POOLS.remove(uuid);
                LAST_TRAIL_POS.remove(uuid);
                continue;
            }

            int ticks = state.getDownedPoseTicks();
            boolean isLocal1P = mc.player != null && player.getUUID().equals(mc.player.getUUID())
                    && mc.options.getCameraType().isFirstPerson();

            // 1. Spawn expanding blood pool beneath landed torso at floor-slam moment (tick 12)
            if (!state.isHypothermia() && ticks >= 12 && !ACTIVE_POOLS.containsKey(uuid)) {
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(player, 0.0f);
                Vec3 torso = anchors.torsoMid();
                BloodDecal pool = new BloodDecal(torso.x, player.getY(), torso.z,
                        state.getFallYaw() + 20f, 1.38f, 1.58f, false, gameTime);
                addDecal(pool);
                ACTIVE_POOLS.put(uuid, pool);
                LAST_TRAIL_POS.put(uuid, new Vec3(player.getX(), player.getY(), player.getZ()));
            }

            // 2. Heavy whole-body floor-slam carpet dust burst under pelvis, torso, and head (ticks 11..30)!
            boolean slamBeat = ticks >= 11 && ticks <= 30;
            if (slamBeat) {
                DownedPoseMath.WorldAnchors dustAnchors = DownedPoseMath.computeVictimAnchors(player, 0.0f);
                int count = (ticks <= 16) ? (isLocal1P ? 3 : 7) : (isLocal1P ? 0 : 1);
                for (int i = 0; i < count; i++) {
                    Vec3 center = player.position();
                    if (dustAnchors != null) {
                        center = (i % 3 == 0) ? dustAnchors.pelvis()
                                : (i % 3 == 1) ? dustAnchors.torsoMid()
                                : dustAnchors.headCenter();
                    }
                    double angle = rand.nextDouble() * Mth.TWO_PI;
                    double rad = 0.16 + rand.nextDouble() * 0.46;
                    double px = center.x + Math.cos(angle) * rad;
                    double py = player.getY() + 0.04 + rand.nextDouble() * 0.12;
                    double pz = center.z + Math.sin(angle) * rad;
                    double speed = (slamBeat && ticks <= 15) ? (0.032 + rand.nextDouble() * 0.034) : (0.020 + rand.nextDouble() * 0.022);
                    double vx = Math.cos(angle) * speed;
                    double vy = 0.012 + rand.nextDouble() * 0.018;
                    double vz = Math.sin(angle) * speed;
                    boolean isPuff = rand.nextInt(3) != 0;
                    level.addParticle(
                            isPuff ? ModParticles.DUST_PUFF.get() : ModParticles.DUST_MOTE.get(),
                            px, py, pz, vx, vy, vz
                    );
                }
            }

            // 3. Drag OR desperate crawl smeared blood trail & carpet dust
            boolean movingDrag = state.isBeingDragged() && state.getDragPoseTicks() >= 8;
            boolean movingCrawl = state.clientCrawlWeight > 0.35f && state.clientCrawlSpeed > 0.12f;
            if (movingDrag || movingCrawl) {
                Vec3 curr = player.position();
                Vec3 last = LAST_TRAIL_POS.get(uuid);
                if (last == null) {
                    LAST_TRAIL_POS.put(uuid, curr);
                } else {
                    double dx = curr.x - last.x;
                    double dz = curr.z - last.z;
                    double dist = Math.hypot(dx, dz);
                    double threshold = movingDrag ? 0.55 : 0.72;
                    if (dist >= threshold) {
                        float trailYaw = (float) (Math.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                        double mx = (curr.x + last.x) * 0.5;
                        double my = Math.max(curr.y, last.y);
                        double mz = (curr.z + last.z) * 0.5;
                        float width = movingDrag ? 1.06f : 0.78f;
                        if (!state.isHypothermia()) {
                            addDecal(new BloodDecal(mx, my, mz, trailYaw, width, (float) Math.min(1.42, dist * 1.38), true, gameTime));
                        }
                        LAST_TRAIL_POS.put(uuid, curr);
                    }
                }

                if ((movingDrag && state.clientDragSpeed > 0.18f && (gameTime % (isLocal1P ? 3 : 2) == 0))
                        || (movingCrawl && (gameTime % 6 == 0))) {
                    int puffs = (movingDrag && !isLocal1P) ? 2 : 1;
                    for (int i = 0; i < puffs; i++) {
                        double px = player.getX() + (rand.nextDouble() - 0.5) * 0.78;
                        double py = player.getY() + 0.05 + rand.nextDouble() * 0.14;
                        double pz = player.getZ() + (rand.nextDouble() - 0.5) * 0.78;
                        level.addParticle(
                                rand.nextInt(3) != 0 ? ModParticles.DUST_PUFF.get() : ModParticles.DUST_MOTE.get(),
                                px, py, pz,
                                (rand.nextDouble() - 0.5) * 0.016,
                                0.011 + rand.nextDouble() * 0.014,
                                (rand.nextDouble() - 0.5) * 0.016
                        );
                    }
                }
            }

            // 4. Warm emerald-gold healing sparkles rising around chest during active rescue
            if (state.isBeingRescued() && (gameTime % 2 == 0)) {
                double px = player.getX() + (rand.nextDouble() - 0.5) * 0.76;
                double py = player.getY() + 0.16 + rand.nextDouble() * 0.28;
                double pz = player.getZ() + (rand.nextDouble() - 0.5) * 0.76;
                level.addParticle(
                        ModParticles.HEAL_SPARK.get(),
                        px, py, pz,
                        (rand.nextDouble() - 0.5) * 0.008,
                        0.026 + rand.nextDouble() * 0.018,
                        (rand.nextDouble() - 0.5) * 0.008
                );
            }
        }
    }

    private static void addDecal(BloodDecal decal) {
        while (DECALS.size() >= MAX_DECALS) {
            DECALS.pollFirst();
        }
        DECALS.addLast(decal);
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        long gameTime = level.getGameTime();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        boolean renderedAny = false;

        int idx = 0;
        for (BloodDecal d : DECALS) {
            if (camPos.distanceToSqr(d.x, d.y, d.z) > 48.0 * 48.0) {
                idx++;
                continue;
            }
            float ageTicks = (gameTime - d.createdTick) + partialTick;
            float fadeOut = 1.0f - Mth.clamp((ageTicks - (DECAL_LIFETIME_TICKS - 200f)) / 200f, 0f, 1f);
            float alpha = (d.isTrail ? 0.78f : 0.88f) * fadeOut;
            if (alpha <= 0.02f) {
                idx++;
                continue;
            }

            float grow = d.isTrail ? 1.0f : smoothstep(0f, 1f, Mth.clamp((d.growTicks + partialTick) / 65f, 0f, 1f));
            float sx = d.isTrail ? d.maxScaleX : Mth.lerp(grow, 0.36f, d.maxScaleX);
            float sz = d.isTrail ? d.maxScaleZ : Mth.lerp(grow, 0.40f, d.maxScaleZ);

            double yOff = 0.011 + (idx % 16) * 0.00045;
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(d.x, d.y + 0.15, d.z));

            poseStack.pushPose();
            poseStack.translate(d.x - camPos.x, d.y + yOff - camPos.y, d.z - camPos.z);
            poseStack.mulPose(Axis.YP.rotationDegrees(-d.yawDeg));
            Matrix4f mat = poseStack.last().pose();

            RenderType rt = RenderType.entityTranslucent(d.isTrail ? DRAG_TRAIL_TEX : BLOOD_POOL_TEX);
            VertexConsumer vc = bufferSource.getBuffer(rt);
            int color = FastColor.ARGB32.colorFromFloat(alpha, 1f, 1f, 1f);
            float hx = sx * 0.5f;
            float hz = sz * 0.5f;

            vc.addVertex(mat, -hx, 0f, hz).setColor(color).setUv(0f, 1f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0f, 1f, 0f);
            vc.addVertex(mat, hx, 0f, hz).setColor(color).setUv(1f, 1f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0f, 1f, 0f);
            vc.addVertex(mat, hx, 0f, -hz).setColor(color).setUv(1f, 0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0f, 1f, 0f);
            vc.addVertex(mat, -hx, 0f, -hz).setColor(color).setUv(0f, 0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0f, 1f, 0f);

            poseStack.popPose();
            renderedAny = true;
            idx++;
        }

        // Render grounded 3D Openable Floor Medkit beside victim (visible in BOTH 1P and 3P once placed!)
        // + 3P Rescuer's held bandage compress pad during active wound treatment
        for (Player rescuer : level.players()) {
            PlayerDownedState rs = rescuer.getData(ModAttachments.PLAYER_DOWNED);
            if (!rs.isActorInRescueVisual() || !rs.isActorVisualRescueMedkit() || rs.isActorLiftingUp()) {
                continue;
            }
            float contact = rs.getActorRescueContact(partialTick);
            if (contact <= 0.12f) {
                continue;
            }
            UUID targetId = rs.getActorVisualRescueTargetUuid();
            Player victim = targetId != null ? level.getPlayerByUUID(targetId) : null;
            if (victim == null) {
                continue;
            }

            PlayerDownedState vs = victim.getData(ModAttachments.PLAYER_DOWNED);
            float pct = vs.getRescueProgress(partialTick);
            boolean isLocal1P = mc.player != null && rescuer.getUUID().equals(mc.player.getUUID())
                    && mc.options.getCameraType().isFirstPerson();

            // Once placed onto carpet (pct >= 0.15 in 1P, or from kneel-in in 3P), render openable 3D Medkit on floor!
            if (!isLocal1P || pct >= 0.15f) {
                DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, partialTick);
                double vdx = Mth.lerp(partialTick, victim.xo, victim.getX()) - Mth.lerp(partialTick, rescuer.xo, rescuer.getX());
                double vdz = Mth.lerp(partialTick, victim.zo, victim.getZ()) - Mth.lerp(partialTick, rescuer.zo, rescuer.getZ());
                float rYawDeg = (vdx * vdx + vdz * vdz > 0.01)
                        ? (float) (Math.atan2(-vdx, vdz) * Mth.RAD_TO_DEG)
                        : Mth.rotLerp(partialTick, rescuer.yBodyRotO, rescuer.yBodyRot);
                float rYawRad = rYawDeg * Mth.DEG_TO_RAD;
                Vec3 aRight = new Vec3(-Mth.cos(rYawRad), 0.0, -Mth.sin(rYawRad));

                float placeK = smoothstep(0.0f, 0.18f, pct);
                Vec3 startCarry = anchors.chestWound().add(aRight.scale(0.18)).add(0.0, 0.24, 0.0);
                Vec3 kitPos = isLocal1P ? anchors.medkitFloorPos() : startCarry.lerp(anchors.medkitFloorPos(), placeK);

                // Lid snaps open 108 deg after placement (0.16..0.28), stays open while pulling bandages, snaps shut at 0.80..0.94!
                float openIn = smoothstep(0.15f, 0.27f, pct);
                float closeOut = 1.0f - smoothstep(0.80f, 0.94f, pct);
                float lidAngleRad = openIn * closeOut * 1.88f; // ~108 degrees
                float scale = Mth.lerp(contact, 0.65f, 1.0f) * (1.0f - smoothstep(0.92f, 1.0f, pct) * 0.35f);

                int light = LevelRenderer.getLightColor(level, BlockPos.containing(kitPos.x, kitPos.y + 0.15, kitPos.z));
                poseStack.pushPose();
                poseStack.translate(kitPos.x - camPos.x, kitPos.y - camPos.y, kitPos.z - camPos.z);
                poseStack.mulPose(Axis.YP.rotation(-rYawRad + 0.35f));
                renderOpenableMedkit3D(poseStack, bufferSource, light, scale, lidAngleRad);
                poseStack.popPose();

                // 3P held bandage compress over victim's chest wound during treatment (0.34..0.78)
                if (!isLocal1P && pct >= 0.34f && pct < 0.78f) {
                    Vec3 aFwd = new Vec3(-Mth.sin(rYawRad), 0.0, Mth.cos(rYawRad));
                    float wrapPhase = ((pct - 0.38f) / 0.40f) * Mth.TWO_PI * 2.0f;
                    Vec3 padPos = anchors.chestWound()
                            .add(aRight.scale(Mth.cos(wrapPhase) * 0.06))
                            .add(aFwd.scale(Mth.sin(wrapPhase) * 0.05))
                            .add(0.0, 0.035, 0.0);
                    poseStack.pushPose();
                    poseStack.translate(padPos.x - camPos.x, padPos.y - camPos.y, padPos.z - camPos.z);
                    poseStack.mulPose(Axis.YP.rotation(-rYawRad + Mth.sin(wrapPhase) * 0.25f));
                    renderBandageCompress3D(poseStack, bufferSource, light, 1.0f);
                    poseStack.popPose();
                }
                renderedAny = true;
            }
        }

        if (renderedAny) {
            bufferSource.endBatch();
        }
    }

    /**
     * Renders a 2-part hinged 3D Medkit sitting on the floor:
     * - Base tray containing sterile ivory gauze interior
     * - Hinged upper lid with crimson cross swinging open around rear hinge by {@code lidOpenRad}
     */
    public static void renderOpenableMedkit3D(
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            float scale, float lidOpenRad) {
        float sx = 0.25f * scale;
        float baseH = 0.095f * scale;
        float lidH = 0.048f * scale;
        float sz = 0.175f * scale;

        // 1. Lower base case (centered vertically at y = 0)
        poseStack.pushPose();
        renderMedkit3DBox(poseStack, bufferSource, packedLight, sx, baseH, sz);
        // Inner white gauze tray visible when lid is open
        if (lidOpenRad > 0.08f) {
            poseStack.translate(0f, baseH * 0.44f, 0f);
            renderMedkitTrayInsert(poseStack, bufferSource, packedLight, sx * 0.84f, 0.016f * scale, sz * 0.80f);
        }
        poseStack.popPose();

        // 2. Hinged upper lid pivoting around rear top edge (y = +baseH/2, z = -sz/2)
        poseStack.pushPose();
        poseStack.translate(0f, baseH * 0.5f, -sz * 0.5f);
        poseStack.mulPose(Axis.XP.rotation(-lidOpenRad));
        poseStack.translate(0f, lidH * 0.5f, sz * 0.5f);
        renderMedkit3DBox(poseStack, bufferSource, packedLight, sx, lidH, sz);
        poseStack.popPose();
    }

    /**
     * Renders a compact sterile gauze/compress pad pressed onto the wound during treatment.
     */
    public static void renderBandageCompress3D(
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, float scale) {
        renderMedkitTrayInsert(poseStack, bufferSource, packedLight,
                0.095f * scale, 0.032f * scale, 0.075f * scale);
    }

    private static void renderMedkitTrayInsert(
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            float sx, float sy, float sz) {
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(RenderType.entitySolid(MEDKIT_TEX));
        float hx = sx * 0.5f;
        float hy = sy * 0.5f;
        float hz = sz * 0.5f;
        // Ivory/red cross center sub-region of medkit.png
        float u0 = 4.0f / 16.0f;
        float u1 = 12.0f / 16.0f;
        float v0 = 6.0f / 16.0f;
        float v1 = 13.0f / 16.0f;

        addBoxFace(vc, pose, packedLight, -hx, hy, hz, u0, v1, hx, hy, hz, u1, v1, hx, hy, -hz, u1, v0, -hx, hy, -hz, u0, v0, 0f, 1f, 0f);
        addBoxFace(vc, pose, packedLight, -hx, -hy, -hz, u0, v1, hx, -hy, -hz, u1, v1, hx, -hy, hz, u1, v0, -hx, -hy, hz, u0, v0, 0f, -1f, 0f);
        addBoxFace(vc, pose, packedLight, -hx, -hy, hz, u0, v1, hx, -hy, hz, u1, v1, hx, hy, hz, u1, v0, -hx, hy, hz, u0, v0, 0f, 0f, 1f);
        addBoxFace(vc, pose, packedLight, hx, -hy, -hz, u0, v1, -hx, -hy, -hz, u1, v1, -hx, hy, -hz, u1, v0, hx, hy, -hz, u0, v0, 0f, 0f, -1f);
        addBoxFace(vc, pose, packedLight, hx, -hy, hz, u0, v1, hx, -hy, -hz, u1, v1, hx, hy, -hz, u1, v0, hx, hy, hz, u0, v0, 1f, 0f, 0f);
        addBoxFace(vc, pose, packedLight, -hx, -hy, -hz, u0, v1, -hx, -hy, hz, u1, v1, -hx, hy, hz, u1, v0, -hx, hy, -hz, u0, v0, -1f, 0f, 0f);
    }

    public static void renderMedkit3DBox(
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            float sx, float sy, float sz) {
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(RenderType.entitySolid(MEDKIT_TEX));
        float hx = sx * 0.5f;
        float hy = sy * 0.5f;
        float hz = sz * 0.5f;
        float u0 = 1.0f / 16.0f;
        float u1 = 15.0f / 16.0f;
        float v0 = 4.0f / 16.0f;
        float v1 = 15.0f / 16.0f;

        addBoxFace(vc, pose, packedLight, -hx, hy, hz, u0, v1, hx, hy, hz, u1, v1, hx, hy, -hz, u1, v0, -hx, hy, -hz, u0, v0, 0f, 1f, 0f);
        addBoxFace(vc, pose, packedLight, -hx, -hy, -hz, u0, v1, hx, -hy, -hz, u1, v1, hx, -hy, hz, u1, v0, -hx, -hy, hz, u0, v0, 0f, -1f, 0f);
        addBoxFace(vc, pose, packedLight, -hx, -hy, hz, u0, v1, hx, -hy, hz, u1, v1, hx, hy, hz, u1, v0, -hx, hy, hz, u0, v0, 0f, 0f, 1f);
        addBoxFace(vc, pose, packedLight, hx, -hy, -hz, u0, v1, -hx, -hy, -hz, u1, v1, -hx, hy, -hz, u1, v0, hx, hy, -hz, u0, v0, 0f, 0f, -1f);
        addBoxFace(vc, pose, packedLight, hx, -hy, hz, u0, v1, hx, -hy, -hz, u1, v1, hx, hy, -hz, u1, v0, hx, hy, hz, u0, v0, 1f, 0f, 0f);
        addBoxFace(vc, pose, packedLight, -hx, -hy, -hz, u0, v1, -hx, -hy, hz, u1, v1, -hx, hy, hz, u1, v0, -hx, hy, -hz, u0, v0, -1f, 0f, 0f);
    }

    private static void addBoxFace(
            VertexConsumer vc, PoseStack.Pose pose, int light,
            float x0, float y0, float z0, float u0, float v0,
            float x1, float y1, float z1, float u1, float v1,
            float x2, float y2, float z2, float u2, float v2,
            float x3, float y3, float z3, float u3, float v3,
            float nx, float ny, float nz) {
        vc.addVertex(pose, x0, y0, z0).setColor(0xFFFFFFFF).setUv(u0, v0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x1, y1, z1).setColor(0xFFFFFFFF).setUv(u1, v1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x2, y2, z2).setColor(0xFFFFFFFF).setUv(u2, v2)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x3, y3, z3).setColor(0xFFFFFFFF).setUv(u3, v3)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }
}
