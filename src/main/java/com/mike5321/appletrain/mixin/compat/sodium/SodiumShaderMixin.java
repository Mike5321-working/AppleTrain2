package com.mike5321.appletrain.mixin.compat.sodium;

import com.google.common.collect.ImmutableSet;
import com.mike5321.appletrain.compat.SodiumSceneryHelper;
import com.mike5321.appletrain.compat.SodiumShaderInterface;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformBlock;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ShaderBindingContext;
import net.irisshaders.iris.gl.blending.BlendModeOverride;
import net.irisshaders.iris.gl.blending.BufferBlendOverride;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.programs.SodiumPrograms;
import net.irisshaders.iris.pipeline.programs.SodiumShader;
import net.irisshaders.iris.uniforms.custom.CustomUniforms;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.function.Supplier;

/**
 * Binds {@code ubo_SectionOffsets} on Iris's {@code SodiumShader} terrain programs when both
 * Sodium and Iris are loaded.
 */
@Mixin(value = SodiumShader.class, remap = false)
public class SodiumShaderMixin implements SodiumShaderInterface {
    @Unique
    private GlUniformBlock appletrain$uniformOffsets;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void appletrain$bindUniformBlock(
            IrisRenderingPipeline pipeline,
            SodiumPrograms.Pass pass,
            ShaderBindingContext context,
            int handle,
            BlendModeOverride blendModeOverride,
            List<BufferBlendOverride> bufferBlendOverrides,
            CustomUniforms customUniforms,
            Supplier<ImmutableSet<Integer>> flipState,
            float alphaTest,
            boolean containsTessellation,
            CallbackInfo ci
    ) {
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
