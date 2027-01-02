package com.mike5321.appletrain.client.cold;

import com.mike5321.appletrain.client.downed.DownedPoseMath;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerDownedState;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side animation & physiological feedback controller for cold exposure:
 * <ul>
 *   <li>Stateful first-person & third-person hand-rubbing animation that blends smoothly and is never interrupted by walking or sprinting</li>
 *   <li>Progressive continuous cold trembling (tremor) that intensifies from frost through severe cold and active freezing</li>
 *   <li>Periodic involuntary chill shudders (spasms) that rack hands, camera, frost vignette, and 3P body pose</li>
 *   <li>Spatialized third-person teeth-chattering audio ({@code COLD_CHILL}) for nearby cold remote passengers</li>
 * </ul>
 */
public final class ColdClientController {
    private static final int RUB_DURATION_TICKS = 46;
    private static final double SPATIAL_CHILL_RANGE_SQ = 15.0 * 15.0;

    private static final class RemoteColdTrack {
        float prevTremorIntensity;
        float tremorIntensity;
        float freezingRamp;

        float prevShudderEnvelope;
        float shudderEnvelope;
        int shudderTicksLeft;
        int shudderDuration;
        float shudderPeakStrength;
        int shudderCooldown = 36;
        int chillSoundDelay;

        boolean rubActive;
        int rubElapsedTicks;
        int rubCooldownTicks;
        float prevRubBlend;
        float rubBlend;
        float prevRubPhase;
        float rubPhase;
        boolean wasColdForRub;

        RemoteColdTrack(RandomSource random) {
            this.chillSoundDelay = 30 + random.nextInt(55);
            this.rubCooldownTicks = 10 + random.nextInt(24);
        }

        void triggerChillShudder(float strength, RandomSource random) {
            this.shudderDuration = 9 + random.nextInt(6);
            this.shudderTicksLeft = this.shudderDuration;
            this.shudderPeakStrength = Math.max(this.shudderPeakStrength * 0.5f, Mth.clamp(strength, 0.2f, 1.4f));
        }
    }

    private static final Map<UUID, RemoteColdTrack> REMOTE_TRACKS = new HashMap<>();

    // Continuous cold tremor (颤抖)
    private static float prevTremorIntensity;
    private static float tremorIntensity;
    private static float freezingRamp;

    // Periodic involuntary chill shudder (颤栗)
    private static float prevShudderEnvelope;
    private static float shudderEnvelope;
    private static int shudderTicksLeft;
    private static int shudderDuration;
    private static float shudderPeakStrength;
    private static float shudderSide = 1f;
    private static int shudderCooldown = 40;

    // Continuous multi-harmonic oscillator phase
    private static float prevShiverPhase;
    private static float shiverPhase;

    // Stateful hand-rubbing animation (not interrupted by movement or sprinting)
    private static boolean rubActive;
    private static int rubElapsedTicks;
    private static int rubCooldownTicks = 12;
    private static float prevRubBlend;
    private static float rubBlend;
    private static float prevRubPhase;
    private static float rubPhase;
    private static boolean wasColdForRub;

    private ColdClientController() {
    }

    public static void clear() {
        REMOTE_TRACKS.clear();
        prevTremorIntensity = tremorIntensity = 0f;
        freezingRamp = 0f;
        prevShudderEnvelope = shudderEnvelope = 0f;
        shudderTicksLeft = 0;
        shudderDuration = 0;
        shudderPeakStrength = 0f;
        shudderSide = 1f;
        shudderCooldown = 40;
        prevShiverPhase = shiverPhase = 0f;
        rubActive = false;
        rubElapsedTicks = 0;
        rubCooldownTicks = 12;
        prevRubBlend = rubBlend = 0f;
        prevRubPhase = rubPhase = 0f;
        wasColdForRub = false;
    }

    public static boolean isPlayerColdActive(Player player) {
        return player != null && player.isAlive() && !player.isSpectator() && !player.isCreative()
                && player.level().getData(ModAttachments.GAME_STATE).getGameStatus() == GameState.GameStatus.ACTIVE;
    }

    public static boolean isColdActive(LocalPlayer player) {
        return isPlayerColdActive(player);
    }

