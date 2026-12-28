package com.mike5321.appletrain.mixin.compat.sodium;

import com.mike5321.appletrain.compat.IrisHelper;
import com.mike5321.appletrain.compat.SodiumSceneryHelper;
import com.mike5321.appletrain.compat.SodiumShaderInterface;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformBlock;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderOptions;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.DefaultShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ShaderBindingContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Binds {@code ubo_SectionOffsets} on Sodium's default terrain shader interface when Iris shaders
 * are not active.
 */
@Mixin(value = DefaultShaderInterface.class, remap = false)
public class DefaultShaderInterfaceMixin implements SodiumShaderInterface {
    @Unique
    private GlUniformBlock appletrain$uniformOffsets;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void appletrain$bindUniformBlock(
            ShaderBindingContext context,
            ChunkShaderOptions options,
            CallbackInfo ci
    ) {
        if (IrisHelper.isIrisShaderPackInUse()) {
            return;
        }
        this.appletrain$uniformOffsets = context.bindUniformBlockOptional(
                SodiumSceneryHelper.UBO_BLOCK_NAME,
                SodiumSceneryHelper.UBO_BINDING_INDEX
        );
    }

    @Override
    public void appletrain$setSectionOffsets(GlMutableBuffer buffer) {
        if (this.appletrain$uniformOffsets != null && buffer != null) {
            this.appletrain$uniformOffsets.bindBuffer(buffer);
        }
    }
}
