package com.mike5321.appletrain.api.event;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.NotNull;

/**
 * Lifecycle events posted on {@link NeoForge#EVENT_BUS} around round initialization and finalization.
 * Replaces Wathe's {@code GameEvents} Fabric callbacks.
 */
public abstract class GameLifecycleEvent extends Event {
    private final GameMode gameMode;

    protected GameLifecycleEvent(@NotNull GameMode gameMode) {
        this.gameMode = gameMode;
    }

    public @NotNull GameMode getGameMode() {
        return this.gameMode;
    }

    /**
     * Fired at the start of {@link com.mike5321.appletrain.game.GameFunctions#initializeGame}.
     */
    public static final class Start extends GameLifecycleEvent {
        public Start(@NotNull GameMode gameMode) {
            super(gameMode);
        }
    }

    /**
     * Fired at the start of {@link com.mike5321.appletrain.game.GameFunctions#finalizeGame}.
     */
    public static final class Stop extends GameLifecycleEvent {
        public Stop(@NotNull GameMode gameMode) {
            super(gameMode);
        }
    }

    /**
     * Fired after both base initialization and {@link GameMode#initializeGame} complete.
     */
    public static final class FinishInitialize extends GameLifecycleEvent {
        private final ServerLevel level;
        private final GameState gameState;

        public FinishInitialize(@NotNull ServerLevel level, @NotNull GameState gameState) {
            super(gameState.getGameMode());
            this.level = level;
            this.gameState = gameState;
        }

        public @NotNull ServerLevel getLevel() {
            return this.level;
        }

        public @NotNull GameState getGameState() {
            return this.gameState;
        }
    }

    /**
     * Fired after {@link com.mike5321.appletrain.game.GameFunctions#finalizeGame} completes.
     */
    public static final class FinishFinalize extends GameLifecycleEvent {
        private final ServerLevel level;
        private final GameState gameState;

        public FinishFinalize(@NotNull ServerLevel level, @NotNull GameState gameState) {
            super(gameState.getGameMode());
            this.level = level;
            this.gameState = gameState;
        }

        public @NotNull ServerLevel getLevel() {
            return this.level;
        }

        public @NotNull GameState getGameState() {
            return this.gameState;
        }
    }

    public static void fireStart(@NotNull GameMode gameMode) {
        NeoForge.EVENT_BUS.post(new Start(gameMode));
    }

    public static void fireStop(@NotNull GameMode gameMode) {
        NeoForge.EVENT_BUS.post(new Stop(gameMode));
    }

    public static void fireFinishInitialize(@NotNull ServerLevel level, @NotNull GameState gameState) {
        NeoForge.EVENT_BUS.post(new FinishInitialize(level, gameState));
    }

    public static void fireFinishFinalize(@NotNull ServerLevel level, @NotNull GameState gameState) {
        NeoForge.EVENT_BUS.post(new FinishFinalize(level, gameState));
    }
}