    public static void tick(LocalPlayer player) {
        prevTremorIntensity = tremorIntensity;
        prevShudderEnvelope = shudderEnvelope;
        prevShiverPhase = shiverPhase;
        prevRubBlend = rubBlend;
        prevRubPhase = rubPhase;

        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (player == null || level == null
                || level.getData(ModAttachments.GAME_STATE).getGameStatus() != GameState.GameStatus.ACTIVE) {
            clear();
            return;
        }

        tickRemotePlayers(player, level);

        if (!isColdActive(player)) {
            resetLocalOnly();
            return;
        }

        var vars = player.getData(ModAttachments.PLAYER_VARS);
        PlayerDownedState downed = player.getData(ModAttachments.PLAYER_DOWNED);
        float cold = vars.getCold();
        boolean warming = vars.isWarming();
        RandomSource random = player.getRandom();

        // 1. Progressive continuous tremor (颤抖) + active freezing ramp (受冻加深)
        if (!warming && cold >= ColdExposure.MAX && !downed.isIncapacitated()) {
            freezingRamp = Math.min(1.0f, freezingRamp + 1.0f / 60.0f);
        } else {
            freezingRamp = Math.max(0.0f, freezingRamp - 0.08f);
        }

        float chillT = Mth.clamp((cold - ColdExposure.FROST) / (float) (ColdExposure.MAX - ColdExposure.FROST), 0f, 1f);
        float severeT = Mth.clamp((cold - ColdExposure.SEVERE) / (float) (ColdExposure.MAX - ColdExposure.SEVERE), 0f, 1f);

        float targetTremor = 0f;
        if (!warming && cold > ColdExposure.FROST) {
            targetTremor = (float) Math.pow(chillT, 1.35) * 0.80f + severeT * 0.20f + freezingRamp * 0.25f;
        }
        tremorIntensity = Mth.lerp(warming ? 0.16f : 0.11f, tremorIntensity, targetTremor);
        if (tremorIntensity < 0.003f) {
            tremorIntensity = 0f;
        }

        // Advance oscillator phase faster as freezing intensifies
        float speedNorm = Mth.clamp(tremorIntensity / 1.25f, 0f, 1f);
        shiverPhase += 0.05f * Mth.lerp(speedNorm, 1.0f, 1.55f);

        // 2. Periodic involuntary chill shudders (颤栗)
        if (!warming && cold >= ColdExposure.FROST + 4 && !downed.isIncapacitated()) {
            // Sharp shudder kick on the tick freezing damage hits
            if (cold >= ColdExposure.MAX && player.hurtTime > 0 && player.hurtTime == player.hurtDuration) {
                triggerChillShudder(1.35f, random);
            }

            if (shudderTicksLeft > 0) {
                shudderTicksLeft--;
                float u = 1.0f - (float) shudderTicksLeft / (float) Math.max(1, shudderDuration);
                float env = (float) Math.pow(Mth.sin(Mth.clamp(u, 0f, 1f) * Mth.PI), 0.72) * (1.0f - 0.35f * u);
                shudderEnvelope = env * shudderPeakStrength;
            } else {
                shudderEnvelope = Mth.lerp(0.32f, shudderEnvelope, 0f);
                if (shudderEnvelope < 0.004f) {
                    shudderEnvelope = 0f;
                }
                if (shudderCooldown > 0) {
                    shudderCooldown--;
                } else {
                    float strength = 0.26f + 0.62f * chillT + 0.22f * severeT + 0.22f * freezingRamp;
                    triggerChillShudder(strength, random);
                    int minCd = Math.round(Mth.lerp(chillT, 120f, 34f));
                    int spread = Math.round(Mth.lerp(chillT, 55f, 22f));
                    shudderCooldown = minCd + random.nextInt(Math.max(1, spread));
                }
            }
        } else {
            shudderTicksLeft = 0;
            shudderEnvelope = Mth.lerp(0.28f, shudderEnvelope, 0f);
            if (shudderEnvelope < 0.004f) {
                shudderEnvelope = 0f;
            }
            shudderCooldown = Math.min(shudderCooldown, 24);
        }

        // 3. Stateful hand-rubbing animation (works while standing, walking, AND sprinting!)
        boolean shovingOrHit = player.hasData(ModAttachments.PLAYER_SHOVE)
                && (player.getData(ModAttachments.PLAYER_SHOVE).isPushing()
                || player.getData(ModAttachments.PLAYER_SHOVE).isHitStaggering());
        boolean immediateYield = player.swinging
                || player.isUsingItem()
                || !player.getMainHandItem().isEmpty()
                || !player.getOffhandItem().isEmpty()
                || downed.isIncapacitated()
                || downed.isWeak()
                || downed.isActorInRescueVisual()
                || downed.isActorInDragVisual()
                || shovingOrHit
                || player.isInvisible()
                || ClientConfig.isScreenShakeDisabled();

        boolean eligibleForRub = !immediateYield
                && !warming
                && cold >= ColdExposure.FROST
                && mc.screen == null;

        if (immediateYield) {
            rubActive = false;
            rubElapsedTicks = 0;
            rubBlend = 0f;
            prevRubBlend = 0f;
            rubCooldownTicks = Math.max(rubCooldownTicks, 18);
        } else if (!eligibleForRub) {
            // Smoothly retract arms if entering warmth or opening a GUI
            rubActive = false;
            rubElapsedTicks = 0;
            rubBlend = Math.max(0f, rubBlend - 0.22f);
            rubPhase += 0.05f * 12.0f;
        } else {
            if (!wasColdForRub) {
                rubCooldownTicks = Math.min(rubCooldownTicks, 12);
            }
            if (!rubActive) {
                if (rubCooldownTicks > 0) {
                    rubCooldownTicks--;
                }
                if (rubCooldownTicks <= 0) {
                    rubActive = true;
                    rubElapsedTicks = 0;
                }
                rubBlend = Math.max(0f, rubBlend - 0.20f);
            }
            if (rubActive) {
                rubElapsedTicks++;
                float u = Mth.clamp((float) rubElapsedTicks / (float) RUB_DURATION_TICKS, 0f, 1f);
                float liftIn = DownedPoseMath.smoothstep(0f, 0.20f, u);
                float liftOut = 1.0f - DownedPoseMath.smoothstep(0.78f, 1.0f, u);
                rubBlend = liftIn * liftOut;
                float rubSpeed = Mth.lerp(chillT, 13.5f, 17.5f) + shudderEnvelope * 3.5f;
                rubPhase += 0.05f * rubSpeed;
                if (rubElapsedTicks >= RUB_DURATION_TICKS) {
                    rubActive = false;
                    rubElapsedTicks = 0;
                    rubBlend = 0f;
                    int baseCd = Math.round(Mth.lerp(chillT, 115f, 52f));
                    rubCooldownTicks = baseCd + random.nextInt(32);
                }
            }
        }
        wasColdForRub = !warming && cold >= ColdExposure.FROST;
    }

