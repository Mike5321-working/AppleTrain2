package com.mike5321.appletrain.mixin.compat.sodium;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.compat.SodiumSceneryHelper;
import com.mike5321.appletrain.compat.SodiumShaderInterface;
import com.mike5321.appletrain.state.world.TrainState;
import com.mike5321.appletrain.client.window.WindowClient;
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
import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

/**
 * Populates and binds the per-region {@code ubo_SectionOffsets} GPU uniform buffer during Sodium
 * 0.8.x's chunk rendering loop so outside scenery chunks scroll seamlessly while train sections
 * stay anchored.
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
    private ByteBuffer appletrain$ensureOffsetBuffer() {
        if (this.appletrain$offsetBuffer == null) {
            this.appletrain$offsetBuffer = MemoryUtil.memCalloc(APPLETRAIN_UBO_BYTES);
        }
        return this.appletrain$offsetBuffer;
    }

    @ModifyExpressionValue(
            method = "render",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumOptions$PerformanceSettings;useBlockFaceCulling:Z"
            )
    )
    private boolean appletrain$disableBlockFaceCullingWhileMoving(boolean original) {
        return !ClientStateCache.usesLegacyScrolling() && original;
    }

    @ModifyExpressionValue(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;"
            )
    )
    private MultiDrawBatch appletrain$invalidateCachedBatchWhileMoving(MultiDrawBatch batch) {
        if (ClientStateCache.usesLegacyScrolling()) {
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
        MemoryUtil.memSet(MemoryUtil.memAddress(buffer), 0, buffer.capacity());

        TrainState trainState = ClientStateCache.getTrainState();
        boolean procedural = WindowClient.live();
        if (trainState != null && (procedural || trainState.legacyScrolling())) {
            float trainSpeed = trainState.getSpeed();
            Minecraft minecraft = Minecraft.getInstance();
            float partialTick = minecraft != null ? minecraft.getTimer().getGameTimeDeltaPartialTick(true) : 0f;
            float time = trainState.getTime() + partialTick;

            ByteIterator iterator = renderList.sectionsWithGeometryIterator(renderPass.isTranslucent());
            if (iterator != null) {
                int regionOriginX = region.getOriginX();
                int regionOriginY = region.getOriginY();
                int regionOriginZ = region.getOriginZ();
                while (iterator.hasNext()) {
                    int sectionIndex = iterator.nextByteAsInt();
                    if (sectionIndex < 0 || sectionIndex >= RenderRegion.REGION_SIZE) {
                        continue;
                    }
                    int blockX = regionOriginX + LocalSectionIndex.unpackX(sectionIndex) * SodiumSceneryHelper.CHUNK_SIZE;
                    int blockY = regionOriginY + LocalSectionIndex.unpackY(sectionIndex) * SodiumSceneryHelper.CHUNK_SIZE;
                    int blockZ = regionOriginZ + LocalSectionIndex.unpackZ(sectionIndex) * SodiumSceneryHelper.CHUNK_SIZE;

                    if (procedural) {
                        int dz = blockZ / 16 - net.minecraft.core.SectionPos.blockToSectionCoord(camera.intZ);
                        // Leave coach offsets at zero and move only the legacy scenery strips out of view.
                        if (blockY < 64 || Math.abs(dz) >= 8) {
                            buffer.putFloat(sectionIndex * SodiumSceneryHelper.SECTION_STRIDE_BYTES + 4, -8192f);
                        }
                        continue;
                    }
                    SodiumSceneryHelper.writeSectionOffset(
                            buffer,
                            sectionIndex,
                            blockX,
                            blockY,
                            blockZ,
                            camera.intZ,
                            camera.fracX,
                            camera.fracY,
                            camera.fracZ,
                            true,
                            trainSpeed,
                            time
                    );
                }
            }
        }

        if (this.appletrain$glBuffer != null) {
            commandList.deleteBuffer(this.appletrain$glBuffer);
            this.appletrain$glBuffer = null;
        }
        this.appletrain$glBuffer = commandList.createMutableBuffer();
        commandList.uploadData(this.appletrain$glBuffer, buffer, GlBufferUsage.STREAM_DRAW);

        if (shader instanceof SodiumShaderInterface shaderInterface) {
            shaderInterface.appletrain$setSectionOffsets(this.appletrain$glBuffer);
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
    private void appletrain$releaseSectionOffsetsAfterDraw(
            ChunkRenderMatrices matrices,
            CommandList commandList,
            ChunkRenderListIterable renderLists,
            TerrainRenderPass renderPass,
            CameraTransform camera,
            boolean indexedRenderingEnabled,
            CallbackInfo ci,
            @Local(ordinal = 0) MultiDrawBatch batch
    ) {
        if (this.appletrain$glBuffer != null) {
            commandList.deleteBuffer(this.appletrain$glBuffer);
            this.appletrain$glBuffer = null;
        }
        if (ClientStateCache.usesLegacyScrolling()) {
            batch.clear();
        }
    }

    @Inject(method = "delete", at = @At("HEAD"))
    private void appletrain$cleanupResources(CommandList commandList, CallbackInfo ci) {
        if (this.appletrain$glBuffer != null) {
            commandList.deleteBuffer(this.appletrain$glBuffer);
            this.appletrain$glBuffer = null;
        }
        if (this.appletrain$offsetBuffer != null) {
            MemoryUtil.memFree(this.appletrain$offsetBuffer);
            this.appletrain$offsetBuffer = null;
        }
    }
}
