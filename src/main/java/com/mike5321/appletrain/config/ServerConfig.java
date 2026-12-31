package com.mike5321.appletrain.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side world configuration (appletrain-server.toml).
 * Controls gameplay restrictions, dedicated server view distance enforcement, and round defaults.
 */
public final class ServerConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.BooleanValue ENFORCE_GAMEPLAY_RESTRICTIONS;
    public static final ModConfigSpec.BooleanValue FORCE_SERVER_VIEW_DISTANCE;
    public static final ModConfigSpec.BooleanValue REFEREE_KILLER_NAMES;

    public static final ModConfigSpec.IntValue DEFAULT_KILLER_DIVIDEND;
    public static final ModConfigSpec.IntValue DEFAULT_VIGILANTE_DIVIDEND;
    public static final ModConfigSpec.DoubleValue DEFAULT_BACKFIRE_CHANCE;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.comment("Gameplay restrictions and environment enforcement").push("restrictions");
        ENFORCE_GAMEPLAY_RESTRICTIONS = builder
                .comment("Enforces no-jump, no-chat, no-F3/F5, and limited inventory restrictions for alive adventure players. Set to false for easy debugging.")
                .translation("appletrain.configuration.enforceGameplayRestrictions")
                .define("enforceGameplayRestrictions", true);
        REFEREE_KILLER_NAMES = builder
                .comment("Show killer names only to non-participating spectator or creative operators (permission 2+).")
                .translation("appletrain.configuration.refereeKillerNames")
                .define("refereeKillerNames", false);
        FORCE_SERVER_VIEW_DISTANCE = builder
                .comment("Optional override for dedicated server view distance. Procedural scenery does not require it.")
                .translation("appletrain.configuration.forceServerViewDistance")
                .define("forceServerViewDistance", false);
        builder.pop();

        builder.comment("Default game balance values for new worlds").push("gameplay");
        DEFAULT_KILLER_DIVIDEND = builder
                .comment("Default divisor for determining killer count from total players.")
                .translation("appletrain.configuration.defaultKillerDividend")
                .defineInRange("defaultKillerDividend", 5, 1, 64);
        DEFAULT_VIGILANTE_DIVIDEND = builder
                .comment("Default divisor for determining vigilante count from total players.")
                .translation("appletrain.configuration.defaultVigilanteDividend")
                .defineInRange("defaultVigilanteDividend", 5, 1, 64);
        DEFAULT_BACKFIRE_CHANCE = builder
                .comment("Default chance (0.0 - 1.0) for a revolver shot to backfire on innocent kills when backfire is enabled.")
                .translation("appletrain.configuration.defaultBackfireChance")
                .defineInRange("defaultBackfireChance", 0.2, 0.0, 1.0);
        builder.pop();

        SPEC = builder.build();
    }

    private static volatile Boolean runtimeRestrictionsOverride = null;

    private ServerConfig() {
    }

    public static boolean isEnforceGameplayRestrictions() {
        Boolean override = runtimeRestrictionsOverride;
        if (override != null) {
            return override;
        }
        return !SPEC.isLoaded() || ENFORCE_GAMEPLAY_RESTRICTIONS.get();
    }

    public static void setEnforceGameplayRestrictions(boolean enabled) {
        if (SPEC.isLoaded()) {
            runtimeRestrictionsOverride = null;
            ENFORCE_GAMEPLAY_RESTRICTIONS.set(enabled);
            SPEC.save();
        } else {
            runtimeRestrictionsOverride = enabled;
        }
    }

    public static void clearRuntimeOverrides() {
        runtimeRestrictionsOverride = null;
    }

    public static boolean isForceServerViewDistance() {
        return SPEC.isLoaded() && FORCE_SERVER_VIEW_DISTANCE.get();
    }

    public static int getDefaultKillerDividend() {
        return SPEC.isLoaded() ? DEFAULT_KILLER_DIVIDEND.get() : 5;
    }

    public static int getDefaultVigilanteDividend() {
        return SPEC.isLoaded() ? DEFAULT_VIGILANTE_DIVIDEND.get() : 5;
    }

    public static float getDefaultBackfireChance() {
        return SPEC.isLoaded() ? DEFAULT_BACKFIRE_CHANCE.get().floatValue() : 0.2f;
    }
}
