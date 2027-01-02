package com.mike5321.appletrain.client.stamina;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side physiological feedback controller for sprint stamina depletion & 20% exhaustion penalty:
 * <ul>
 *   <li>Heavy breathless panting & arterial ear-rush pulse when stamina drops below 40%</li>
 *   <li>Intermittent strained coughing & camera reflex jolt inside the bottom 20% penalty / recovery lock zone</li>
 *   <li>First-person vertigo / dizziness Lissajous camera sway, FOV breathing wave, and counter-orbiting tunnel vignette</li>
 *   <li>Third-person spatialized panting & coughing for nearby breathless players on the train</li>
 * </ul>
 * Pure GuiGraphics + core shader quads — 100% compatible with Vanilla, Sodium, and Iris.
 */
public final class StaminaClientController {
    private static final ResourceLocation VIGNETTE_TEX = AppleTrainMod.id("textures/misc/tunnel_vignette.png");
    private static final ResourceLocation VEINS_TEX = AppleTrainMod.id("textures/misc/blood_veins_overlay.png");

    private static final double SPATIAL_AUDIO_RANGE_SQ = 15.0 * 15.0;
    private static final double VISUAL_TRACK_RANGE_SQ = 40.0 * 40.0;

    private static final class RemoteTrack {
        int pantTimer = 0;
        int coughTimer = 0;
        boolean wasInPenalty20 = false;
        float prevFatigue = 0f;
        float fatigue = 0f;
        float prevBreathPhase = 0f;
        float breathPhase = 0f;
        float prevCoughPulse = 0f;
        float coughPulse = 0f;
    }

    private static final Map<UUID, RemoteTrack> REMOTE_TRACKS = new HashMap<>();

    // Local 1P smoothed visual & audio envelopes
    private static float prevDizzyIntensity = 0f;
    private static float dizzyIntensity = 0f;
    private static float prevPenaltyIntensity = 0f;
    private static float penaltyIntensity = 0f;
    private static float prevSwayPhase = 0f;
    private static float swayPhase = 0f;

    // Local 3P / F5 smoothed fatigue & breathing envelopes
    private static float prevLocalFatigue = 0f;
    private static float localFatigue = 0f;
    private static float prevLocalBreathPhase = 0f;
    private static float localBreathPhase = 0f;

    private static float pulsePhase = 0f;
    private static int lastPulseCycle = -1;
    private static float prevPulseEnvelope = 0f;
    private static float pulseEnvelope = 0f;

    private static float prevCoughJolt = 0f;
    private static float coughJolt = 0f;
    private static float coughSide = 1f;
    private static float prevPantHeave = 0f;
    private static float pantHeave = 0f;

    private static int localPantTimer = 0;
    private static int localCoughTimer = 0;
    private static boolean localWasInPenalty20 = false;

    private StaminaClientController() {
    }

    public static void clear() {
        REMOTE_TRACKS.clear();
        prevDizzyIntensity = 0f;
        dizzyIntensity = 0f;
        prevPenaltyIntensity = 0f;
        penaltyIntensity = 0f;
        prevSwayPhase = 0f;
        swayPhase = 0f;
        prevLocalFatigue = 0f;
        localFatigue = 0f;
        prevLocalBreathPhase = 0f;
        localBreathPhase = 0f;
        pulsePhase = 0f;
        lastPulseCycle = -1;
        prevPulseEnvelope = 0f;
        pulseEnvelope = 0f;
        prevCoughJolt = 0f;
        coughJolt = 0f;
        coughSide = 1f;
        prevPantHeave = 0f;
        pantHeave = 0f;
        localPantTimer = 0;
        localCoughTimer = 0;
        localWasInPenalty20 = false;
    }

