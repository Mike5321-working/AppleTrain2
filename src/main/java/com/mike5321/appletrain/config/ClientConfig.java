package com.mike5321.appletrain.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Client-side configuration (appletrain-client.toml).
 * Replaces Wathe's MidnightLib config and adds a debug toggle for client option locks.
 */
public final class ClientConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.BooleanValue VOICE_OCCLUSION;
    public static final ModConfigSpec.DoubleValue TITLE_MUSIC_VOLUME;
    public static final ModConfigSpec.BooleanValue ULTRA_PERF_MODE;
    public static final ModConfigSpec.BooleanValue DISABLE_SCREEN_SHAKE;
    public static final ModConfigSpec.BooleanValue SHOW_COLD_METER;
    public static final ModConfigSpec.BooleanValue ENABLE_CLIENT_OPTION_LOCKS;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.comment("Rendering and performance settings").push("performance");
        ULTRA_PERF_MODE = builder
                .comment("Ultra performance mode: locks render distance to 2 chunks.")
                .translation("appletrain.configuration.ultraPerfMode")
                .define("ultraPerfMode", false);
        builder.pop();

        builder.comment("Audio and Simple Voice Chat proximity effects").push("audio");
        VOICE_OCCLUSION = builder
                .comment("Muffle nearby players behind walls and doors. Disable if another mod already filters voice chat.")
                .translation("appletrain.configuration.voiceOcclusion")
                .define("voiceOcclusion", true);
        TITLE_MUSIC_VOLUME = builder
                .comment("Volume multiplier for the custom AppleTrain main menu background music (0.0 disables menu music).")
                .translation("appletrain.configuration.titleMusicVolume")
                .defineInRange("titleMusicVolume", 1.0, 0.0, 1.0);
        builder.pop();

        builder.comment("Visual and camera comfort settings").push("visuals");
        DISABLE_SCREEN_SHAKE = builder
                .comment("Disables train movement and wind exposure camera shake.")
                .translation("appletrain.configuration.disableScreenShake")
                .define("disableScreenShake", false);
        SHOW_COLD_METER = builder
                .comment("Keep the numerical cold meter visible in addition to physical cues.")
                .translation("appletrain.configuration.showColdMeter")
                .define("showColdMeter", false);
        builder.pop();

        builder.comment("Client option enforcement & debugging").push("debug");
        ENABLE_CLIENT_OPTION_LOCKS = builder
                .comment("Locks gamma, render distance, clouds, subtitles, auto-jump, and sound category volumes to the intended train atmosphere. Set to false during development or debugging.")
                .translation("appletrain.configuration.enableClientOptionLocks")
                .define("enableClientOptionLocks", true);
        builder.pop();

        SPEC = builder.build();
    }

    private ClientConfig() {
    }

    public static boolean isVoiceOcclusionEnabled() {
        return !SPEC.isLoaded() || VOICE_OCCLUSION.get();
    }

    public static float getTitleMusicVolume() {
        return !SPEC.isLoaded() ? 1.0F : TITLE_MUSIC_VOLUME.get().floatValue();
    }

    public static boolean isUltraPerfMode() {
        return SPEC.isLoaded() && ULTRA_PERF_MODE.get();
    }

    public static boolean isScreenShakeDisabled() {
        return SPEC.isLoaded() && DISABLE_SCREEN_SHAKE.get();
    }

    public static boolean showColdMeter() {
        return SPEC.isLoaded() && SHOW_COLD_METER.get();
    }

    public static boolean isClientOptionLocksEnabled() {
        return !SPEC.isLoaded() || ENABLE_CLIENT_OPTION_LOCKS.get();
    }

    public static int getLockedRenderDistance() {
        return isUltraPerfMode() ? 2 : 32;
    }
}
