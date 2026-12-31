package com.mike5321.appletrain.compat;

import net.minecraft.core.SectionPos;


/** Visibility mask and shader hooks for old Harpy maps. */
public final class SodiumSceneryHelper {
    public static final String UBO_BLOCK_NAME = "ubo_SectionOffsets";
    public static final int UBO_BINDING_INDEX = 1;
    public static final int SECTION_STRIDE_BYTES = 16; // std140 vec4 per section

    public static final String GLSL_STRUCT_DECL = "struct AppleTrainSectionOffset { vec4 pos; };";
    public static final String GLSL_UBO_DECL = "layout(std140) uniform ubo_SectionOffsets { AppleTrainSectionOffset u_AppleTrainOffsets[256]; };";
    public static final String GLSL_SODIUM_OFFSET_STMT = "    _vert_position += u_AppleTrainOffsets[_draw_id].pos.xyz;";
    public static final String GLSL_IRIS_OFFSET_STMT = "_vert_position = _vert_position + u_AppleTrainOffsets[_draw_id].pos.xyz;";

    public static final int CHUNK_SIZE = 16;
    private SodiumSceneryHelper() {}

    /** Old Harpy maps store backdrop copies below the train and in two remote strips. */
    public static boolean hidden(int blockY, int blockZ, int cameraSectionZ) {
        return blockY < 64 || Math.abs(SectionPos.blockToSectionCoord(blockZ) - cameraSectionZ) >= 8;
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
