package com.mike5321.appletrain.mixin.compat.sodium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps scrolling scenery sections outside the camera frustum visible in Sodium's occlusion graph
 * while the train is in motion.
 */
@Mixin(value = OcclusionCuller.class, remap = false)
public class OcclusionCullerMixin {
    @WrapOperation(
            method = "isWithinFrustum",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;isBoxVisible(IIIFFF)Z"
            )
    )
    private static boolean appletrain$keepSceneryVisibleInFrustum(
            Viewport viewport,
            int cx,
            int cy,
            int cz,
            float sx,
            float sy,
            float sz,
            Operation<Boolean> original
    ) {
        return original.call(viewport, cx, cy, cz, sx, sy, sz) || ClientStateCache.usesLegacyScrolling();
    }
}
