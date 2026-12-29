package com.mike5321.appletrain.mixin.compat.sodium;

import com.mike5321.appletrain.client.state.ClientStateCache;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps scrolling scenery sections outside the camera frustum visible in Sodium's occlusion graph
 * while the train is in motion.
 */
@Mixin(value = OcclusionCuller.class, remap = false)
public class OcclusionCullerMixin {
    @Inject(method = "isWithinFrustum", at = @At("HEAD"), cancellable = true)
    private static void appletrain$keepSceneryVisibleInFrustum(
            Viewport viewport,
            RenderSection section,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (ClientStateCache.usesLegacyScrolling()) {
            cir.setReturnValue(true);
        }
    }
}
