package com.mike5321.appletrain.mixin.compat.sodium;

import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps staged real-chunk scenery sections visible in Sodium's frustum and render-distance pass
 * while train scenery scrolling is active so they receive GPU vertex UBO translation into view.
 */
@Mixin(value = OcclusionCuller.class, remap = false)
public class OcclusionCullerMixin {
    @Inject(method = {"isWithinFrustum", "isWithinNearbySectionFrustum"}, at = @At("HEAD"), cancellable = true)
    private static void appletrain$keepStagedSceneryVisibleInFrustum(
            Viewport viewport,
            RenderSection section,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (SceneryClientManager.isScrollingActive()) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "isWithinRenderDistance", at = @At("HEAD"), cancellable = true)
    private static void appletrain$keepStagedSceneryWithinDistance(
            CameraTransform camera,
            RenderSection section,
            float maxDistance,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (SceneryClientManager.isScrollingActive()) {
            cir.setReturnValue(true);
        }
    }
}
