package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.registry.ModSounds;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.CreditsAndAttributionScreen;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.Musics;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Adaptive 3-layer main menu music controller for {@link AppleTrainTitleScreen}.
 *
 * <p>Coordinates three sample-locked 90.0 s C-minor loop layers ({@code piano}, {@code synth},
 * {@code suspense}) across every title transition:
 * <ul>
 *   <li><b>Startup tunnel emergence</b>: waits for {@code intro.wav} / {@code lock.wav} to settle,
 *       then swells the dark nocturnal synth bed first and blooms the piano as the headlamp and
 *       wordmark emerge onto the viaduct.</li>
 *   <li><b>Camera push to Multiplayer / Singleplayer</b>: follows {@code travel} ({@code 0 -> 1}),
 *       stepping the piano slightly back for list readability while warming up the train sub-pulse
 *       and werewolf suspense shimmer.</li>
 *   <li><b>Options / Mod list / World creation sub-screens</b>: keeps the loop running seamlessly
 *       with a soft frosted-glass focus duck rather than cutting or restarting.</li>
 *   <li><b>Departure pan &amp; tunnel portal dive</b>: holds poised boarding suspense during world
 *       or server connection, then dissolves piano/chimes into the tunnel mouth and settles the
 *       low train synth to silence with a subtle nocturnal Doppler hush as the frame reaches black.</li>
 *   <li><b>Vanilla menu / Credits handoff</b>: smoothly fades out when entering {@code 原版菜单} or
 *       Credits, and suppresses vanilla {@link Musics#MENU} everywhere else on the custom title flow.</li>
 * </ul>
 */
public final class TitleMusicController {
    private static final float ARRIVAL_FADE_SECONDS = 2.25F;
    private static final float VANILLA_FADEOUT_SECONDS = 0.90F;
    private static final float WORLD_FALLBACK_FADEOUT_SECONDS = 0.70F;
    private static final float MIX_RESPONSE_RATE = 4.6F;

    private static @Nullable LayerSound pianoSound;
    private static @Nullable LayerSound synthSound;
    private static @Nullable LayerSound suspenseSound;

    private static long lastUpdateNanos = -1L;
    private static boolean startupOverlayHolding = false;
    private static float latestCameraTravel = 0.0F;
    private static float tunnelCrossingProgress = -1.0F;

    private static float masterFade = 0.0F;
    private static float currentPianoMix = 0.95F;
    private static float currentSynthMix = 0.90F;
    private static float currentSuspenseMix = 0.72F;
    private static float currentPitch = 1.0F;

    private static float effectivePianoGain = 0.0F;
    private static float effectiveSynthGain = 0.0F;
    private static float effectiveSuspenseGain = 0.0F;

    private TitleMusicController() {
    }

    /** Called by {@link com.mike5321.appletrain.client.startup.AppleTrainLoadingOverlay} each render frame. */
    public static void onStartupOverlay(float fadeOutTimer, float arrivalProgress, boolean hasAppleTrainTitle) {
        if (!hasAppleTrainTitle) {
            startupOverlayHolding = false;
            return;
        }
        // Hold music back during initial reload and the 0..0.88 s post-lock black pause so intro.wav/lock.wav stay clean.
        startupOverlayHolding = fadeOutTimer < 0.88F && arrivalProgress <= 0.0F;
    }

    public static void onStartupOverlayFinished() {
        startupOverlayHolding = false;
    }

    /** Called by {@link AppleTrainTitleScreen} with the current camera zoom travel (0 = HOME, 1 = SERVERS/WORLDS). */
    public static void onTitleRender(float cameraTravel) {
        latestCameraTravel = Mth.clamp(cameraTravel, 0.0F, 1.0F);
    }

    /** Called by {@link TrainJoin} during the final tunnel dive into the world (0 = tunnel mouth, 1 = full black). */
    public static void onTunnelCrossing(float progress) {
        tunnelCrossingProgress = Mth.clamp(progress, 0.0F, 1.0F);
    }

    public static void onTunnelFinished() {
        tunnelCrossingProgress = 1.0F;
        Minecraft minecraft = Minecraft.getInstance();
        stopEnsemble(minecraft != null ? minecraft.getSoundManager() : null);
        resetEnvelope();
    }

    public static void onPlaySound(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        if (sound == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null
                && SoundEvents.MUSIC_MENU.value().getLocation().equals(sound.getLocation())
                && shouldSuppressVanillaMenuMusic(minecraft)) {
            event.setSound(null);
        }
    }

    public static void tick(@Nullable Minecraft minecraft) {
        if (minecraft == null || minecraft.options == null) {
            return;
        }

        long now = Util.getNanos();
        float dt = lastUpdateNanos < 0L
                ? 0.05F
                : Mth.clamp((now - lastUpdateNanos) / 1_000_000_000.0F, 0.001F, 0.15F);
        lastUpdateNanos = now;

        if (!(minecraft.getOverlay() instanceof LoadingOverlay)) {
            startupOverlayHolding = false;
        }
        if (!TrainJoin.isArriving(minecraft.screen)) {
            tunnelCrossingProgress = -1.0F;
        }
        if (!(minecraft.screen instanceof AppleTrainTitleScreen) && !TrainJoin.isDeparting()) {
            latestCameraTravel = 0.0F;
        }

        SoundManager soundManager = minecraft.getSoundManager();
        float configVol = Mth.clamp(ClientConfig.getTitleMusicVolume(), 0.0F, 1.0F);
        boolean audioMuted = configVol <= 0.001F
                || minecraft.options.getSoundSourceVolume(SoundSource.MASTER) <= 0.0F
                || minecraft.options.getSoundSourceVolume(SoundSource.AMBIENT) <= 0.0F;

        if (audioMuted) {
            stopEnsemble(soundManager);
            resetEnvelope();
            return;
        }

        if (shouldSuppressVanillaMenuMusic(minecraft)) {
            minecraft.getMusicManager().stopPlaying(Musics.MENU);
        }

        Mode mode = classifyMode(minecraft);

        // If one channel of the 3-layer trio was dropped (e.g. F3+T sound reload), reset atomically so layers never drift.
        if (hasAnyLayer() && !isEnsembleHealthy(soundManager)) {
            stopEnsemble(soundManager);
            masterFade = 0.0F;
        }

        if (mode.wantsPlayback()) {
            if (!hasAnyLayer()) {
                resetMixForEntry(mode);
                if (!startEnsemble(soundManager)) {
                    return;
                }
            }
            masterFade = Math.min(1.0F, masterFade + dt / ARRIVAL_FADE_SECONDS);
        } else {
            if (!hasAnyLayer()) {
                resetEnvelope();
                return;
            }
            if (minecraft.level != null && minecraft.isPaused()) {
                // SoundEngine suspends TickableSoundInstance updates while paused in singleplayer; cut cleanly at once.
                stopEnsemble(soundManager);
                resetEnvelope();
                return;
            }
            if (mode == Mode.TUNNEL_DIVE && tunnelCrossingProgress >= 0.0F) {
                if (tunnelCrossingProgress >= 0.99F) {
                    stopEnsemble(soundManager);
                    resetEnvelope();
                    return;
                }
            } else {
                float fadeSeconds = mode == Mode.VANILLA_OR_CREDITS
                        ? VANILLA_FADEOUT_SECONDS
                        : WORLD_FALLBACK_FADEOUT_SECONDS;
                masterFade = Math.max(0.0F, masterFade - dt / fadeSeconds);
                if (masterFade <= 0.001F) {
                    stopEnsemble(soundManager);
                    resetEnvelope();
                    return;
                }
            }
        }

        // Smoothly glide the 3 vertical layer weights toward the active UI state's target balance.
        float targetPiano = targetPianoWeight(mode);
        float targetSynth = targetSynthWeight(mode);
        float targetSuspense = targetSuspenseWeight(mode);
        float alpha = 1.0F - (float) Math.exp(-dt * MIX_RESPONSE_RATE);
        currentPianoMix = Mth.lerp(alpha, currentPianoMix, targetPiano);
        currentSynthMix = Mth.lerp(alpha, currentSynthMix, targetSynth);
        currentSuspenseMix = Mth.lerp(alpha, currentSuspenseMix, targetSuspense);

        // Staggered arrival gates: dark nocturnal synth rises first, piano blooms with the wordmark, shimmer settles last.
        float synthGate = smoothstep(0.00F, 0.72F, masterFade);
        float pianoGate = smoothstep(0.16F, 0.94F, masterFade);
        float suspenseGate = smoothstep(0.26F, 1.00F, masterFade);
        float targetPitch = 1.0F;

        if (mode == Mode.TUNNEL_DIVE && tunnelCrossingProgress >= 0.0F) {
            float u = tunnelCrossingProgress;
            float townVanish = 1.0F - smoothstep(0.00F, 0.76F, u);
            float railHush = 1.0F - smoothstep(0.08F, 0.98F, u);
            pianoGate *= townVanish;
            suspenseGate *= townVanish;
            synthGate *= railHush;
            targetPitch = Mth.lerp(smoothstep(0.0F, 1.0F, u), 1.0F, 0.976F);
        } else if (mode == Mode.IN_WORLD_FADEOUT) {
            targetPitch = Mth.lerp(1.0F - masterFade, 1.0F, 0.985F);
        }

        currentPitch = Mth.lerp(Math.min(1.0F, dt * 8.0F), currentPitch, targetPitch);

        effectivePianoGain = Mth.clamp(configVol * currentPianoMix * pianoGate, 0.0F, 1.0F);
        effectiveSynthGain = Mth.clamp(configVol * currentSynthMix * synthGate, 0.0F, 1.0F);
        effectiveSuspenseGain = Mth.clamp(configVol * currentSuspenseMix * suspenseGate, 0.0F, 1.0F);
    }

    private static boolean shouldSuppressVanillaMenuMusic(@NotNull Minecraft minecraft) {
        if (minecraft.isDemo() || ClientConfig.getTitleMusicVolume() <= 0.001F) {
            return false;
        }
        if (minecraft.level != null) {
            return TrainJoin.isArriving(minecraft.screen);
        }
        Screen screen = minecraft.screen;
        return !(screen instanceof TitleScreen) && !(screen instanceof CreditsAndAttributionScreen);
    }

    private static Mode classifyMode(@NotNull Minecraft minecraft) {
        if (minecraft.isDemo()) {
            return Mode.VANILLA_OR_CREDITS;
        }
        if (startupOverlayHolding) {
            return Mode.STARTUP_HOLD;
        }
        Screen screen = minecraft.screen;
        if (TrainJoin.isArriving(screen)) {
            return tunnelCrossingProgress >= 0.0F ? Mode.TUNNEL_DIVE : Mode.DEPARTURE_LOADING;
        }
        if (minecraft.level != null) {
            return Mode.IN_WORLD_FADEOUT;
        }
        if (screen instanceof TitleScreen || screen instanceof CreditsAndAttributionScreen) {
            return Mode.VANILLA_OR_CREDITS;
        }
        if (TrainJoin.isDeparting()) {
            return Mode.DEPARTURE_LOADING;
        }
        if (screen instanceof AppleTrainTitleScreen) {
            return Mode.TITLE_ACTIVE;
        }
        // Options, language, mod list, server editor, world creation, or disconnect notice with no active world.
        return Mode.SUBSCREEN_FOCUS;
    }

    private static float targetPianoWeight(Mode mode) {
        return switch (mode) {
            case TITLE_ACTIVE -> Mth.lerp(smoothstep(0.0F, 1.0F, latestCameraTravel), 0.96F, 0.75F);
            case DEPARTURE_LOADING, TUNNEL_DIVE -> 0.48F;
            case SUBSCREEN_FOCUS -> 0.45F;
            default -> currentPianoMix;
        };
    }

    private static float targetSynthWeight(Mode mode) {
        return switch (mode) {
            case TITLE_ACTIVE -> Mth.lerp(smoothstep(0.0F, 1.0F, latestCameraTravel), 0.90F, 1.00F);
            case DEPARTURE_LOADING, TUNNEL_DIVE -> 0.98F;
            case SUBSCREEN_FOCUS -> 0.74F;
            default -> currentSynthMix;
        };
    }

    private static float targetSuspenseWeight(Mode mode) {
        return switch (mode) {
            case TITLE_ACTIVE -> Mth.lerp(smoothstep(0.0F, 1.0F, latestCameraTravel), 0.72F, 1.00F);
            case DEPARTURE_LOADING, TUNNEL_DIVE -> 0.95F;
            case SUBSCREEN_FOCUS -> 0.32F;
            default -> currentSuspenseMix;
        };
    }

    private static void resetMixForEntry(Mode mode) {
        masterFade = 0.0F;
        currentPitch = 1.0F;
        currentPianoMix = targetPianoWeight(mode);
        currentSynthMix = targetSynthWeight(mode);
        currentSuspenseMix = targetSuspenseWeight(mode);
        effectivePianoGain = 0.0F;
        effectiveSynthGain = 0.0F;
        effectiveSuspenseGain = 0.0F;
    }

    private static void resetEnvelope() {
        masterFade = 0.0F;
        currentPitch = 1.0F;
        effectivePianoGain = 0.0F;
        effectiveSynthGain = 0.0F;
        effectiveSuspenseGain = 0.0F;
    }

    private static boolean hasAnyLayer() {
        return pianoSound != null || synthSound != null || suspenseSound != null;
    }

    private static boolean isEnsembleHealthy(@NotNull SoundManager soundManager) {
        return pianoSound != null && !pianoSound.isStopped() && soundManager.isActive(pianoSound)
                && synthSound != null && !synthSound.isStopped() && soundManager.isActive(synthSound)
                && suspenseSound != null && !suspenseSound.isStopped() && soundManager.isActive(suspenseSound);
    }

    private static boolean startEnsemble(@NotNull SoundManager soundManager) {
        SoundEvent pianoEvent = ModSounds.MUSIC_MENU_PIANO.get();
        SoundEvent synthEvent = ModSounds.MUSIC_MENU_SYNTH.get();
        SoundEvent suspenseEvent = ModSounds.MUSIC_MENU_SUSPENSE.get();
        if (pianoEvent == null || synthEvent == null || suspenseEvent == null) {
            return false;
        }

        stopEnsemble(soundManager);
        LayerSound piano = new LayerSound(pianoEvent, LayerRole.PIANO);
        LayerSound synth = new LayerSound(synthEvent, LayerRole.SYNTH);
        LayerSound suspense = new LayerSound(suspenseEvent, LayerRole.SUSPENSE);

        soundManager.play(piano);
        soundManager.play(synth);
        soundManager.play(suspense);

        if (!soundManager.isActive(piano) || !soundManager.isActive(synth) || !soundManager.isActive(suspense)) {
            piano.forceStop();
            synth.forceStop();
            suspense.forceStop();
            soundManager.stop(piano);
            soundManager.stop(synth);
            soundManager.stop(suspense);
            return false;
        }

        pianoSound = piano;
        synthSound = synth;
        suspenseSound = suspense;
        return true;
    }

    public static void stopEnsemble(@Nullable SoundManager soundManager) {
        stopSingle(soundManager, pianoSound);
        stopSingle(soundManager, synthSound);
        stopSingle(soundManager, suspenseSound);
        pianoSound = null;
        synthSound = null;
        suspenseSound = null;
    }

    private static void stopSingle(@Nullable SoundManager soundManager, @Nullable LayerSound instance) {
        if (instance == null) {
            return;
        }
        instance.forceStop();
        if (soundManager != null) {
            soundManager.stop(instance);
        }
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        if (edge1 <= edge0) {
            return x >= edge1 ? 1.0F : 0.0F;
        }
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private enum Mode {
        STARTUP_HOLD(false),
        TITLE_ACTIVE(true),
        SUBSCREEN_FOCUS(true),
        DEPARTURE_LOADING(true),
        TUNNEL_DIVE(false),
        VANILLA_OR_CREDITS(false),
        IN_WORLD_FADEOUT(false);

        private final boolean playback;

        Mode(boolean playback) {
            this.playback = playback;
        }

        boolean wantsPlayback() {
            return this.playback;
        }
    }

    private enum LayerRole {
        PIANO,
        SYNTH,
        SUSPENSE
    }

    private static final class LayerSound extends AbstractTickableSoundInstance {
        private final LayerRole role;

        private LayerSound(@NotNull SoundEvent soundEvent, @NotNull LayerRole role) {
            super(soundEvent, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            this.role = role;
            this.looping = true;
            this.delay = 0;
            this.pitch = 1.0F;
            this.volume = 0.0F;
            this.attenuation = Attenuation.NONE;
            this.relative = true;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            this.volume = switch (this.role) {
                case PIANO -> effectivePianoGain;
                case SYNTH -> effectiveSynthGain;
                case SUSPENSE -> effectiveSuspenseGain;
            };
            this.pitch = currentPitch;
        }

        private void forceStop() {
            this.volume = 0.0F;
            this.stop();
        }
    }
}
