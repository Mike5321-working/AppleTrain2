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
 * Renders floor blood pools, smeared drag blood trails, and emits V8 soft carpet dust
 * and warm emerald healing sparkles for all downed players on the client.
 * Uses standard entity translucent quad passes for full Vanilla, Sodium, and Iris compatibility.
 */
public final class DownedWorldEffects {
    private static final ResourceLocation BLOOD_POOL_TEX = AppleTrainMod.id("textures/misc/blood_pool.png");
    private static final ResourceLocation DRAG_TRAIL_TEX = AppleTrainMod.id("textures/misc/drag_blood_trail.png");
    private static final ResourceLocation MEDKIT_TEX = AppleTrainMod.id("textures/item/medkit.png");

    private static final int MAX_DECALS = 96;
    private static final long DECAL_LIFETIME_TICKS = 20L * 95L; // ~95s or until round end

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

        // Expire old decals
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

            int ticks = state.getDownedTicks();
            boolean isLocal1P = mc.player != null && player.getUUID().equals(mc.player.getUUID())
                    && mc.options.getCameraType().isFirstPerson();

            // 1. Spawn expanding blood pool at impact moment (u >= 0.82 -> tick 14)
            if (ticks >= 14 && !ACTIVE_POOLS.containsKey(uuid)) {
                Vec3 origin = state.getFallOrigin();
                float yaw = state.getFallYaw();
                float yawRad = yaw * Mth.DEG_TO_RAD;
                double cx = origin.x - Mth.sin(yawRad) * 0.22;
                double cz = origin.z + Mth.cos(yawRad) * 0.22;
                BloodDecal pool = new BloodDecal(cx, origin.y, cz, yaw + 20f, 1.42f, 1.64f, false, gameTime);
                addDecal(pool);
                ACTIVE_POOLS.put(uuid, pool);
                LAST_TRAIL_POS.put(uuid, new Vec3(player.getX(), player.getY(), player.getZ()));
            }

            // 2. Fall slam carpet dust burst (V8: u >= 0.76 for ~1.8s)
            if (ticks >= 13 && ticks <= 42) {
                int count = (ticks <= 20) ? (isLocal1P ? 2 : 5) : (isLocal1P ? 0 : 1);
                for (int i = 0; i < count; i++) {
                    double angle = rand.nextDouble() * Mth.TWO_PI;
                    double rad = 0.25 + rand.nextDouble() * 0.55;
                    double px = player.getX() + Math.cos(angle) * rad;
                    double py = player.getY() + 0.06 + rand.nextDouble() * 0.14;
                    double pz = player.getZ() + Math.sin(angle) * rad;
                    double vx = Math.cos(angle) * (0.025 + rand.nextDouble() * 0.025);
                    double vy = 0.014 + rand.nextDouble() * 0.020;
                    double vz = Math.sin(angle) * (0.025 + rand.nextDouble() * 0.025);
                    boolean isPuff = rand.nextInt(3) != 0;
                    level.addParticle(
                            isPuff ? ModParticles.DUST_PUFF.get() : ModParticles.DUST_MOTE.get(),
                            px, py, pz, vx, vy, vz
                    );
                }
            }