    private static void resetLocalOnly() {
        prevTremorIntensity = tremorIntensity = 0f;
        freezingRamp = 0f;
        prevShudderEnvelope = shudderEnvelope = 0f;
        shudderTicksLeft = 0;
        shudderDuration = 0;
        shudderPeakStrength = 0f;
        shudderSide = 1f;
        shudderCooldown = 40;
        prevShiverPhase = shiverPhase = 0f;
        rubActive = false;
        rubElapsedTicks = 0;
        rubCooldownTicks = 12;
        prevRubBlend = rubBlend = 0f;
        prevRubPhase = rubPhase = 0f;
        wasColdForRub = false;
    }

    private static void tickRemotePlayers(LocalPlayer local, ClientLevel level) {
        Iterator<Map.Entry<UUID, RemoteColdTrack>> it = REMOTE_TRACKS.entrySet().iterator();
        while (it.hasNext()) {
            if (level.getPlayerByUUID(it.next().getKey()) == null) {
                it.remove();
            }
        }

        for (Player target : level.players()) {
            if (target == local || !isPlayerColdActive(target)) {
                REMOTE_TRACKS.remove(target.getUUID());
                continue;
            }

            RandomSource random = target.getRandom();
            RemoteColdTrack track = REMOTE_TRACKS.computeIfAbsent(target.getUUID(), k -> new RemoteColdTrack(random));
            track.prevTremorIntensity = track.tremorIntensity;
            track.prevShudderEnvelope = track.shudderEnvelope;
            track.prevRubBlend = track.rubBlend;
            track.prevRubPhase = track.rubPhase;

            var vars = target.getData(ModAttachments.PLAYER_VARS);
            PlayerDownedState downed = target.getData(ModAttachments.PLAYER_DOWNED);
            float cold = vars.getCold();
            boolean warming = vars.isWarming();

            // 1. Progressive continuous tremor + freezing ramp
            if (!warming && cold >= ColdExposure.MAX && !downed.isIncapacitated()) {
                track.freezingRamp = Math.min(1.0f, track.freezingRamp + 1.0f / 60.0f);
            } else {
                track.freezingRamp = Math.max(0.0f, track.freezingRamp - 0.08f);
            }

            float chillT = Mth.clamp((cold - ColdExposure.FROST) / (float) (ColdExposure.MAX - ColdExposure.FROST), 0f, 1f);
            float severeT = Mth.clamp((cold - ColdExposure.SEVERE) / (float) (ColdExposure.MAX - ColdExposure.SEVERE), 0f, 1f);

            float targetTremor = 0f;
            if (!warming && cold > ColdExposure.FROST) {
                targetTremor = (float) Math.pow(chillT, 1.35) * 0.80f + severeT * 0.20f + track.freezingRamp * 0.25f;
            }
            track.tremorIntensity = Mth.lerp(warming ? 0.16f : 0.11f, track.tremorIntensity, targetTremor);
            if (track.tremorIntensity < 0.003f) {
                track.tremorIntensity = 0f;
            }

            // 2. Periodic involuntary chill shudders
            if (!warming && cold >= ColdExposure.FROST + 4 && !downed.isIncapacitated()) {
                if (cold >= ColdExposure.MAX && target.hurtTime > 0 && target.hurtTime == target.hurtDuration) {
                    track.triggerChillShudder(1.35f, random);
                }
                if (track.shudderTicksLeft > 0) {
                    track.shudderTicksLeft--;
                    float u = 1.0f - (float) track.shudderTicksLeft / (float) Math.max(1, track.shudderDuration);
                    float env = (float) Math.pow(Mth.sin(Mth.clamp(u, 0f, 1f) * Mth.PI), 0.72) * (1.0f - 0.35f * u);
                    track.shudderEnvelope = env * track.shudderPeakStrength;
                } else {
                    track.shudderEnvelope = Mth.lerp(0.32f, track.shudderEnvelope, 0f);
                    if (track.shudderEnvelope < 0.004f) {
                        track.shudderEnvelope = 0f;
                    }
                    if (track.shudderCooldown > 0) {
                        track.shudderCooldown--;
                    } else {
                        float strength = 0.26f + 0.62f * chillT + 0.22f * severeT + 0.22f * track.freezingRamp;
                        track.triggerChillShudder(strength, random);
                        int minCd = Math.round(Mth.lerp(chillT, 120f, 34f));
                        int spread = Math.round(Mth.lerp(chillT, 55f, 22f));
                        track.shudderCooldown = minCd + random.nextInt(Math.max(1, spread));
                    }
                }
            } else {
                track.shudderTicksLeft = 0;
                track.shudderEnvelope = Mth.lerp(0.28f, track.shudderEnvelope, 0f);
                if (track.shudderEnvelope < 0.004f) {
                    track.shudderEnvelope = 0f;
                }
                track.shudderCooldown = Math.min(track.shudderCooldown, 24);
            }

            // 3. Spatialized 3P teeth-chattering sound (COLD_CHILL) synced with chill shudder
            if (!warming && cold >= ColdExposure.SHIVER && !downed.isIncapacitated() && !target.isInvisible()) {
                if (track.chillSoundDelay > 0) {
                    track.chillSoundDelay--;
                }
                if (track.chillSoundDelay <= 0) {
                    track.triggerChillShudder(cold >= ColdExposure.SEVERE ? 1.0f : 0.68f, random);
                    if (target.distanceToSqr(local) <= SPATIAL_CHILL_RANGE_SQ) {
                        float pitch = 0.92f + random.nextFloat() * 0.15f;
                        level.playLocalSound(
                                target.getX(), target.getEyeY() - 0.15, target.getZ(),
                                ModSounds.COLD_CHILL.get(), SoundSource.PLAYERS,
                                0.50f, pitch, false
                        );
                    }
                    track.chillSoundDelay = (cold >= ColdExposure.SEVERE ? 240 : 140) + random.nextInt(60);
                }
            } else {
                track.chillSoundDelay = Math.min(track.chillSoundDelay, 36);
            }

            // 4. Stateful 3P hand-rubbing animation for remote cold passengers
            boolean shovingOrHit = target.hasData(ModAttachments.PLAYER_SHOVE)
                    && (target.getData(ModAttachments.PLAYER_SHOVE).isPushing()
                    || target.getData(ModAttachments.PLAYER_SHOVE).isHitStaggering());
            boolean immediateYield = target.swinging
                    || target.isUsingItem()
                    || !target.getMainHandItem().isEmpty()
                    || !target.getOffhandItem().isEmpty()
                    || downed.isIncapacitated()
                    || downed.isWeak()
                    || downed.isActorInRescueVisual()
                    || downed.isActorInDragVisual()
                    || shovingOrHit
                    || target.isInvisible();
            boolean eligibleForRub = !immediateYield && !warming && cold >= ColdExposure.FROST;

            if (immediateYield) {
                track.rubActive = false;
                track.rubElapsedTicks = 0;
                track.rubBlend = 0f;
                track.prevRubBlend = 0f;
                track.rubCooldownTicks = Math.max(track.rubCooldownTicks, 18);
            } else if (!eligibleForRub) {
                track.rubActive = false;
                track.rubElapsedTicks = 0;
                track.rubBlend = Math.max(0f, track.rubBlend - 0.22f);
                track.rubPhase += 0.05f * 12.0f;
            } else {
                if (!track.wasColdForRub) {
                    track.rubCooldownTicks = Math.min(track.rubCooldownTicks, 12);
                }
                if (!track.rubActive) {
                    if (track.rubCooldownTicks > 0) {
                        track.rubCooldownTicks--;
                    }
                    if (track.rubCooldownTicks <= 0) {
                        track.rubActive = true;
                        track.rubElapsedTicks = 0;
                    }
                    track.rubBlend = Math.max(0f, track.rubBlend - 0.20f);
                }
                if (track.rubActive) {
                    track.rubElapsedTicks++;
                    float u = Mth.clamp((float) track.rubElapsedTicks / (float) RUB_DURATION_TICKS, 0f, 1f);
                    float liftIn = DownedPoseMath.smoothstep(0f, 0.20f, u);
                    float liftOut = 1.0f - DownedPoseMath.smoothstep(0.78f, 1.0f, u);
                    track.rubBlend = liftIn * liftOut;
                    float rubSpeed = Mth.lerp(chillT, 13.5f, 17.5f) + track.shudderEnvelope * 3.5f;
                    track.rubPhase += 0.05f * rubSpeed;
                    if (track.rubElapsedTicks >= RUB_DURATION_TICKS) {
                        track.rubActive = false;
                        track.rubElapsedTicks = 0;
                        track.rubBlend = 0f;
                        int baseCd = Math.round(Mth.lerp(chillT, 115f, 52f));
                        track.rubCooldownTicks = baseCd + random.nextInt(32);
                    }
                }
            }
            track.wasColdForRub = !warming && cold >= ColdExposure.FROST;
        }
    }