    public static void tick(Minecraft mc) {
        LocalPlayer local = mc.player;
        ClientLevel level = mc.level;
        if (local == null || level == null) {
            clear();
            return;
        }

        prevDizzyIntensity = dizzyIntensity;
        prevPenaltyIntensity = penaltyIntensity;
        prevSwayPhase = swayPhase;
        prevLocalFatigue = localFatigue;
        prevLocalBreathPhase = localBreathPhase;
        prevPulseEnvelope = pulseEnvelope;
        prevCoughJolt = coughJolt;
        prevPantHeave = pantHeave;

        coughJolt *= 0.72f;
        if (coughJolt < 0.005f) {
            coughJolt = 0f;
        }
        pantHeave *= 0.80f;
        if (pantHeave < 0.005f) {
            pantHeave = 0f;
        }

        var game = ClientStateCache.getGameState();
        if (game == null || !game.isRunning()) {
            decayLocalToIdle();
            REMOTE_TRACKS.clear();
            return;
        }

        tickLocalPlayer(mc, local);
        tickRemotePlayers(local, level);
    }

    private static void decayLocalToIdle() {
        dizzyIntensity = Mth.lerp(0.22f, dizzyIntensity, 0f);
        penaltyIntensity = Mth.lerp(0.22f, penaltyIntensity, 0f);
        localFatigue = Mth.lerp(0.20f, localFatigue, 0f);
        pulseEnvelope = Mth.lerp(0.25f, pulseEnvelope, 0f);
        if (dizzyIntensity < 0.005f) {
            dizzyIntensity = 0f;
            pulsePhase = 0f;
            lastPulseCycle = -1;
        }
        if (penaltyIntensity < 0.005f) {
            penaltyIntensity = 0f;
        }
        if (localFatigue < 0.005f) {
            localFatigue = 0f;
        }
        localPantTimer = 0;
        localCoughTimer = 0;
        localWasInPenalty20 = false;
    }

