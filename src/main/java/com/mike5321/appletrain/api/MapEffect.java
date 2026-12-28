package com.mike5321.appletrain.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Base abstraction for map atmosphere/environment presets (Harpy Express Night/Day/Sundown/Lobby, Generic).
 */
public abstract class MapEffect {
    public final ResourceLocation identifier;

    public MapEffect(ResourceLocation identifier) {
        this.identifier = identifier;
    }

    public abstract void initializeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players);

    public abstract void finalizeMapEffects(ServerLevel serverLevel, List<ServerPlayer> players);
}
