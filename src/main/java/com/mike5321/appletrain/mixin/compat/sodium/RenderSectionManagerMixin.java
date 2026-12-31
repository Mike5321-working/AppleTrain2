package com.mike5321.appletrain.mixin.compat.sodium;

import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Disables Sodium unshifted occlusion culling and fog-distance section clipping while staged
 * scenery chunks are actively scrolling via GPU {@code ubo_SectionOffsets}.
 */
@Mixin(value = RenderSectionManager.class, remap = false)
public class RenderSectionManagerMixin {
    @Shadow
    private float getRenderDistance() {
        throw new AssertionError();
    }

    @Inject(method = "shouldUseOcclusionCulling", at = @At("HEAD"), cancellable = true)
    private void appletrain$disableOcclusionCullingWhileScrolling(
            Camera camera,
            boolean spectator,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (SceneryClientManager.isScrollingActive()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "getSearchDistance", at = @At("HEAD"), cancellable = true)
    private void appletrain$disableFogOcclusionWhileScrolling(CallbackInfoReturnable<Float> cir) {
        if (SceneryClientManager.isScrollingActive()) {
            cir.setReturnValue(Math.max(this.getRenderDistance(), 48.0f * 16.0f));
        }
    }
}
