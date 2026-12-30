package com.mike5321.appletrain.client.util;

import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Self-contained looping background ambience sound controller replacing Ratatouille's AmbienceUtil.
 * Handles smooth fade-in / fade-out transitions and automatic cleanup on disconnect.
 */
public final class BackgroundAmbienceManager {
    private static final List<BackgroundAmbience> REGISTERED = new ArrayList<>();
    private static final Map<BackgroundAmbience, FadingAmbienceSound> ACTIVE_SOUNDS = new IdentityHashMap<>();

    private BackgroundAmbienceManager() {
    }

    public static void register(@NotNull BackgroundAmbience ambience) {
        REGISTERED.add(ambience);
    }

    public static void register(
            @NotNull Supplier<SoundEvent> soundSupplier,
            @NotNull Predicate<LocalPlayer> condition,
            int fadeTicks
    ) {
        register(new BackgroundAmbience(soundSupplier, condition, fadeTicks, 1.0F));
    }

    public static void tick(@Nullable Minecraft minecraft) {
        if (minecraft == null) {
            return;
        }
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            stopAll(minecraft.getSoundManager());
            return;
        }
        if (minecraft.isPaused()) {
            return;
        }

        SoundManager soundManager = minecraft.getSoundManager();
        // Minecraft stops every channel at zero master gain. Do not retain an instance
        // that the engine declined to start during the boarding or settlement fade.
        if (minecraft.options.getSoundSourceVolume(SoundSource.MASTER) <= 0
                || minecraft.options.getSoundSourceVolume(SoundSource.AMBIENT) <= 0
                || minecraft.level.getData(ModAttachments.GAME_STATE).getFade() >= GameConstants.FADE_TIME) {
            stopAll(soundManager);
            return;
        }
        for (BackgroundAmbience ambience : REGISTERED) {
            boolean shouldPlay = false;
            try {
                shouldPlay = ambience.condition().test(player);
            } catch (Exception ignored) {
                shouldPlay = false;
            }

            FadingAmbienceSound active = ACTIVE_SOUNDS.get(ambience);
            if (active != null && (active.isStopped() || !soundManager.isActive(active))) {
                ACTIVE_SOUNDS.remove(ambience);
                active = null;
            }

            if (shouldPlay && active == null) {
                SoundEvent soundEvent = ambience.soundSupplier().get();
                if (soundEvent != null) {
                    FadingAmbienceSound instance = new FadingAmbienceSound(soundEvent, ambience, minecraft);
                    soundManager.play(instance);
                    if (soundManager.isActive(instance)) ACTIVE_SOUNDS.put(ambience, instance);
                }
            }
        }
    }

    public static void stopAll(@Nullable SoundManager soundManager) {
        if (ACTIVE_SOUNDS.isEmpty()) {
            return;
        }
        for (FadingAmbienceSound sound : ACTIVE_SOUNDS.values()) {
            sound.forceStop();
            if (soundManager != null) {
                soundManager.stop(sound);
            }
        }
        ACTIVE_SOUNDS.clear();
    }

    public record BackgroundAmbience(
            @NotNull Supplier<SoundEvent> soundSupplier,
            @NotNull Predicate<LocalPlayer> condition,
            int fadeTicks,
            float maxVolume
    ) {
        public BackgroundAmbience {
            fadeTicks = Math.max(1, fadeTicks);
            maxVolume = Mth.clamp(maxVolume, 0.0F, 1.0F);
        }
    }

    private static final class FadingAmbienceSound extends AbstractTickableSoundInstance {
        private final BackgroundAmbience ambience;
        private final Minecraft minecraft;
        private int progress;

        private FadingAmbienceSound(
                @NotNull SoundEvent soundEvent,
                @NotNull BackgroundAmbience ambience,
                @NotNull Minecraft minecraft
        ) {
            super(soundEvent, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            this.ambience = ambience;
            this.minecraft = minecraft;
            this.looping = true;
            this.delay = 0;
            this.pitch = 1.0F;
            this.volume = 0.0F;
            this.attenuation = Attenuation.NONE;
            this.relative = true;
            this.progress = 0;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            LocalPlayer player = this.minecraft.player;
            if (player == null || player.isRemoved() || this.minecraft.level == null) {
                this.stop();
                return;
            }

            boolean active;
            try {
                active = this.ambience.condition().test(player);
            } catch (Exception ignored) {
                active = false;
            }

            if (active) {
                if (this.progress < this.ambience.fadeTicks()) {
                    this.progress++;
                }
            } else {
                this.progress--;
                if (this.progress <= 0) {
                    this.volume = 0.0F;
                    this.stop();
                    return;
                }
            }

            float ratio = (float) this.progress / (float) this.ambience.fadeTicks();
            float baseVol = Mth.clamp(ratio, 0.0F, 1.0F) * this.ambience.maxVolume();
            this.volume = baseVol * com.mike5321.appletrain.client.downed.DownedClientController.getAmbienceVolumeMultiplier();
            this.pitch = com.mike5321.appletrain.client.downed.DownedClientController.getAmbiencePitchMultiplier();
        }

        private void forceStop() {
            this.stop();
        }
    }
}
