package com.mike5321.appletrain.compat;

import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;

/**
 * Duck interface implemented by Sodium's {@code DefaultShaderInterface} and Iris's {@code SodiumShader}
 * to bind the per-region {@code ubo_SectionOffsets} uniform buffer prior to draw execution.
 */
public interface SodiumShaderInterface {
    void appletrain$setSectionOffsets(GlMutableBuffer buffer);
}
