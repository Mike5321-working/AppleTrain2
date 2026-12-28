package com.mike5321.appletrain.mixin.compat.sodium;

import com.mike5321.appletrain.compat.IrisHelper;
import com.mike5321.appletrain.compat.SodiumSceneryHelper;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Injects {@code ubo_SectionOffsets} into Sodium's {@code block_layer_opaque.vsh} vertex shader
 * when no Iris shader pack is active.
 */
@Mixin(value = ShaderLoader.class, remap = false)
public class ShaderLoaderMixin {
    @Inject(method = "getShaderSource", at = @At("RETURN"), cancellable = true)
    private static void appletrain$addVertexOffset(ResourceLocation name, CallbackInfoReturnable<String> cir) {
        if (IrisHelper.isIrisShaderPackInUse()) {
            return;
        }
        if (name != null && name.getPath().contains("block_layer_opaque.vsh")) {
            cir.setReturnValue(SodiumSceneryHelper.patchSodiumVertexShader(cir.getReturnValue()));
        }
    }
}
