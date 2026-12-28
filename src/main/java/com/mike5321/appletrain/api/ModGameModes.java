package com.mike5321.appletrain.api;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry of playable game modes.
 * Phase 2 registers all four canonical modes with accurate start times and player minimums so state storage,
 * synchronization, and commands work end-to-end; Phase 3 replaces/expands their full round-loop implementations.
 */
public final class ModGameModes {
    public static final Map<ResourceLocation, GameMode> GAME_MODES = new LinkedHashMap<>();

    public static final ResourceLocation MURDER_ID = AppleTrainMod.id("murder");
    public static final ResourceLocation DISCOVERY_ID = AppleTrainMod.id("discovery");
    public static final ResourceLocation LOOSE_ENDS_ID = AppleTrainMod.id("loose_ends");
    public static final ResourceLocation SECRET_MURDER_ID = AppleTrainMod.id("secret_murder");

    public static final GameMode MURDER = registerGameMode(MURDER_ID, new BaseGameMode(MURDER_ID, 10, 6));
    public static final GameMode DISCOVERY = registerGameMode(DISCOVERY_ID, new BaseGameMode(DISCOVERY_ID, 10, 1));
    public static final GameMode LOOSE_ENDS = registerGameMode(LOOSE_ENDS_ID, new BaseGameMode(LOOSE_ENDS_ID, 60, 2));
    public static final GameMode SECRET_MURDER = registerGameMode(SECRET_MURDER_ID, new BaseGameMode(SECRET_MURDER_ID, 10, 6));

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

    /**
     * Phase 2 baseline GameMode descriptor; full win-condition & role assignment loops arrive in Phase 3.
     */
    private static final class BaseGameMode extends GameMode {
        private BaseGameMode(ResourceLocation identifier, int defaultStartTime, int minPlayerCount) {
            super(identifier, defaultStartTime, minPlayerCount);
        }

        @Override
        public void tickServerGameLoop(ServerLevel serverLevel, GameState gameState) {
        }

        @Override
        public void initializeGame(ServerLevel serverLevel, GameState gameState, List<ServerPlayer> players) {
        }
    }
}
