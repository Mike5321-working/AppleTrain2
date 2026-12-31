package com.mike5321.appletrain.api;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.gamemode.DiscoveryGameMode;
import com.mike5321.appletrain.game.gamemode.JourneyGameMode;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class ModGameModes {
    public static final Map<ResourceLocation,GameMode> GAME_MODES = new LinkedHashMap<>();
    public static final ResourceLocation JOURNEY_ID = AppleTrainMod.id("journey");
    public static final ResourceLocation DISCOVERY_ID = AppleTrainMod.id("discovery");
    public static final GameMode JOURNEY = registerGameMode(JOURNEY_ID, new JourneyGameMode(JOURNEY_ID));
    public static final GameMode DISCOVERY = registerGameMode(DISCOVERY_ID, new DiscoveryGameMode(DISCOVERY_ID));

    private ModGameModes() {}

    public static GameMode registerGameMode(ResourceLocation id, GameMode mode) {
        GAME_MODES.put(id, mode);
        return mode;
    }

    /** Old command blocks and saves enter the new game; these are not separate playable modes. */
    public static @Nullable GameMode fromId(@Nullable ResourceLocation id) {
        if (id == null) return null;
        if (GAME_MODES.containsKey(id)) return GAME_MODES.get(id);
        if (!Set.of("appletrain", "wathe", "trainmurdermystery", "minecraft").contains(id.getNamespace())) return null;
        return switch (id.getPath()) {
            case "murder", "secret_murder", "loose_ends" -> JOURNEY;
            default -> GAME_MODES.get(AppleTrainMod.id(id.getPath()));
        };
    }
}
