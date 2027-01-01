package com.mike5321.appletrain.api;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.gamemode.BaiyuGameMode;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Registry of playable game modes.
 */
public final class ModGameModes {
    public static final Map<ResourceLocation, GameMode> GAME_MODES = new LinkedHashMap<>();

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
