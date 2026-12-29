package com.mike5321.appletrain.client.util;

import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.sounds.SoundSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Self-contained replacement for Ratatouille's OptionLocker.
 * Respects {@link ClientConfig#isClientOptionLocksEnabled()} and automatically snapshots &
 * restores the player's original settings whenever option locking is disabled for debugging.
 */
public final class ClientOptionLocker {
    private static @Nullable Double lockedGamma;
    private static @Nullable Integer lockedRenderDistance;
    private static @Nullable Boolean lockedShowSubtitles;
    private static @Nullable Boolean lockedAutoJump;
    private static @Nullable CloudStatus lockedCloudStatus;
    private static final Map<SoundSource, Double> LOCKED_SOUND_VOLUMES = new EnumMap<>(SoundSource.class);

    // Saved original values before locks were applied, used to restore on unlock
    private static boolean locksCurrentlyApplied = false;
    private static @Nullable Double savedGamma;
    private static @Nullable Integer savedRenderDistance;
    private static @Nullable Boolean savedShowSubtitles;
    private static @Nullable Boolean savedAutoJump;
    private static @Nullable CloudStatus savedCloudStatus;
    private static final Map<SoundSource, Double> SAVED_SOUND_VOLUMES = new EnumMap<>(SoundSource.class);

    private ClientOptionLocker() {
    }

    public static void lockGamma(double gamma) {
        lockedGamma = gamma;
    }

    public static void lockRenderDistance(int chunks) {
        lockedRenderDistance = chunks;
    }

    public static void lockShowSubtitles(boolean showSubtitles) {
        lockedShowSubtitles = showSubtitles;
    }

    public static void lockAutoJump(boolean autoJump) {
        lockedAutoJump = autoJump;
    }

    public static void lockCloudStatus(@NotNull CloudStatus cloudStatus) {
        lockedCloudStatus = cloudStatus;
    }

    public static void lockSoundCategoryVolume(@NotNull SoundSource source, double volume) {
        LOCKED_SOUND_VOLUMES.put(source, volume);
    }

    public static void tick(@Nullable Minecraft minecraft) {
        if (minecraft == null || minecraft.options == null) {
            return;
        }
        applyOrRestoreImmediately(minecraft);
    }

    public static void applyOrRestoreImmediately(@NotNull Minecraft minecraft) {
        Options options = minecraft.options;
        if (ClientConfig.isClientOptionLocksEnabled() && minecraft.player != null
                && com.mike5321.appletrain.train.TrainService.inRound(minecraft.player)) {
            if (!locksCurrentlyApplied) {
                captureOriginalOptions(options);
                locksCurrentlyApplied = true;
            }
            // Only legacy scenery needs the remote world chunks. Preserve the user's normal
            // view distance on a modular train, including changes made during the round.
            boolean modular = minecraft.player.level().getData(ModAttachments.TRAIN_STATE).modular();
            if (!modular || ClientConfig.isUltraPerfMode()) {
                if (savedRenderDistance == null) savedRenderDistance = options.renderDistance().get();
                applyIfDifferent(options.renderDistance(), lockedRenderDistance);
            } else {
                restoreRenderDistance(options);
            }
            enforceLockedOptions(options);
        } else if (locksCurrentlyApplied) {
            restoreOriginalOptions(options);
            locksCurrentlyApplied = false;
        }
    }

    private static void captureOriginalOptions(@NotNull Options options) {
        savedGamma = options.gamma().get();
        savedShowSubtitles = options.showSubtitles().get();
        savedAutoJump = options.autoJump().get();
        savedCloudStatus = options.cloudStatus().get();

        SAVED_SOUND_VOLUMES.clear();
        for (SoundSource source : LOCKED_SOUND_VOLUMES.keySet()) {
            SAVED_SOUND_VOLUMES.put(source, options.getSoundSourceOptionInstance(source).get());
        }
    }

    private static void enforceLockedOptions(@NotNull Options options) {
        applyIfDifferent(options.gamma(), lockedGamma);
        applyIfDifferent(options.showSubtitles(), lockedShowSubtitles);
        applyIfDifferent(options.autoJump(), lockedAutoJump);
        applyIfDifferent(options.cloudStatus(), lockedCloudStatus);

        for (Map.Entry<SoundSource, Double> entry : LOCKED_SOUND_VOLUMES.entrySet()) {
            applyIfDifferent(options.getSoundSourceOptionInstance(entry.getKey()), entry.getValue());
        }
    }

    private static void restoreRenderDistance(@NotNull Options options) {
        applyIfDifferent(options.renderDistance(), savedRenderDistance);
        savedRenderDistance = null;
    }

    private static void restoreOriginalOptions(@NotNull Options options) {
        applyIfDifferent(options.gamma(), savedGamma);
        restoreRenderDistance(options);
        applyIfDifferent(options.showSubtitles(), savedShowSubtitles);
        applyIfDifferent(options.autoJump(), savedAutoJump);
        applyIfDifferent(options.cloudStatus(), savedCloudStatus);

        for (Map.Entry<SoundSource, Double> entry : SAVED_SOUND_VOLUMES.entrySet()) {
            applyIfDifferent(options.getSoundSourceOptionInstance(entry.getKey()), entry.getValue());
        }
    }

    private static <T> void applyIfDifferent(@NotNull OptionInstance<T> option, @Nullable T desired) {
        if (desired != null && !Objects.equals(option.get(), desired)) {
            option.set(desired);
        }
    }
}
