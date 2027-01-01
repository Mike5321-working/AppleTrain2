package com.mike5321.appletrain.client.shove;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.downed.DownedClientController;
import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.PlayerStaminaAccess;
import com.mike5321.appletrain.game.ShoveSystem;
import com.mike5321.appletrain.game.WeaponTargeting;
import com.mike5321.appletrain.network.ShoveEventS2CPayload;
import com.mike5321.appletrain.network.ShoveRequestC2SPayload;
import com.mike5321.appletrain.registry.ModParticles;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerShoveState;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Client-side controller for the in-game tap-F shove system:
 * <ul>
 *   <li>Close-quarters target acquisition (crosshair + narrow frontal cone fallback)</li>
 *   <li>C2S request dispatch and immediate cooldown / low-stamina feedback</li>
 *   <li>S2C shove event handling: animation start, stamina sync, perspective-separated audio, dust VFX</li>
 *   <li>First-person camera choreography (pusher thrust nod + directional victim stagger recoil) and subtle impact vignette</li>
 * </ul>
 */
public final class ShoveClientController {
    private static final ResourceLocation VIGNETTE_TEX = AppleTrainMod.id("textures/misc/tunnel_vignette.png");

    private ShoveClientController() {
    }

    /** Finds a valid standing player directly ahead within shove reach. */
    public static @Nullable Player findShoveTarget(@NotNull Minecraft client) {
        LocalPlayer local = client.player;
        ClientLevel level = client.level;
        if (local == null || level == null || client.screen != null || client.getOverlay() != null
                || client.isPaused() || !client.isWindowActive()
                || DownedClientController.getHoveredDownedTarget() != null
                || !ShoveSystem.canShoveInGame(local)) {
            return null;
        }

        // 1. Exact crosshair entity hit
        if (client.hitResult instanceof EntityHitResult hit
                && hit.getEntity() instanceof Player target
                && ShoveSystem.canTargetBeShoved(local, target, GameConstants.SHOVE_RANGE)) {
            return target;
        }

        // 2. Slightly forgiving inflated raycast (respects walls/doors)
        HitResult traced = WeaponTargeting.trace(local, GameConstants.SHOVE_RANGE);
        if (traced instanceof EntityHitResult hit
                && hit.getEntity() instanceof Player target
                && ShoveSystem.canTargetBeShoved(local, target, GameConstants.SHOVE_RANGE)) {
            return target;
        }

        // 3. Tight close-quarters frontal cone fallback (within 2.15m, narrow cone) for cramped train corridors
        float yawRad = local.getYRot() * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yawRad), 0.0, Mth.cos(yawRad));
        Player best = null;
        double bestScore = Double.MAX_VALUE;
        for (Player candidate : level.players()) {
            if (!ShoveSystem.canTargetBeShoved(local, candidate, 2.15)) {
                continue;
            }
            Vec3 horiz = new Vec3(candidate.getX() - local.getX(), 0.0, candidate.getZ() - local.getZ());
            double dist = horiz.length();
            if (dist > 0.15) {
                double dot = horiz.scale(1.0 / dist).dot(forward);
                if (dot < 0.78) {
                    continue;
                }
                double score = dist * (1.4 - dot);
                if (score < bestScore) {
                    bestScore = score;
                    best = candidate;
                }
            } else {
                return candidate;
            }
        }
        return best;
    }

    /** Triggered when the player releases a short tap of [F] (below the hold-F interaction menu threshold). */
    public static boolean tryTriggerShove(@NotNull Minecraft client, @Nullable Player initialCandidate) {
        LocalPlayer local = client.player;
        if (local == null || !ShoveSystem.canShoveInGame(local)) {
            return false;
        }
        Player target = findShoveTarget(client);
        if (target == null && initialCandidate != null
                && ShoveSystem.canTargetBeShoved(local, initialCandidate, GameConstants.SHOVE_RANGE)) {
            target = initialCandidate;
        }
        if (target == null) {
            return false;
        }

        PlayerShoveState shove = local.getData(ModAttachments.PLAYER_SHOVE);
        if (shove.isOnCooldown()) {
            float sec = Math.max(0.1f, shove.getCooldownTicks() / 20.0f);
            local.displayClientMessage(
                    Component.translatable("appletrain.shove.cooldown", String.format("%.1f", sec)), true);
            return true;
        }
        if (!ShoveSystem.hasEnoughStamina(local)) {
            local.displayClientMessage(Component.translatable("appletrain.shove.low_stamina"), true);
            return true;
        }

        PacketDistributor.sendToServer(new ShoveRequestC2SPayload(target.getId()));
        return true;
    }

    public static void onShoveEvent(@NotNull ShoveEventS2CPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer local = mc.player;
        if (level == null) {
            return;
        }

        Entity pusherEnt = level.getEntity(payload.pusherEntityId());
        Entity targetEnt = level.getEntity(payload.targetEntityId());
        Player pusher = pusherEnt instanceof Player p ? p : null;
        Player target = targetEnt instanceof Player p ? p : null;

        if (pusher != null) {
            pusher.getData(ModAttachments.PLAYER_SHOVE)
                    .beginPush(payload.pushYawDeg(), payload.pusherCooldownTicks());
            if (pusher == local && pusher instanceof PlayerStaminaAccess access) {
                access.appletrain$setStaminaTicks(payload.pusherNewStaminaTicks());
                if (access.appletrain$isSprintExhausted() && pusher.isSprinting()) {
                    pusher.setSprinting(false);
                }
            }
        }

        boolean localWasHit = target != null && target == local;
        if (target != null) {
            target.getData(ModAttachments.PLAYER_SHOVE)
                    .beginHit(payload.dirX(), payload.dirZ(), localWasHit, payload.enforcePlayArea());
            if (localWasHit) {
                target.setDeltaMovement(0.0, Math.min(target.getDeltaMovement().y, 0.0), 0.0);
            }
        }

        // Perspective-separated shove audio produced with owoevan-dev/sfx-skill
        RandomSource random = level.getRandom();
        if (localWasHit) {
            float hitPitch = 0.95f + random.nextFloat() * 0.10f;
            mc.getSoundManager().play(SimpleSoundInstance.forUI(ModSounds.SHOVE_HIT.get(), hitPitch, 0.92f));
        }
        if (target != null || pusher != null) {
            double mx;
            double my;
            double mz;
            if (pusher != null && target != null) {
                mx = (pusher.getX() + target.getX()) * 0.5;
                my = (pusher.getY() + target.getY()) * 0.5 + 1.15;
                mz = (pusher.getZ() + target.getZ()) * 0.5;
            } else {
                Player ref = target != null ? target : pusher;
                mx = ref.getX();
                my = ref.getY() + 1.15;
                mz = ref.getZ();
            }
            float pushVol = localWasHit ? 0.35f : 0.92f;
            float pushPitch = 0.95f + random.nextFloat() * 0.10f;
            level.playLocalSound(mx, my, mz, ModSounds.SHOVE_PUSH.get(), SoundSource.PLAYERS, pushVol, pushPitch, false);

            // Subtle chest contact & boot scuff particles
            if (target != null) {
                for (int i = 0; i < 4; i++) {
                    double ox = (random.nextDouble() - 0.5) * 0.34;
                    double oy = (random.nextDouble() - 0.5) * 0.24;
                    double oz = (random.nextDouble() - 0.5) * 0.34;
                    level.addParticle(
                            ModParticles.DUST_MOTE.get(),
                            mx + ox, my + oy, mz + oz,
                            payload.dirX() * 0.045 + ox * 0.06,
                            0.015 + random.nextDouble() * 0.02,
                            payload.dirZ() * 0.045 + oz * 0.06
                    );
                }
                for (int i = 0; i < 3; i++) {
                    double ox = (random.nextDouble() - 0.5) * 0.28;
                    double oz = (random.nextDouble() - 0.5) * 0.28;
                    level.addParticle(
                            ModParticles.DUST_PUFF.get(),
                            target.getX() + ox, target.getY() + 0.06, target.getZ() + oz,
                            -payload.dirX() * 0.03,
                            0.015 + random.nextDouble() * 0.015,
                            -payload.dirZ() * 0.03
                    );
                }
            }
        }
    }

    // ---- First-Person Camera Choreography & Impact Vignette ----

    public static float computeCameraPitchOffsetDegrees(@NotNull Player player, float partialTick) {
        if (!player.hasData(ModAttachments.PLAYER_SHOVE)) {
            return 0f;
        }
        PlayerShoveState shove = player.getData(ModAttachments.PLAYER_SHOVE);
        float scale = ClientConfig.isScreenShakeDisabled() ? 0.25f : 1.0f;
        float pitch = 0f;

        if (shove.isPushing()) {
            float p = shove.getPushProgress(partialTick);
            float coil = DownedPoseMath.smoothstep(0.0f, 0.14f, p) * (1.0f - DownedPoseMath.smoothstep(0.14f, 0.26f, p));
            float thrust = DownedPoseMath.smoothstep(0.12f, 0.28f, p) * (1.0f - DownedPoseMath.smoothstep(0.40f, 0.96f, p));
            pitch += (-1.2f * coil + 2.6f * thrust);
        }

        if (shove.isHitStaggering()) {
            float h = shove.getHitProgress(partialTick);
            float front = computeFrontImpactFactor(player, shove);
            float imp = impactImpulse(h);
            float sway = staggerRecoverySway(h);
            // Front shove snaps chin upward (-pitch) then nods forward catching balance; back shove pitches downward (+pitch)
            float dirSign = front >= 0f ? -1.0f : 1.0f;
            float mag = 0.55f + 0.45f * Math.abs(front);
            pitch += dirSign * (6.8f * mag * imp - 2.1f * mag * sway);
        }
        return pitch * scale;
    }

    public static float computeCameraRollDegrees(@NotNull Player player, float partialTick) {
        if (!player.hasData(ModAttachments.PLAYER_SHOVE)) {
            return 0f;
        }
        PlayerShoveState shove = player.getData(ModAttachments.PLAYER_SHOVE);
        float scale = ClientConfig.isScreenShakeDisabled() ? 0.25f : 1.0f;
        float roll = 0f;

        if (shove.isPushing()) {
            float p = shove.getPushProgress(partialTick);
            float thrust = DownedPoseMath.smoothstep(0.12f, 0.30f, p) * (1.0f - DownedPoseMath.smoothstep(0.42f, 0.95f, p));
            roll += 1.7f * thrust;
        }

        if (shove.isHitStaggering()) {
            float h = shove.getHitProgress(partialTick);
            float side = computeSideImpactFactor(player, shove);
            float effectiveSide = Math.abs(side) >= 0.22f ? side : (side >= 0f ? 0.55f : -0.55f);
            float imp = impactImpulse(h);
            float sway = staggerRecoverySway(h);
            roll += effectiveSide * (6.6f * imp - 2.4f * sway);
        }
        return roll * scale;
    }

    public static float computeCameraYawOffsetDegrees(@NotNull Player player, float partialTick) {
        if (!player.hasData(ModAttachments.PLAYER_SHOVE)) {
            return 0f;
        }
        PlayerShoveState shove = player.getData(ModAttachments.PLAYER_SHOVE);
        if (!shove.isHitStaggering()) {
            return 0f;
        }
        float scale = ClientConfig.isScreenShakeDisabled() ? 0.25f : 1.0f;
        float h = shove.getHitProgress(partialTick);
        float side = computeSideImpactFactor(player, shove);
        return (-side * 3.6f * impactImpulse(h)) * scale;
    }

    public static float computeFovMultiplier(@NotNull Player player, float partialTick) {
        if (!player.hasData(ModAttachments.PLAYER_SHOVE)) {
            return 1.0f;
        }
        PlayerShoveState shove = player.getData(ModAttachments.PLAYER_SHOVE);
        float mult = 1.0f;
        if (shove.isPushing()) {
            float p = shove.getPushProgress(partialTick);
            float thrust = DownedPoseMath.smoothstep(0.14f, 0.30f, p) * (1.0f - DownedPoseMath.smoothstep(0.38f, 0.85f, p));
            mult += 0.018f * thrust;
        }
        if (shove.isHitStaggering()) {
            float h = shove.getHitProgress(partialTick);
            mult += 0.036f * impactImpulse(h);
        }
        return mult;
    }

    public static void renderPostFx(@NotNull GuiGraphics guiGraphics, @NotNull DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null
                || !mc.options.getCameraType().isFirstPerson()
                || !player.hasData(ModAttachments.PLAYER_SHOVE)) {
            return;
        }
        PlayerShoveState shove = player.getData(ModAttachments.PLAYER_SHOVE);
        if (!shove.isHitStaggering()) {
            return;
        }
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        float h = shove.getHitProgress(partialTick);
        float alpha = impactImpulse(h) * 0.24f;
        if (alpha <= 0.008f) {
            return;
        }

        int w = guiGraphics.guiWidth();
        int hPx = guiGraphics.guiHeight();
        guiGraphics.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, VIGNETTE_TEX);
        RenderSystem.setShaderColor(0.95f, 0.88f, 0.82f, alpha);

        Matrix4f mat = guiGraphics.pose().last().pose();
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buf.addVertex(mat, 0, hPx, 0).setUv(0f, 1f);
        buf.addVertex(mat, w, hPx, 0).setUv(1f, 1f);
        buf.addVertex(mat, w, 0, 0).setUv(1f, 0f);
        buf.addVertex(mat, 0, 0, 0).setUv(0f, 0f);
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /**
     * Returns +1 when the shove came directly from in front of {@code player} (pushed backward),
     * and -1 when shoved from behind (pushed forward).
     */
    public static float computeFrontImpactFactor(@NotNull Player player, @NotNull PlayerShoveState shove) {
        float yawRad = player.getYRot() * Mth.DEG_TO_RAD;
        float fwdX = -Mth.sin(yawRad);
        float fwdZ = Mth.cos(yawRad);
        return Mth.clamp(-(shove.getHitDirX() * fwdX + shove.getHitDirZ() * fwdZ), -1.0f, 1.0f);
    }

    /**
     * Returns +1 when shoved toward {@code player}'s right, -1 toward {@code player}'s left.
     */
    public static float computeSideImpactFactor(@NotNull Player player, @NotNull PlayerShoveState shove) {
        float yawRad = player.getYRot() * Mth.DEG_TO_RAD;
        float rightX = -Mth.cos(yawRad);
        float rightZ = -Mth.sin(yawRad);
        return Mth.clamp(shove.getHitDirX() * rightX + shove.getHitDirZ() * rightZ, -1.0f, 1.0f);
    }

    /** Fast rise (4..22%) synced to pusher palm contact, followed by crisp exponential decay. */
    public static float impactImpulse(float h) {
        float rise = DownedPoseMath.smoothstep(0.04f, 0.22f, h);
        float decay = (float) Math.exp(-Math.max(0f, h - 0.04f) * 4.2f) * (1.0f - DownedPoseMath.smoothstep(0.70f, 1.0f, h));
        return Mth.clamp(rise * decay * 1.48f, 0.0f, 1.0f);
    }

    /** Secondary damped balance-catch counter-sway after initial impact. */
    public static float staggerRecoverySway(float h) {
        float env = DownedPoseMath.smoothstep(0.14f, 0.34f, h) * (1.0f - DownedPoseMath.smoothstep(0.55f, 1.0f, h));
        return env * Mth.sin((h - 0.14f) * Mth.PI * 2.2f);
    }
}
