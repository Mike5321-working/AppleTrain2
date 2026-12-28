package com.mike5321.appletrain.game.mapeffect;

import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.TrainState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public class HarpyExpressNightTrainMapEffect extends HarpyExpressTrainMapEffect {
    public HarpyExpressNightTrainMapEffect(ResourceLocation identifier) {
        super(identifier);
    }

    @Override
    public void initializeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players) {
        super.initializeMapEffects(serverLevel, players);
        serverLevel.getData(ModAttachments.TRAIN_STATE).setTimeOfDay(TrainState.TimeOfDay.NIGHT);
    }
}
