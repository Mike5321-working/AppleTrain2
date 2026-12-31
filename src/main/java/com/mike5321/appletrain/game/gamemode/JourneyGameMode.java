package com.mike5321.appletrain.game.gamemode;

import com.mike5321.appletrain.api.GameMode;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import java.util.List;

public final class JourneyGameMode extends GameMode {
    public JourneyGameMode(ResourceLocation id) { super(id, 10, 6); }

    @Override public void initializeGame(ServerLevel level, GameState state, List<ServerPlayer> players) {
        level.getData(ModAttachments.JOURNEY).begin(level, state, players);
    }

    @Override public void tickServerGameLoop(ServerLevel level, GameState state) {
        level.getData(ModAttachments.JOURNEY).tick(level);
    }

    @Override public void finalizeGame(ServerLevel level, GameState state) {
        level.getData(ModAttachments.JOURNEY).finish(level);
    }
}
