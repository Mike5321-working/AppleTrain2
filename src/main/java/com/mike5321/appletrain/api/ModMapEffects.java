package com.mike5321.appletrain.api;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.mapeffect.GenericMapEffect;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressDayTrainMapEffect;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressLobbyMapEffect;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressNightTrainMapEffect;
import com.mike5321.appletrain.game.mapeffect.HarpyExpressSundownTrainMapEffect;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Registry of all built-in and extension map effects.
 */
public final class ModMapEffects {
    public static final Map<ResourceLocation, MapEffect> MAP_EFFECTS = new LinkedHashMap<>();

    public static final ResourceLocation HARPY_EXPRESS_LOBBY_ID = AppleTrainMod.id("harpy_express_lobby");
    public static final ResourceLocation HARPY_EXPRESS_NIGHT_ID = AppleTrainMod.id("harpy_express_night");
    public static final ResourceLocation HARPY_EXPRESS_DAY_ID = AppleTrainMod.id("harpy_express_day");
    public static final ResourceLocation HARPY_EXPRESS_SUNDOWN_ID = AppleTrainMod.id("harpy_express_sundown");
    public static final ResourceLocation GENERIC_ID = AppleTrainMod.id("generic");

    public static final MapEffect HARPY_EXPRESS_LOBBY = registerMapEffect(
            HARPY_EXPRESS_LOBBY_ID, new HarpyExpressLobbyMapEffect(HARPY_EXPRESS_LOBBY_ID));
    public static final MapEffect HARPY_EXPRESS_NIGHT = registerMapEffect(
            HARPY_EXPRESS_NIGHT_ID, new HarpyExpressNightTrainMapEffect(HARPY_EXPRESS_NIGHT_ID));
    public static final MapEffect HARPY_EXPRESS_DAY = registerMapEffect(
            HARPY_EXPRESS_DAY_ID, new HarpyExpressDayTrainMapEffect(HARPY_EXPRESS_DAY_ID));
    public static final MapEffect HARPY_EXPRESS_SUNDOWN = registerMapEffect(
            HARPY_EXPRESS_SUNDOWN_ID, new HarpyExpressSundownTrainMapEffect(HARPY_EXPRESS_SUNDOWN_ID));
    public static final MapEffect GENERIC = registerMapEffect(
            GENERIC_ID, new GenericMapEffect(GENERIC_ID));

    private ModMapEffects() {
    }

    public static MapEffect registerMapEffect(ResourceLocation identifier, MapEffect mapEffect) {
        MAP_EFFECTS.put(identifier, mapEffect);
        return mapEffect;
    }

    public static @Nullable MapEffect fromId(@Nullable ResourceLocation id) {
        if (id == null) {
            return null;
        }
        MapEffect direct = MAP_EFFECTS.get(id);
        if (direct != null) {
            return direct;
        }
        if ("wathe".equals(id.getNamespace()) || "trainmurdermystery".equals(id.getNamespace())) {
            return MAP_EFFECTS.get(AppleTrainMod.id(id.getPath()));
        }
        return null;
    }
}