    /**
     * Triggers an involuntary chill shudder (e.g. synchronized with teeth-chattering sound or freezing damage).
     */
    public static void triggerChillShudder(float strength, RandomSource random) {
        shudderDuration = 9 + random.nextInt(6);
        shudderTicksLeft = shudderDuration;
        shudderPeakStrength = Math.max(shudderPeakStrength * 0.5f, Mth.clamp(strength, 0.2f, 1.4f));
        shudderSide = random.nextBoolean() ? 1f : -1f;
    }

    public static float getTremorIntensity(float partialTick) {
        return Mth.lerp(partialTick, prevTremorIntensity, tremorIntensity);
    }

    public static float getShudderEnvelope(float partialTick) {
        return Mth.lerp(partialTick, prevShudderEnvelope, shudderEnvelope);
    }

    public static float getShiverPhase(float partialTick) {
        return Mth.lerp(partialTick, prevShiverPhase, shiverPhase);
    }

    public static float getRubBlend(float partialTick) {
        return Mth.lerp(partialTick, prevRubBlend, rubBlend);
    }

    public static float getRubPhase(float partialTick) {
        return Mth.lerp(partialTick, prevRubPhase, rubPhase);
    }

    // ---- First-Person Hand Tremor & Shudder ----

    public static void computeHandShakeOffset(LocalPlayer player, float partialTick, Vector3f outOffset) {
        outOffset.set(0f, 0f, 0f);
        if (ClientConfig.isScreenShakeDisabled() || !isColdActive(player)) {
            return;
        }
        float tremor = getTremorIntensity(partialTick);
        float shudder = getShudderEnvelope(partialTick);
        if (tremor <= 0.004f && shudder <= 0.004f) {
            return;
        }
        float ph = getShiverPhase(partialTick);
        float oscX = Mth.sin(ph * 33.0f) * 0.55f + Mth.sin(ph * 57.0f + 1.1f) * 0.30f + Mth.sin(ph * 83.0f + 2.3f) * 0.15f;
        float oscY = Mth.sin(ph * 39.0f + 0.7f) * 0.55f + Mth.sin(ph * 63.0f + 2.0f) * 0.30f + Mth.sin(ph * 89.0f + 0.5f) * 0.15f;
        float oscZ = Mth.sin(ph * 29.0f + 1.8f) * 0.65f + Mth.sin(ph * 51.0f + 0.4f) * 0.35f;

        float chatX = Mth.sin(ph * 68.0f + 0.3f) * 0.65f + Mth.sin(ph * 97.0f) * 0.35f;
        float chatY = Mth.sin(ph * 74.0f + 1.5f) * 0.65f + Mth.sin(ph * 103.0f) * 0.35f;

        float x = oscX * tremor * 0.0125f + chatX * shudder * 0.0185f;
        float y = oscY * tremor * 0.0095f + chatY * shudder * 0.0140f - shudder * 0.009f;
        float z = oscZ * tremor * 0.0045f + shudder * 0.012f;
        outOffset.set(x, y, z);
    }