    private static void tickLocalPlayer(Minecraft mc, LocalPlayer local) {
        PlayerDownedState downed = local.getData(ModAttachments.PLAYER_DOWNED);
        boolean active = ClientStateCache.isPlayerAliveAndInSurvival()
                && !downed.isDowned()
                && !downed.isRising();
        if (!active) {
            decayLocalToIdle();
            return;
        }

        float ratio = GameFunctions.getPlayerStaminaRatio(local);
        boolean exhaustedLock = GameFunctions.isPlayerSprintExhausted(local);
        boolean inPenalty20 = GameFunctions.isPlayerInExhaustionPenaltyZone(local);
        RandomSource random = local.getRandom();

        float targetDizzy = 0f;
        if (ratio < GameConstants.SPRINT_PANT_THRESHOLD_RATIO) {
            if (ratio >= GameConstants.SPRINT_EXHAUSTION_RATIO) {
                targetDizzy = smoothstep(
                        GameConstants.SPRINT_PANT_THRESHOLD_RATIO,
                        GameConstants.SPRINT_EXHAUSTION_RATIO,
                        ratio
                ) * 0.46f;
            } else {
                targetDizzy = 0.46f + smoothstep(GameConstants.SPRINT_EXHAUSTION_RATIO, 0.0f, ratio) * 0.54f;
            }
        }
        if (exhaustedLock) {
            float lockProgress = Mth.clamp(ratio / GameConstants.SPRINT_EXHAUSTION_RATIO, 0f, 1f);
            targetDizzy = Math.max(targetDizzy, Mth.lerp(lockProgress, 1.0f, 0.36f));
        }

        float targetPenalty = 0f;
        if (inPenalty20) {
            float norm20 = Mth.clamp(ratio / GameConstants.SPRINT_EXHAUSTION_RATIO, 0f, 1f);
            targetPenalty = Mth.lerp(norm20, 1.0f, 0.38f);
        }

        dizzyIntensity = Mth.lerp(0.16f, dizzyIntensity, targetDizzy);
        penaltyIntensity = Mth.lerp(0.20f, penaltyIntensity, targetPenalty);
        float targetLocalFatigue = computeTargetFatigue(ratio, exhaustedLock, inPenalty20);
        localFatigue = Mth.lerp(0.15f, localFatigue, targetLocalFatigue);
        if (dizzyIntensity < 0.004f) {
            dizzyIntensity = 0f;
        }
        if (penaltyIntensity < 0.004f) {
            penaltyIntensity = 0f;
        }
        if (localFatigue < 0.004f) {
            localFatigue = 0f;
        }
        if (localFatigue > 0.004f) {
            localBreathPhase += 0.05f * Mth.TWO_PI * Mth.lerp(localFatigue, 0.76f, 1.14f);
        }

        // Advance continuous vertigo head-swim phase faster when deeply winded
        swayPhase += 0.05f * Mth.lerp(dizzyIntensity, 1.8f, 3.4f);

        // 1. Coughing inside the bottom 20% exhaustion / recovery penalty zone
        if (inPenalty20) {
            if (!localWasInPenalty20) {
                localCoughTimer = 6 + random.nextInt(7);
            }
            if (localCoughTimer > 0) {
                localCoughTimer--;
            }
            if (localCoughTimer <= 0) {
                float vol = Mth.lerp(penaltyIntensity, 0.52f, 0.86f);
                float pitch = 0.96f + random.nextFloat() * 0.08f;
                playInternal(mc, ModSounds.STAMINA_COUGH.get(), vol, pitch);
                coughJolt = 1.0f;
                coughSide = random.nextBoolean() ? 1.0f : -1.0f;
                // Offset next pant slightly so one vocal tract never coughs and pants simultaneously
                localPantTimer = Math.max(localPantTimer, 15);
                localCoughTimer = 34 + random.nextInt(20);
            }
        } else {
            localCoughTimer = 0;
        }
        localWasInPenalty20 = inPenalty20;

        // 2. Heavy breathless panting when stamina is nearing depletion (< 40%) or recovering from lock
        if (dizzyIntensity > 0.08f) {
            if (localPantTimer > 0) {
                localPantTimer--;
            }
            if (localPantTimer <= 0) {
                float vol = Mth.lerp(dizzyIntensity, 0.25f, 0.78f);
                float pitch = Mth.lerp(dizzyIntensity, 0.96f, 1.05f) + (random.nextFloat() - 0.5f) * 0.04f;
                playInternal(mc, ModSounds.STAMINA_PANT.get(), vol, pitch);
                pantHeave = 1.0f;
                localPantTimer = Math.round(Mth.lerp(dizzyIntensity, 28f, 18f));
            }
        } else {
            localPantTimer = Math.min(localPantTimer, 4);
        }

        // 3. First-person internal arterial vertigo blood-rush pulse
        boolean isFirstPerson = mc.options.getCameraType().isFirstPerson();
        if (isFirstPerson && dizzyIntensity > 0.24f) {
            float freqHz = Mth.lerp(dizzyIntensity, 0.82f, 1.45f);
            pulsePhase += 0.05f * freqHz;
            float frac = pulsePhase - Mth.floor(pulsePhase);
            float lub = (float) Math.exp(-Math.pow((frac - 0.075f) / 0.048f, 2));
            float dub = 0.74f * (float) Math.exp(-Math.pow((frac - 0.23f) / 0.058f, 2));
            pulseEnvelope = Math.max(lub, dub) * dizzyIntensity;

            int cycle = Mth.floor(pulsePhase);
            if (cycle != lastPulseCycle && cycle >= 0) {
                lastPulseCycle = cycle;
                float pulseVol = Mth.clamp((dizzyIntensity - 0.18f) * 0.70f, 0.10f, 0.62f);
                float pulsePitch = Mth.lerp(dizzyIntensity, 0.95f, 1.04f);
                playInternal(mc, ModSounds.STAMINA_DIZZY_PULSE.get(), pulseVol, pulsePitch);
            }
        } else {
            pulseEnvelope = Mth.lerp(0.25f, pulseEnvelope, 0f);
            lastPulseCycle = -1;
            pulsePhase = 0f;
        }
    }

