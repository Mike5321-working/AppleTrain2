package com.mike5321.appletrain.mixin.client.scenery;

import com.mike5321.appletrain.registry.ModBlocks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Registers BARRIER_PANEL and LIGHT_BARRIER into ClientLevel.MARKER_PARTICLE_ITEMS so they
 * display barrier-style block marker particles when held in creative mode.
 */
@Mixin(ClientLevel.class)
public class ClientLevelMarkerMixin {
    @Shadow
    @Final
    @Mutable
    private static Set<Item> MARKER_PARTICLE_ITEMS;

    @Unique
    private static boolean appletrain$markersRegistered = false;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void appletrain$addCustomBlockMarkers(
            ClientPacketListener connection,
            ClientLevel.ClientLevelData clientLevelData,
            ResourceKey<Level> dimension,
            Holder<DimensionType> dimensionType,
            int viewDistance,
            int serverSimulationDistance,
            Supplier<ProfilerFiller> profiler,
            LevelRenderer levelRenderer,
            boolean isDebug,
            long biomeZoomSeed,
            CallbackInfo ci
    ) {
        if (!appletrain$markersRegistered) {
            Set<Item> updated = new HashSet<>(MARKER_PARTICLE_ITEMS);
            updated.add(ModBlocks.BARRIER_PANEL.get().asItem());
            updated.add(ModBlocks.LIGHT_BARRIER.get().asItem());
            MARKER_PARTICLE_ITEMS = updated;
            appletrain$markersRegistered = true;
        }
    }
}
