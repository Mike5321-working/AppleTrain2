package com.mike5321.appletrain.compat;

import com.mike5321.appletrain.scenery.SceneryScrollMath;
import net.minecraft.core.SectionPos;

import java.nio.ByteBuffer;

/**
 * Pure math &amp; GLSL vertex-shader UBO transformation helpers for Sodium 0.8.x and Iris 1.8.x
 * real-chunk train scenery scrolling.
 */
public final class SodiumSceneryHelper {
    public static final String UBO_BLOCK_NAME = "ubo_SectionOffsets";
    public static final int UBO_BINDING_INDEX = 1;
    public static final int SECTION_STRIDE_BYTES = 16; // std140 vec4 per section

    public static final String GLSL_STRUCT_DECL = "struct AppleTrainSectionOffset { vec4 pos; };";
    public static final String GLSL_UBO_DECL = "layout(std140) uniform ubo_SectionOffsets { AppleTrainSectionOffset u_AppleTrainOffsets[256]; };";
    public static final String GLSL_SODIUM_OFFSET_STMT = "    _vert_position += u_AppleTrainOffsets[_draw_id].pos.xyz;";
    public static final String GLSL_IRIS_OFFSET_STMT = "_vert_position = _vert_position + u_AppleTrainOffsets[_draw_id].pos.xyz;";

    public static final int CHUNK_SIZE = 16;

    private SodiumSceneryHelper() {
    }

    /** Old Harpy Express maps store legacy backdrop copies below Y=64 and in two remote Z strips. */
    public static boolean hidden(int blockY, int blockZ, int cameraSectionZ) {
        return blockY < 64 || Math.abs(SectionPos.blockToSectionCoord(blockZ) - cameraSectionZ) >= 8;
    }

    /**
     * Writes the exact per-section {@code (dx, dy, dz)} translation offset into {@code ubo_SectionOffsets}
     * for a Sodium {@code RenderSection} at block origin {@code (blockX, blockY, blockZ)}.
     */
    public static void writeStagedSectionOffset(
            ByteBuffer buffer,
            int sectionIndex,
            SceneryScrollMath.FrameContext ctx,
            int blockX,
            int blockY,
            int blockZ,
            int cameraSectionZ
    ) {
        int byteOffset = sectionIndex * SECTION_STRIDE_BYTES;
        SceneryScrollMath.SectionShift shift = SceneryScrollMath.computeSectionShift(
                ctx, blockX, blockY, blockZ, cameraSectionZ
        );
        if (!shift.visible()) {
            buffer.putFloat(byteOffset, 0.0f);
            buffer.putFloat(byteOffset + 4, SceneryScrollMath.HIDDEN_OFFSET_Y);
            buffer.putFloat(byteOffset + 8, 0.0f);
            buffer.putFloat(byteOffset + 12, 0.0f);
            return;
        }
        buffer.putFloat(byteOffset, (float) shift.deltaX());
        buffer.putFloat(byteOffset + 4, (float) shift.deltaY());
        buffer.putFloat(byteOffset + 8, (float) shift.deltaZ());
        buffer.putFloat(byteOffset + 12, 0.0f);
    }

    /**
     * Patches Sodium's {@code block_layer_opaque.vsh} source to declare {@code ubo_SectionOffsets}
     * and add each section's offset to {@code _vert_position}.
     */
    public static String patchSodiumVertexShader(String shaderSource) {
        if (shaderSource == null || shaderSource.contains(UBO_BLOCK_NAME)) {
            return shaderSource;
        }
        return new com.mike5321.appletrain.util.ShaderEditor(shaderSource)
                .addUniform(GLSL_STRUCT_DECL)
                .addUniform(GLSL_UBO_DECL)
                .addBefore("_vert_position", GLSL_SODIUM_OFFSET_STMT)
                .build();
    }
}
