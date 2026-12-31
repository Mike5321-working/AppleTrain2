package com.mike5321.appletrain.mixin.compat.sodium;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import com.mike5321.appletrain.compat.SodiumSceneryHelper;
import com.mike5321.appletrain.compat.SodiumShaderInterface;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferUsage;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.iterator.ByteIterator;
import net.minecraft.core.SectionPos;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

/**
 * Populates and binds a persistent per-renderer {@code ubo_SectionOffsets} GPU uniform buffer
 * during Sodium 0.8.x's chunk rendering loop so staged real-chunk scenery scrolls seamlessly
 * outside the train windows across both Sodium and Iris shaders without per-draw GL buffer churn.
 */
@Mixin(value = DefaultChunkRenderer.class, remap = false)
public abstract class DefaultChunkRendererMixin {
    @Unique
    private static final int APPLETRAIN_UBO_BYTES = RenderRegion.REGION_SIZE * SodiumSceneryHelper.SECTION_STRIDE_BYTES;

    @Unique
    private ByteBuffer appletrain$offsetBuffer;

    @Unique
    private GlMutableBuffer appletrain$glBuffer;

    @Unique
    private boolean appletrain$uboContainsNonZeroOffsets;

    @Unique
    private ByteBuffer appletrain$ensureOffsetBuffer() {
        if (this.appletrain$offsetBuffer == null) {
            this.appletrain$offsetBuffer = MemoryUtil.memCalloc(APPLETRAIN_UBO_BYTES);
        }
        return this.appletrain$offsetBuffer;
    }

    @Unique
    private GlMutableBuffer appletrain$ensureGlBuffer(CommandList commandList, ByteBuffer zeroedBuffer) {
        if (this.appletrain$glBuffer == null) {
            this.appletrain$glBuffer = commandList.createMutableBuffer();
            MemoryUtil.memSet(MemoryUtil.memAddress(zeroedBuffer), 0, zeroedBuffer.capacity());
            commandList.uploadData(this.appletrain$glBuffer, zeroedBuffer, GlBufferUsage.DYNAMIC_DRAW);
            this.appletrain$uboContainsNonZeroOffsets = false;
        }
        return this.appletrain$glBuffer;
    }

    @ModifyExpressionValue(
            method = "render",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumOptions$PerformanceSettings;useBlockFaceCulling:Z"
            )
    )
    private boolean appletrain$disableUnshiftedFaceCullingWhileScrolling(boolean original) {
        return !SceneryClientManager.isScrollingActive() && original;
    }

    @ModifyExpressionValue(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;"
            )
    )
    private MultiDrawBatch appletrain$invalidateCachedBatchWhileScrolling(MultiDrawBatch batch) {
        if (SceneryClientManager.isScrollingActive()) {
            batch.clear();
        }
        return batch;
    }

    @Inject(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer;executeDrawBatch(Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Lnet/caffeinemc/mods/sodium/client/gl/tessellation/GlTessellation;Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;)V"
            )
    )
    private void appletrain$bindSectionOffsetsBeforeDraw(
            ChunkRenderMatrices matrices,
            CommandList commandList,
            ChunkRenderListIterable renderLists,
            TerrainRenderPass renderPass,
            CameraTransform camera,
            boolean indexedRenderingEnabled,
            CallbackInfo ci,
            @Local(ordinal = 0) ChunkShaderInterface shader,
            @Local(ordinal = 0) ChunkRenderList renderList,
            @Local(ordinal = 0) RenderRegion region
    ) {
        ByteBuffer buffer = appletrain$ensureOffsetBuffer();
        GlMutableBuffer glBuf = appletrain$ensureGlBuffer(commandList, buffer);

        SceneryScrollMath.FrameContext ctx = SceneryClientManager.currentFrame();
        if (SceneryClientManager.isScrollingActive() && ctx != null) {
            MemoryUtil.memSet(MemoryUtil.memAddress(buffer), 0, buffer.capacity());
            ByteIterator iterator = renderList.sectionsWithGeometryIterator(renderPass.isTranslucent());
            if (iterator != null) {
                int regionOriginX = region.getOriginX();
                int regionOriginY = region.getOriginY();
                int regionOriginZ = region.getOriginZ();
                int cameraSectionZ = SectionPos.blockToSectionCoord(camera.intZ);
                while (iterator.hasNext()) {
                    int sectionIndex = iterator.nextByteAsInt();
                    if (sectionIndex < 0 || sectionIndex >= RenderRegion.REGION_SIZE) {
                        continue;
                    }
                    int blockX = regionOriginX + LocalSectionIndex.unpackX(sectionIndex) * SodiumSceneryHelper.CHUNK_SIZE;
                    int blockY = regionOriginY + LocalSectionIndex.unpackY(sectionIndex) * SodiumSceneryHelper.CHUNK_SIZE;
                    int blockZ = regionOriginZ + LocalSectionIndex.unpackZ(sectionIndex) * SodiumSceneryHelper.CHUNK_SIZE;

                    SodiumSceneryHelper.writeStagedSectionOffset(
                            buffer, sectionIndex, ctx, blockX, blockY, blockZ, cameraSectionZ
                    );
                }
            }
            commandList.uploadData(glBuf, buffer, GlBufferUsage.STREAM_DRAW);
            this.appletrain$uboContainsNonZeroOffsets = true;
        } else if (this.appletrain$uboContainsNonZeroOffsets) {
            MemoryUtil.memSet(MemoryUtil.memAddress(buffer), 0, buffer.capacity());
            commandList.uploadData(glBuf, buffer, GlBufferUsage.DYNAMIC_DRAW);
            this.appletrain$uboContainsNonZeroOffsets = false;
        }

        if (shader instanceof SodiumShaderInterface shaderInterface) {
            shaderInterface.appletrain$setSectionOffsets(glBuf);
        }
    }

    @Inject(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer;executeDrawBatch(Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Lnet/caffeinemc/mods/sodium/client/gl/tessellation/GlTessellation;Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;)V",
                    shift = At.Shift.AFTER
            )
    )
    private void appletrain$invalidateBatchAfterScrollingDraw(
            ChunkRenderMatrices matrices,
            CommandList commandList,
            ChunkRenderListIterable renderLists,
            TerrainRenderPass renderPass,
            CameraTransform camera,
            boolean indexedRenderingEnabled,
            CallbackInfo ci,
            @Local(ordinal = 0) MultiDrawBatch batch
    ) {
        if (SceneryClientManager.isScrollingActive()) {
            batch.clear();
        }
    }

    @Inject(method = "delete", at = @At("HEAD"))
    private void appletrain$cleanupResources(CommandList commandList, CallbackInfo ci) {
        if (this.appletrain$glBuffer != null) {
            commandList.deleteBuffer(this.appletrain$glBuffer);
            this.appletrain$glBuffer = null;
            this.appletrain$uboContainsNonZeroOffsets = false;
        }
        if (this.appletrain$offsetBuffer != null) {
            MemoryUtil.memFree(this.appletrain$offsetBuffer);
            this.appletrain$offsetBuffer = null;
        }
    }
}
