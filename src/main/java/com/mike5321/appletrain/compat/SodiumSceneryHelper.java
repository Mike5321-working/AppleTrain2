package com.mike5321.appletrain.compat;

import net.minecraft.core.SectionPos;

import java.nio.ByteBuffer;

/**
 * Pure math & shader transformation helpers for Sodium/Iris infinite train scenery scrolling.
 * Separated from Mixin classes so the UBO offset math and GLSL edits can be unit/GameTest-verified
 * without requiring OpenGL or Sodium at test runtime.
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
    public static final int TILE_WIDTH = 15 * CHUNK_SIZE;
    public static final int HEIGHT = 116;
    public static final int TILE_LENGTH = 32 * CHUNK_SIZE;
    public static final int TILE_SIZE = TILE_LENGTH * 3;
    public static final float SPEED_DIVISOR = 73.8f;

    private SodiumSceneryHelper() {
    }

    /**
     * Computes the per-section {@code (dx, dy, dz)} translation offset to write into
     * {@code ubo_SectionOffsets} for a Sodium render section.
     *
     * <p>Train sections ({@code sectionY >= 4} within {@code -7 <= zSection <= 7}) receive
     * {@code (0, 0, 0)}, while scenery bands scroll continuously along X and are lifted by
     * {@value #HEIGHT} blocks to match the vanilla {@code SceneryLevelRendererMixin}.
     */
    public static void writeSectionOffset(
            ByteBuffer buffer,
            int sectionIndex,
            int blockX,
            int blockY,
            int blockZ,
            int cameraIntZ,
            float cameraFracX,
            float cameraFracY,
            float cameraFracZ,
            boolean trainMoving,
            float trainSpeed,
            float time
    ) {
        int byteOffset = sectionIndex * SECTION_STRIDE_BYTES;
        if (!trainMoving) {
            buffer.putFloat(byteOffset, 0f);
            buffer.putFloat(byteOffset + 4, 0f);
            buffer.putFloat(byteOffset + 8, 0f);
            buffer.putFloat(byteOffset + 12, 0f);
            return;
        }

        boolean trainSection = SectionPos.blockToSectionCoord(blockY) >= 4;
        float v1 = (float) ((double) blockX - cameraFracX);
        float v2 = (float) ((double) blockY - cameraFracY);
        float v3 = (float) ((double) blockZ - cameraFracZ);
        int zSection = blockZ / CHUNK_SIZE - SectionPos.blockToSectionCoord(cameraIntZ);

        float finalX = v1;
        float finalY = v2;
        float finalZ = v3;
        float scrollDelta = (time / SPEED_DIVISOR) * trainSpeed;

        if (zSection <= -8) {
            finalX = ((v1 - TILE_LENGTH + scrollDelta) % TILE_SIZE - TILE_SIZE / 2f);
            finalY = v2 + HEIGHT;
            finalZ = v3 + TILE_WIDTH;
        } else if (zSection >= 8) {
            finalX = ((v1 + TILE_LENGTH + scrollDelta) % TILE_SIZE - TILE_SIZE / 2f);
            finalY = v2 + HEIGHT;
            finalZ = v3 - TILE_WIDTH;
        } else if (!trainSection) {
            finalX = ((v1 + scrollDelta) % TILE_SIZE - TILE_SIZE / 2f);
            finalY = v2 + HEIGHT;
            finalZ = v3;
        }

        float deltaX = (blockX - finalX) - cameraFracX;
        float deltaY = (blockY - finalY) - cameraFracY;
        float deltaZ = (blockZ - finalZ) - cameraFracZ;

        buffer.putFloat(byteOffset, -deltaX);
        buffer.putFloat(byteOffset + 4, -deltaY);
        buffer.putFloat(byteOffset + 8, -deltaZ);
        buffer.putFloat(byteOffset + 12, 0f);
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
