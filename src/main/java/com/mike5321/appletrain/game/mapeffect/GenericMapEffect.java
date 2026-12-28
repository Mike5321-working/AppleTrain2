package com.mike5321.appletrain.game.mapeffect;

import com.mike5321.appletrain.api.MapEffect;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public class GenericMapEffect extends MapEffect {
    public GenericMapEffect(ResourceLocation identifier) {
        super(identifier);
    }

    @Override
    public void initializeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players) {
    }

    @Override
    public void finalizeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players) {
    }
}