    private static void tickRemotePlayers(LocalPlayer local, ClientLevel level) {
        Iterator<Map.Entry<UUID, RemoteTrack>> it = REMOTE_TRACKS.entrySet().iterator();
        while (it.hasNext()) {
            if (level.getPlayerByUUID(it.next().getKey()) == null) {
                it.remove();
            }
        }

        for (Player target : level.players()) {
            if (target == local || !GameFunctions.isPlayerStandingAndAlive(target)) {
                REMOTE_TRACKS.remove(target.getUUID());
                continue;
            }
            double distSq = target.distanceToSqr(local);
            if (distSq > VISUAL_TRACK_RANGE_SQ) {
                REMOTE_TRACKS.remove(target.getUUID());
                continue;
            }

            RemoteTrack track = REMOTE_TRACKS.computeIfAbsent(target.getUUID(), k -> new RemoteTrack());
            track.prevFatigue = track.fatigue;
            track.prevBreathPhase = track.breathPhase;
            track.prevCoughPulse = track.coughPulse;

            track.coughPulse *= 0.74f;
            if (track.coughPulse < 0.005f) {
                track.coughPulse = 0f;
            }

            float ratio = GameFunctions.getPlayerStaminaRatio(target);
            boolean exhaustedLock = GameFunctions.isPlayerSprintExhausted(target);
            boolean inPenalty20 = GameFunctions.isPlayerInExhaustionPenaltyZone(target);
            RandomSource random = target.getRandom();

            float targetFatigue = computeTargetFatigue(ratio, exhaustedLock, inPenalty20);
            track.fatigue = Mth.lerp(0.15f, track.fatigue, targetFatigue);
            if (track.fatigue < 0.004f) {
                track.fatigue = 0f;
            }
            if (track.fatigue > 0.004f) {
                track.breathPhase += 0.05f * Mth.TWO_PI * Mth.lerp(track.fatigue, 0.76f, 1.14f);
            }

            boolean audible = distSq <= SPATIAL_AUDIO_RANGE_SQ && !target.isInvisible();
            if (inPenalty20) {
                if (!track.wasInPenalty20) {
                    track.coughTimer = 8 + random.nextInt(8);
                }
                if (track.coughTimer > 0) {
                    track.coughTimer--;
                }
                if (track.coughTimer <= 0) {
                    if (audible) {
                        playSpatial(level, target.getX(), target.getEyeY() - 0.15, target.getZ(),
                                ModSounds.STAMINA_COUGH.get(), 0.50f, 0.96f + random.nextFloat() * 0.08f);
                    }
                    track.coughPulse = 1.0f;
                    track.pantTimer = Math.max(track.pantTimer, 15);
                    track.coughTimer = 36 + random.nextInt(22);
                }
            } else {
                track.coughTimer = 0;
            }
            track.wasInPenalty20 = inPenalty20;

            if (ratio < 0.35f || inPenalty20) {
                if (track.pantTimer > 0) {
                    track.pantTimer--;
                }
                if (track.pantTimer <= 0) {
                    float urgency = Mth.clamp(1.0f - (ratio / 0.35f), 0.15f, 1.0f);
                    if (audible) {
                        playSpatial(level, target.getX(), target.getEyeY() - 0.15, target.getZ(),
                                ModSounds.STAMINA_PANT.get(), Mth.lerp(urgency, 0.20f, 0.46f), 0.97f + random.nextFloat() * 0.06f);
                    }
                    track.pantTimer = Math.round(Mth.lerp(urgency, 28f, 19f));
                }
            } else {
                track.pantTimer = Math.min(track.pantTimer, 4);
            }
        }
    }

    private static float computeTargetFatigue(float ratio, boolean exhaustedLock, boolean inPenalty20) {
        float target = 0f;
        if (inPenalty20) {
            float norm20 = Mth.clamp(ratio / GameConstants.SPRINT_EXHAUSTION_RATIO, 0f, 1f);
            target = Mth.lerp(norm20, 1.0f, 0.58f);
        } else if (ratio < 0.36f) {
            target = smoothstep(0.36f, GameConstants.SPRINT_EXHAUSTION_RATIO, ratio) * 0.34f;
        }
        if (exhaustedLock) {
            float lockProgress = Mth.clamp(ratio / GameConstants.SPRINT_EXHAUSTION_RATIO, 0f, 1f);
            target = Math.max(target, Mth.lerp(lockProgress, 1.0f, 0.62f));
        }
        return target;
    }

    // ---- Third-Person / F5 Exhaustion Posture Queries ----

