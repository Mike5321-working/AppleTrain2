package com.mike5321.appletrain.api;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.gamemode.DiscoveryGameMode;
import com.mike5321.appletrain.game.gamemode.LooseEndsGameMode;
import com.mike5321.appletrain.game.gamemode.MurderGameMode;
import com.mike5321.appletrain.game.gamemode.SecretMurderGameMode;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Registry of playable game modes (Murder, Discovery, Loose Ends, Secret Murder).
 */
public final class ModGameModes {
    public static final Map<ResourceLocation, GameMode> GAME_MODES = new LinkedHashMap<>();

    public static final ResourceLocation MURDER_ID = AppleTrainMod.id("murder");
    public static final ResourceLocation DISCOVERY_ID = AppleTrainMod.id("discovery");
    public static final ResourceLocation LOOSE_ENDS_ID = AppleTrainMod.id("loose_ends");
    public static final ResourceLocation SECRET_MURDER_ID = AppleTrainMod.id("secret_murder");

    public static final GameMode MURDER = registerGameMode(MURDER_ID, new MurderGameMode(MURDER_ID));
    public static final GameMode DISCOVERY = registerGameMode(DISCOVERY_ID, new DiscoveryGameMode(DISCOVERY_ID));
    public static final GameMode LOOSE_ENDS = registerGameMode(LOOSE_ENDS_ID, new LooseEndsGameMode(LOOSE_ENDS_ID));
    public static final GameMode SECRET_MURDER = registerGameMode(SECRET_MURDER_ID, new SecretMurderGameMode(SECRET_MURDER_ID));

    private ModGameModes() {
    }

    public static GameMode registerGameMode(ResourceLocation identifier, GameMode gameMode) {
        GAME_MODES.put(identifier, gameMode);
        return gameMode;
    }

    public static @Nullable GameMode fromId(@Nullable ResourceLocation id) {
        if (id == null) {
            return null;
        }
        GameMode direct = GAME_MODES.get(id);
        if (direct != null) {
            return direct;
        }
        if ("wathe".equals(id.getNamespace()) || "trainmurdermystery".equals(id.getNamespace())) {
            return GAME_MODES.get(AppleTrainMod.id(id.getPath()));
        }
        return null;
    }
}
