package com.mike5321.appletrain.mixin.client.scenery;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Expands the client renderer's effective view-area radius to accommodate staged scenery bands
 * without mutating {@code options.renderDistance} (preventing IntegratedServer from generating
 * thousands of extra vanilla chunks and avoiding repeated {@code LevelRenderer.allChanged()}
 * shader/pipeline rebuilds across consecutive scenery generations).
 */
@Mixin(Options.class)
public class OptionsSceneryMixin {
    @ModifyReturnValue(method = "getEffectiveRenderDistance", at = @At("RETURN"))
    private int appletrain$expandClientEffectiveViewRadiusForScenery(int original) {
        if (SceneryClientManager.isViewCapacityPrimed()) {
            return Math.max(original, SceneryClientManager.MIN_SCENERY_RENDER_DISTANCE);
        }
        return original;
    }
}