    public static float computeHandShakeRollDegrees(LocalPlayer player, float partialTick) {
        if (ClientConfig.isScreenShakeDisabled() || !isColdActive(player)) {
            return 0f;
        }
        float tremor = getTremorIntensity(partialTick);
        float shudder = getShudderEnvelope(partialTick);
        if (tremor <= 0.004f && shudder <= 0.004f) {
            return 0f;
        }
        float ph = getShiverPhase(partialTick);
        float oscR = Mth.sin(ph * 31.0f + 1.6f) * 0.55f + Mth.sin(ph * 59.0f + 0.8f) * 0.45f;
        float chatR = Mth.sin(ph * 71.0f + 0.4f);
        return oscR * tremor * 1.45f + (chatR * 2.4f + shudderSide * 0.9f) * shudder;
    }

    // ---- First-Person Camera Tremor, Shudder & FOV Contraction ----

    public static float computeCameraYawOffsetDegrees(LocalPlayer player, float partialTick) {
        if (ClientConfig.isScreenShakeDisabled() || !isColdActive(player)) {
            return 0f;
        }
        if (player.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated()) {
            return 0f;
        }
        float tremor = getTremorIntensity(partialTick);
        float shudder = getShudderEnvelope(partialTick);
        if (tremor <= 0.004f && shudder <= 0.004f) {
            return 0f;
        }
        float ph = getShiverPhase(partialTick);
        float osc = Mth.sin(ph * 29.0f) * 0.52f + Mth.sin(ph * 47.0f + 1.3f) * 0.33f + Mth.sin(ph * 73.0f + 2.5f) * 0.15f;
        float burst = Mth.sin(ph * 61.0f + 0.6f) * 0.65f + Mth.sin(ph * 89.0f) * 0.35f;
        return osc * tremor * 0.52f + burst * shudder * 0.95f;
    }

