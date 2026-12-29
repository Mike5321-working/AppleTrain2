package com.mike5321.appletrain.mixin.compat.sodium;

import com.mike5321.appletrain.client.state.ClientStateCache;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Disables Sodium occlusion culling and fog occlusion while the train is moving so wrapped scenery
 * chunks remain rendered across the full tile loop.
 */
@Mixin(value = RenderSectionManager.class, remap = false)
public class RenderSectionManagerMixin {
    @Shadow
    private float getRenderDistance() {
        throw new AssertionError();
    }

    @Inject(method = "shouldUseOcclusionCulling", at = @At("HEAD"), cancellable = true)
    private void appletrain$disableOcclusionCullingWhileMoving(
            Camera camera,
            boolean spectator,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (ClientStateCache.usesLegacyScrolling()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "getSearchDistance", at = @At("HEAD"), cancellable = true)
    private void appletrain$disableFogOcclusionWhileMoving(CallbackInfoReturnable<Float> cir) {
        if (ClientStateCache.usesLegacyScrolling()) {
            cir.setReturnValue(this.getRenderDistance());
        }
    }
}