            // 3. Drag smeared blood trail & billowing wake dust
            if (state.isBeingDragged() && state.getDragTicks() >= 8) {
                Vec3 curr = player.position();
                Vec3 last = LAST_TRAIL_POS.get(uuid);
                if (last == null) {
                    LAST_TRAIL_POS.put(uuid, curr);
                } else {
                    double dx = curr.x - last.x;
                    double dz = curr.z - last.z;
                    double dist = Math.hypot(dx, dz);
                    if (dist >= 0.55) {
                        float trailYaw = (float) (Math.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                        double mx = (curr.x + last.x) * 0.5;
                        double my = Math.max(curr.y, last.y);
                        double mz = (curr.z + last.z) * 0.5;
                        addDecal(new BloodDecal(mx, my, mz, trailYaw, 1.08f, (float) Math.min(1.45, dist * 1.40), true, gameTime));
                        LAST_TRAIL_POS.put(uuid, curr);
                    }
                }

                if (state.clientDragSpeed > 0.18f && (gameTime % (isLocal1P ? 3 : 2) == 0)) {
                    int puffs = isLocal1P ? 1 : 2;
                    for (int i = 0; i < puffs; i++) {
                        double px = player.getX() + (rand.nextDouble() - 0.5) * 0.85;
                        double py = player.getY() + 0.05 + rand.nextDouble() * 0.16;
                        double pz = player.getZ() + (rand.nextDouble() - 0.5) * 0.85;
                        boolean isPuff = rand.nextInt(3) != 0;
                        level.addParticle(
                                isPuff ? ModParticles.DUST_PUFF.get() : ModParticles.DUST_MOTE.get(),
                                px, py, pz,
                                (rand.nextDouble() - 0.5) * 0.018,
                                0.012 + rand.nextDouble() * 0.016,
                                (rand.nextDouble() - 0.5) * 0.018
                        );
                    }
                }
            }

            // 4. Warm emerald-gold healing sparkles rising during rescue
            if (state.isBeingRescued() && (gameTime % 2 == 0)) {
                double px = player.getX() + (rand.nextDouble() - 0.5) * 0.80;
                double py = player.getY() + 0.14 + rand.nextDouble() * 0.25;
                double pz = player.getZ() + (rand.nextDouble() - 0.5) * 0.80;
                level.addParticle(
                        ModParticles.HEAL_SPARK.get(),
                        px, py, pz,
                        (rand.nextDouble() - 0.5) * 0.008,
                        0.028 + rand.nextDouble() * 0.018,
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

            // Slight staggered y-offset prevents z-fighting with carpet/floor and overlapping trail quads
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

        // V8 3P Rescuer 3D Medkit pressed squarely onto victim's back (for other players or local player in 3P)
        for (Player rescuer : level.players()) {
            boolean isLocal1P = mc.player != null && rescuer.getUUID().equals(mc.player.getUUID())
                    && mc.options.getCameraType().isFirstPerson();
            if (isLocal1P) {
                continue;
            }
            PlayerDownedState rs = rescuer.getData(ModAttachments.PLAYER_DOWNED);
            if (!rs.isActorInRescueVisual() || !rs.isActorVisualRescueMedkit() || rs.isActorLiftingUp()) {
                continue;
            }
            float contact = rs.getActorRescueContact(partialTick);
            if (contact <= 0.12f) {
                continue;
            }
            UUID targetId = rs.getActorVisualRescueTargetUuid();
            if (targetId == null) {
                continue;
            }
            Player victim = level.getPlayerByUUID(targetId);
            if (victim == null) {
                continue;
            }
            DownedPoseMath.WorldAnchors anchors = DownedPoseMath.computeVictimAnchors(victim, partialTick);
            float t = (rescuer.tickCount + partialTick) / 20.0f;
            float work = rs.isRescuingSomeone() ? Mth.sin(t * 5.2f) : 0f;
            float workC = rs.isRescuingSomeone() ? Mth.cos(t * 5.2f) : 0f;
            float rYawRad = Mth.rotLerp(partialTick, rescuer.yBodyRotO, rescuer.yBodyRot) * Mth.DEG_TO_RAD;
            Vec3 rRight = new Vec3(-Mth.cos(rYawRad), 0.0, -Mth.sin(rYawRad));
            Vec3 rFwd = new Vec3(-Mth.sin(rYawRad), 0.0, Mth.cos(rYawRad));

            Vec3 kitPos = anchors.torsoMid()
                    .add(rRight.scale(0.08 + work * 0.055))
                    .add(rFwd.scale(workC * 0.045))
                    .add(0.0, 0.16 + Math.abs(work) * 0.025, 0.0);
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(kitPos.x, kitPos.y + 0.15, kitPos.z));

            poseStack.pushPose();
            poseStack.translate(kitPos.x - camPos.x, kitPos.y - camPos.y, kitPos.z - camPos.z);
            poseStack.mulPose(Axis.YP.rotation(-rYawRad + work * 0.14f));
            float s = Mth.lerp(contact, 0.55f, 1.0f);
            renderMedkit3DBox(poseStack, bufferSource, light, 0.22f * s, 0.15f * s, 0.14f * s);
            poseStack.popPose();
            renderedAny = true;
        }

        if (renderedAny) {
            bufferSource.endBatch();
        }
    }

    /**
     * Renders a crisp V8 3D voxel Medkit box (ivory case, steel rim, brass clasps, bold crimson cross)
     * centered at the current PoseStack origin with dimensions (sx, sy, sz).
     */
    public static void renderMedkit3DBox(
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            float sx, float sy, float sz) {
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(RenderType.entitySolid(MEDKIT_TEX));
        float hx = sx * 0.5f;
        float hy = sy * 0.5f;
        float hz = sz * 0.5f;
        // Exact 100%-opaque case region of appletrain:textures/item/medkit.png
        float u0 = 1.0f / 16.0f;
        float u1 = 15.0f / 16.0f;
        float v0 = 4.0f / 16.0f;
        float v1 = 15.0f / 16.0f;

        // +Y top
        addBoxFace(vc, pose, packedLight,
                -hx, hy, hz, u0, v1,
                 hx, hy, hz, u1, v1,
                 hx, hy, -hz, u1, v0,
                -hx, hy, -hz, u0, v0,
                0f, 1f, 0f);
        // -Y bottom
        addBoxFace(vc, pose, packedLight,
                -hx, -hy, -hz, u0, v1,
                 hx, -hy, -hz, u1, v1,
                 hx, -hy, hz, u1, v0,
                -hx, -hy, hz, u0, v0,
                0f, -1f, 0f);
        // +Z front
        addBoxFace(vc, pose, packedLight,
                -hx, -hy, hz, u0, v1,
                 hx, -hy, hz, u1, v1,
                 hx, hy, hz, u1, v0,
                -hx, hy, hz, u0, v0,
                0f, 0f, 1f);
        // -Z back
        addBoxFace(vc, pose, packedLight,
                 hx, -hy, -hz, u0, v1,
                -hx, -hy, -hz, u1, v1,
                -hx, hy, -hz, u1, v0,
                 hx, hy, -hz, u0, v0,
                0f, 0f, -1f);
        // +X right
        addBoxFace(vc, pose, packedLight,
                 hx, -hy, hz, u0, v1,
                 hx, -hy, -hz, u1, v1,
                 hx, hy, -hz, u1, v0,
                 hx, hy, hz, u0, v0,
                1f, 0f, 0f);
        // -X left
        addBoxFace(vc, pose, packedLight,
                -hx, -hy, -hz, u0, v1,
                -hx, -hy, hz, u1, v1,
                -hx, hy, hz, u1, v0,
                -hx, hy, -hz, u0, v0,
                -1f, 0f, 0f);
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