    public static float computeCameraPitchOffsetDegrees(LocalPlayer player, float partialTick) {
        if (ClientConfig.isScreenShakeDisabled() || !isColdActive(player)) {
            return 0f;
        }
        if (player.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated()) {
            return 0f;
        }
        float tremor = getTremorIntensity(partialTick);
        float shudder = getShudderEnvelope(partialTick);
        if (tremor <= 0.004f && shudder <= 0.004f) {
            return 0f;
        }
        float ph = getShiverPhase(partialTick);
        float osc = Mth.sin(ph * 35.0f + 0.9f) * 0.55f + Mth.sin(ph * 55.0f + 2.1f) * 0.30f + Mth.sin(ph * 79.0f + 0.4f) * 0.15f;
        float burst = Mth.sin(ph * 67.0f + 1.2f) * 0.65f + Mth.sin(ph * 93.0f) * 0.35f;
        // Subtle involuntary downward curl during chill shudders
        return osc * tremor * 0.42f + (burst * 0.72f + 0.35f) * shudder;
    }

    public static float computeCameraRollDegrees(LocalPlayer player, float partialTick) {
        if (ClientConfig.isScreenShakeDisabled() || !isColdActive(player)) {
            return 0f;
        }
        if (player.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated()) {
            return 0f;
        }
        float tremor = getTremorIntensity(partialTick);
        float shudder = getShudderEnvelope(partialTick);
        if (tremor <= 0.004f && shudder <= 0.004f) {
            return 0f;
        }
        float ph = getShiverPhase(partialTick);
        float osc = Mth.sin(ph * 27.0f + 1.8f) * 0.55f + Mth.sin(ph * 49.0f + 0.5f) * 0.45f;
        float burst = Mth.sin(ph * 59.0f + 0.2f);
        return osc * tremor * 0.68f + (burst * 1.25f + shudderSide * 0.65f) * shudder;
    }

