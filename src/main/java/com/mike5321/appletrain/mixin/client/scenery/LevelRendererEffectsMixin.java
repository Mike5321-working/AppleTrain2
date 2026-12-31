package com.mike5321.appletrain.mixin.client.scenery;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererEffectsMixin {
    @ModifyExpressionValue(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;getTeamColor()I"
            )
    )
    private int appletrain$overrideInstinctOutlineColor(int original, @Local Entity entity) {
        int highlight = ClientStateCache.getInstinctHighlight(entity);
        return highlight == -1 ? original : highlight;
    }
}
