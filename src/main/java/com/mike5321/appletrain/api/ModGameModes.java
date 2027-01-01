package com.mike5321.appletrain.api;

import com.mike5321.appletrain.game.gamemode.BaiyuGameMode;
import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.gamemode.JourneyGameMode;
import com.mike5321.appletrain.game.gamemode.MurderGameMode;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Registry of playable game modes.
 */
public final class ModGameModes {
    public static final Map<ResourceLocation, GameMode> GAME_MODES = new LinkedHashMap<>();

    public static final ResourceLocation MURDER_ID = AppleTrainMod.id("murder");

    // Read-only compatibility for an already-running legacy save. No command or UI registration.
    public static final GameMode MURDER = new MurderGameMode(MURDER_ID);
    public static final ResourceLocation JOURNEY_ID = AppleTrainMod.id("harpy_journey");
    public static final GameMode JOURNEY = registerGameMode(JOURNEY_ID, new JourneyGameMode(JOURNEY_ID));

    // The fixed-map Baiyu campaign keeps its original save identifier.
    public static final ResourceLocation BAIYU_ID = AppleTrainMod.id("journey");
    public static final GameMode BAIYU = registerGameMode(BAIYU_ID, new BaiyuGameMode(BAIYU_ID));

    private ModGameModes() {
    }

    public static GameMode registerGameMode(ResourceLocation identifier, GameMode gameMode) {
        GAME_MODES.put(identifier, gameMode);
        return gameMode;
    }

    public static @Nullable GameMode fromId(@Nullable ResourceLocation id) {
        return id != null ? GAME_MODES.get(id) : null;
    }
}