    public static float computeFovMultiplier(LocalPlayer player, float partialTick) {
        if (ClientConfig.isScreenShakeDisabled() || !isColdActive(player)) {
            return 1.0f;
        }
        float tremor = getTremorIntensity(partialTick);
        float shudder = getShudderEnvelope(partialTick);
        if (tremor <= 0.01f && shudder <= 0.01f) {
            return 1.0f;
        }
        // Subtle tense contraction during deep cold and chill shudders
        return 1.0f - tremor * 0.008f - shudder * 0.014f;
    }

    // ---- Third-Person / F5 Body Shivering & Hand-Rubbing Helpers ----

    public static float getPlayerShiverIntensity(Player player, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player) {
            if (!isColdActive(mc.player)) {
                return 0f;
            }
            return Mth.clamp(getTremorIntensity(partialTick) + getShudderEnvelope(partialTick) * 0.85f, 0f, 1.8f);
        }
        if (!isPlayerColdActive(player)) {
            return 0f;
        }
        RemoteColdTrack track = REMOTE_TRACKS.get(player.getUUID());
        if (track != null) {
            float tremor = Mth.lerp(partialTick, track.prevTremorIntensity, track.tremorIntensity);
            float shudder = Mth.lerp(partialTick, track.prevShudderEnvelope, track.shudderEnvelope);
            return Mth.clamp(tremor + shudder * 0.85f, 0f, 1.8f);
        }
        var vars = player.getData(ModAttachments.PLAYER_VARS);
        float cold = vars.getCold();
        if (vars.isWarming() || cold <= ColdExposure.FROST) {
            return 0f;
        }
        float chillT = Mth.clamp((cold - ColdExposure.FROST) / (float) (ColdExposure.MAX - ColdExposure.FROST), 0f, 1f);
        return (float) Math.pow(chillT, 1.35) * 0.80f;
    }

    public static float getPlayerRubBlend(Player player, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player) {
            return getRubBlend(partialTick);
        }
        if (!isPlayerColdActive(player)) {
            return 0f;
        }
        RemoteColdTrack track = REMOTE_TRACKS.get(player.getUUID());
        return track != null ? Mth.lerp(partialTick, track.prevRubBlend, track.rubBlend) : 0f;
    }

    public static float getPlayerRubPhase(Player player, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player) {
            return getRubPhase(partialTick);
        }
        RemoteColdTrack track = REMOTE_TRACKS.get(player.getUUID());
        return track != null ? Mth.lerp(partialTick, track.prevRubPhase, track.rubPhase) : 0f;
    }

    public static boolean isPlayerRubbing(Player player, float partialTick) {
        return getPlayerRubBlend(player, partialTick) > 0.02f;
    }

    public static boolean isLocalPlayerRubbing(Player player, float partialTick) {
        return isPlayerRubbing(player, partialTick);
    }
}
