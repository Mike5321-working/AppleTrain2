package com.mike5321.appletrain.game.mapeffect;

import com.mike5321.appletrain.api.MapEffect;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.TrainState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public class HarpyExpressLobbyMapEffect extends MapEffect {
    public HarpyExpressLobbyMapEffect(ResourceLocation identifier) {
        super(identifier);
    }

    @Override
    public void initializeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players) {
        TrainState trainState = serverLevel.getData(ModAttachments.TRAIN_STATE);
        trainState.setSnow(false);
        trainState.setFog(true);
        trainState.setHud(true);
        trainState.setSpeed(0);
        trainState.setTime(0);
    }

    @Override
    public void finalizeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players) {
    }
}
