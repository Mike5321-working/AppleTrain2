package com.mike5321.appletrain.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side world configuration (appletrain-server.toml).
 * Controls gameplay restrictions, dedicated server view distance enforcement,
 * free weapon skins, legacy Wathe map import compatibility, and round defaults.
 */
public final class ServerConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.BooleanValue ENFORCE_GAMEPLAY_RESTRICTIONS;
    public static final ModConfigSpec.BooleanValue FORCE_SERVER_VIEW_DISTANCE;
    public static final ModConfigSpec.BooleanValue REFEREE_KILLER_NAMES;
    public static final ModConfigSpec.BooleanValue ALLOW_FREE_WEAPON_SKINS;
    public static final ModConfigSpec.BooleanValue ENABLE_LEGACY_WATHE_MAP_COMPAT;

    public static final ModConfigSpec.IntValue DEFAULT_KILLER_DIVIDEND;
    public static final ModConfigSpec.IntValue DEFAULT_VIGILANTE_DIVIDEND;
    public static final ModConfigSpec.DoubleValue DEFAULT_BACKFIRE_CHANCE;
    public static final ModConfigSpec.DoubleValue DEFAULT_SECRET_MURDER_CHANCE;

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
                .comment("Forces dedicated server view distance to 32 chunks so moving train scenery stays visible.")
                .translation("appletrain.configuration.forceServerViewDistance")
                .define("forceServerViewDistance", true);
        builder.pop();

        builder.comment("Cosmetics and legacy compatibility").push("features");
        ALLOW_FREE_WEAPON_SKINS = builder
                .comment("Allows all players to cycle knife and revolver skins by right-clicking them in the inventory.")
                .translation("appletrain.configuration.allowFreeWeaponSkins")
                .define("allowFreeWeaponSkins", true);
        ENABLE_LEGACY_WATHE_MAP_COMPAT = builder
                .comment("On first load of a legacy Wathe world, automatically imports MapVariables coordinates from data/cardinal_world_components.dat.")
                .translation("appletrain.configuration.enableLegacyWatheMapCompat")
                .define("enableLegacyWatheMapCompat", true);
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
        DEFAULT_SECRET_MURDER_CHANCE = builder
                .comment("Default chance (0.0 - 1.0) to trigger Secret Murder mode.")
                .translation("appletrain.configuration.defaultSecretMurderChance")
                .defineInRange("defaultSecretMurderChance", 0.1, 0.0, 1.0);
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
        return !SPEC.isLoaded() || FORCE_SERVER_VIEW_DISTANCE.get();
    }

    public static boolean isAllowFreeWeaponSkins() {
        return !SPEC.isLoaded() || ALLOW_FREE_WEAPON_SKINS.get();
    }

    public static boolean isEnableLegacyWatheMapCompat() {
        return !SPEC.isLoaded() || ENABLE_LEGACY_WATHE_MAP_COMPAT.get();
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

    public static float getDefaultSecretMurderChance() {
        return SPEC.isLoaded() ? DEFAULT_SECRET_MURDER_CHANCE.get().floatValue() : 0.1f;
    }
}
