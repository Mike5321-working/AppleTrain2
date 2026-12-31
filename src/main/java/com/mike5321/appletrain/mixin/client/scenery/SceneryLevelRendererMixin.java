package com.mike5321.appletrain.mixin.client.scenery;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.window.WindowClient;
import com.mike5321.appletrain.compat.SodiumSceneryHelper;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep the original Harpy map's storage strips out of view. Leave vanilla drawing and culling intact. */
@Mixin(LevelRenderer.class)
public abstract class SceneryLevelRendererMixin {
    @ModifyExpressionValue(method = "renderSectionLayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$CompiledSection;isEmpty(Lnet/minecraft/client/renderer/RenderType;)Z"))
    private boolean appletrain$hideStorage(boolean empty, @Local SectionRenderDispatcher.RenderSection section,
                                           @Local(argsOnly = true, ordinal = 2) double cameraZ) {
        var origin = section.getOrigin();
        return empty || WindowClient.hideLegacyBands()
                && SodiumSceneryHelper.hidden(origin.getY(), origin.getZ(), SectionPos.posToSectionCoord(cameraZ));
    }
}