    public static float getPlayerFatigue(Player player, float partialTick) {
        var game = ClientStateCache.getGameState();
        if (player == null || game == null || !game.isRunning() || !GameFunctions.isPlayerStandingAndAlive(player)) {
            return 0f;
        }
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player) {
            return Mth.lerp(partialTick, prevLocalFatigue, localFatigue);
        }
        RemoteTrack track = REMOTE_TRACKS.get(player.getUUID());
        if (track != null) {
            return Mth.lerp(partialTick, track.prevFatigue, track.fatigue);
        }
        return computeTargetFatigue(
                GameFunctions.getPlayerStaminaRatio(player),
                GameFunctions.isPlayerSprintExhausted(player),
                GameFunctions.isPlayerInExhaustionPenaltyZone(player)
        );
    }

    public static float getPlayerBreathPhase(Player player, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player) {
            return Mth.lerp(partialTick, prevLocalBreathPhase, localBreathPhase);
        }
        RemoteTrack track = REMOTE_TRACKS.get(player.getUUID());
        if (track != null) {
            return Mth.lerp(partialTick, track.prevBreathPhase, track.breathPhase);
        }
        return (player.tickCount + partialTick) * 0.05f * Mth.TWO_PI * 0.90f;
    }

    public static float getPlayerCoughPulse(Player player, float partialTick) {
        var game = ClientStateCache.getGameState();
        if (player == null || game == null || !game.isRunning()) {
            return 0f;
        }
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player) {
            return Mth.lerp(partialTick, prevCoughJolt, coughJolt);
        }
        RemoteTrack track = REMOTE_TRACKS.get(player.getUUID());
        return track != null ? Mth.lerp(partialTick, track.prevCoughPulse, track.coughPulse) : 0f;
    }

    private static void playInternal(Minecraft mc, SoundEvent event, float volume, float pitch) {
        mc.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
    }

    private static void playSpatial(ClientLevel level, double x, double y, double z, SoundEvent event, float volume, float pitch) {
        level.playLocalSound(x, y, z, event, SoundSource.PLAYERS, volume, pitch, false);
    }

    // ---- First-Person Camera Sway, FOV Vertigo Pulse & Screen Overlay ----

    public static float computeCameraYawOffsetDegrees(float partialTick) {
        float dizzy = Mth.lerp(partialTick, prevDizzyIntensity, dizzyIntensity);
        if (dizzy <= 0.005f) {
            return 0f;
        }
        float scale = ClientConfig.isScreenShakeDisabled() ? 0.25f : 1.0f;
        float ph = Mth.lerp(partialTick, prevSwayPhase, swayPhase);
        return scale * dizzy * (Mth.sin(ph * 0.82f + 1.3f) * 2.2f + Mth.sin(ph * 1.48f) * 0.75f);
    }

    public static float computeCameraRollDegrees(float partialTick) {
        float dizzy = Mth.lerp(partialTick, prevDizzyIntensity, dizzyIntensity);
        float jolt = Mth.lerp(partialTick, prevCoughJolt, coughJolt);
        if (dizzy <= 0.005f && jolt <= 0.005f) {
            return 0f;
        }
        float scale = ClientConfig.isScreenShakeDisabled() ? 0.25f : 1.0f;
        float ph = Mth.lerp(partialTick, prevSwayPhase, swayPhase);
        float swimRoll = dizzy * (Mth.sin(ph * 1.15f) * 3.4f + Mth.sin(ph * 2.05f + 0.7f) * 1.25f);
        return scale * (swimRoll + jolt * coughSide * 2.8f);
    }

    public static float computeCameraPitchOffsetDegrees(float partialTick) {
        float dizzy = Mth.lerp(partialTick, prevDizzyIntensity, dizzyIntensity);
        float jolt = Mth.lerp(partialTick, prevCoughJolt, coughJolt);
        float heave = Mth.lerp(partialTick, prevPantHeave, pantHeave);
        if (dizzy <= 0.005f && jolt <= 0.005f) {
            return 0f;
        }
        float scale = ClientConfig.isScreenShakeDisabled() ? 0.25f : 1.0f;
        float ph = Mth.lerp(partialTick, prevSwayPhase, swayPhase);
        float swimPitch = dizzy * (1.4f + Mth.cos(ph * 1.65f) * 2.0f) - heave * 1.1f * dizzy;
        return scale * (swimPitch + jolt * 5.2f);
    }

    public static float computeFovMultiplier() {
        if (dizzyIntensity <= 0.005f && coughJolt <= 0.005f) {
            return 1.0f;
        }
        return 1.0f
                - dizzyIntensity * 0.042f
                + Mth.sin(swayPhase * 1.55f) * 0.022f * dizzyIntensity
                - pulseEnvelope * 0.018f
                - coughJolt * 0.024f;
    }

    public static void renderPostFx(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null
                || !mc.options.getCameraType().isFirstPerson()
                || ClientStateCache.isLocalPlayerDowned()) {
            return;
        }
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        float dizzy = Mth.lerp(partialTick, prevDizzyIntensity, dizzyIntensity);
        float penalty = Mth.lerp(partialTick, prevPenaltyIntensity, penaltyIntensity);
        float jolt = Mth.lerp(partialTick, prevCoughJolt, coughJolt);
        if (dizzy <= 0.008f && penalty <= 0.008f && jolt <= 0.008f) {
            return;
        }

        int w = guiGraphics.guiWidth();
        int h = guiGraphics.guiHeight();
        float ph = Mth.lerp(partialTick, prevSwayPhase, swayPhase);
        float pulse = Mth.lerp(partialTick, prevPulseEnvelope, pulseEnvelope);

        // 1. Lightheaded hypoxia screen wash
        float washAlpha = Mth.clamp(dizzy * 0.16f + pulse * 0.05f + jolt * 0.08f, 0f, 0.24f);
        if (washAlpha > 0.006f) {
            int washCol = FastColor.ARGB32.colorFromFloat(washAlpha, 0.09f, 0.11f, 0.15f);
            guiGraphics.fill(0, 0, w, h, washCol);
        }

        // 2. Dual counter-orbiting tunnel vignettes for swimming double-vision vertigo feel
        float orbitX = Mth.cos(ph * 1.25f) * 15.0f * dizzy;
        float orbitY = Mth.sin(ph * 0.95f) * 11.0f * dizzy;
        float margin = 20.0f;
        float vigAlpha = Mth.clamp((dizzy * 0.34f + pulse * 0.14f + jolt * 0.16f), 0f, 0.56f);
        drawOffsetTintedTexture(
                guiGraphics, VIGNETTE_TEX,
                -margin + orbitX, -margin + orbitY, w + margin * 2f, h + margin * 2f,
                1.0f, 1.0f, 1.0f, vigAlpha
        );
        drawOffsetTintedTexture(
                guiGraphics, VIGNETTE_TEX,
                -margin - orbitX * 0.85f, -margin - orbitY * 0.85f, w + margin * 2f, h + margin * 2f,
                0.88f, 0.92f, 1.0f, vigAlpha * 0.72f
        );

        // 3. Subtle capillary arterial edge pulse inside the 20% exhaustion penalty zone
        if (penalty > 0.02f) {
            float veinAlpha = Mth.clamp(penalty * (0.14f + pulse * 0.22f) + jolt * 0.10f, 0f, 0.36f);
            drawOffsetTintedTexture(guiGraphics, VEINS_TEX, 0f, 0f, w, h, 0.94f, 0.88f, 0.88f, veinAlpha);
        }
    }

    private static void drawOffsetTintedTexture(
            GuiGraphics g,
            ResourceLocation tex,
            float x,
            float y,
            float w,
            float h,
            float r,
            float gr,
            float b,
            float a
    ) {
        if (a <= 0.004f) {
            return;
        }
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, tex);
        RenderSystem.setShaderColor(r, gr, b, a);

        Matrix4f mat = g.pose().last().pose();
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buf.addVertex(mat, x, y + h, 0).setUv(0f, 1f);
        buf.addVertex(mat, x + w, y + h, 0).setUv(1f, 1f);
        buf.addVertex(mat, x + w, y, 0).setUv(1f, 0f);
        buf.addVertex(mat, x, y, 0).setUv(0f, 0f);
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }
}
