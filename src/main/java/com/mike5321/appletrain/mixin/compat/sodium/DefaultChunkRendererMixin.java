package com.mike5321.appletrain.mixin.compat.sodium;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.compat.SodiumSceneryHelper;
import com.mike5321.appletrain.compat.SodiumShaderInterface;
import com.mike5321.appletrain.state.world.TrainState;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferUsage;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

/**
 * Populates and binds the per-region {@code ubo_SectionOffsets} GPU uniform buffer during Sodium's
 * chunk rendering loop so outside scenery chunks scroll seamlessly while train sections stay anchored.
 */
@Mixin(value = DefaultChunkRenderer.class, remap = false)
public abstract class DefaultChunkRendererMixin {
    @Unique
    private static final int APPLETRAIN_UBO_BYTES = RenderRegion.REGION_SIZE * SodiumSceneryHelper.SECTION_STRIDE_BYTES;

    @Unique
    private static ByteBuffer appletrain$offsetBuffer;

    @Unique
    private GlMutableBuffer appletrain$glBuffer;

    @Unique
    private static ByteBuffer appletrain$ensureOffsetBuffer() {
        if (appletrain$offsetBuffer == null) {
            appletrain$offsetBuffer = MemoryUtil.memCalloc(APPLETRAIN_UBO_BYTES);
        }
        return appletrain$offsetBuffer;
    }

    @ModifyExpressionValue(
            method = "render",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumGameOptions$PerformanceSettings;useBlockFaceCulling:Z"
            )
    )
    private boolean appletrain$disableBlockFaceCullingWhileMoving(boolean original) {
        return !ClientStateCache.usesLegacyScrolling() && original;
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
            CallbackInfo ci,
            @Local(ordinal = 0) ChunkShaderInterface shader
    ) {
        if (this.appletrain$glBuffer != null) {
            commandList.deleteBuffer(this.appletrain$glBuffer);
            this.appletrain$glBuffer = null;
        }
        ByteBuffer buffer = appletrain$ensureOffsetBuffer();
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
            CallbackInfo ci
    ) {
        if (this.appletrain$glBuffer != null) {
            commandList.deleteBuffer(this.appletrain$glBuffer);
            this.appletrain$glBuffer = null;
        }
    }

    @Inject(method = "fillCommandBuffer", at = @At("HEAD"))
    private static void appletrain$clearRegionOffsetBuffer(
            MultiDrawBatch batch,
            RenderRegion region,
            SectionRenderDataStorage renderDataStorage,
            ChunkRenderList renderList,
            CameraTransform camera,
            TerrainRenderPass pass,
            boolean useBlockFaceCulling,
            CallbackInfo ci
    ) {
        ByteBuffer buffer = appletrain$ensureOffsetBuffer();
        MemoryUtil.memSet(MemoryUtil.memAddress(buffer), 0, buffer.capacity());
    }

    @Inject(
            method = "fillCommandBuffer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/data/SectionRenderDataUnsafe;getSliceMask(J)I"
            )
    )
    private static void appletrain$computeSectionOffset(
            MultiDrawBatch batch,
            RenderRegion region,
            SectionRenderDataStorage renderDataStorage,
            ChunkRenderList renderList,
            CameraTransform camera,
            TerrainRenderPass pass,
            boolean useBlockFaceCulling,
            CallbackInfo ci,
            @Local(name = "sectionIndex") int sectionIndex
    ) {
        if (sectionIndex < 0 || sectionIndex >= RenderRegion.REGION_SIZE) {
            return;
        }

        ByteBuffer buffer = appletrain$ensureOffsetBuffer();
        TrainState trainState = ClientStateCache.getTrainState();
        boolean trainMoving = trainState != null && trainState.legacyScrolling();
        float trainSpeed = trainMoving ? trainState.getSpeed() : 0f;
        float time = 0f;
        if (trainMoving) {
            Minecraft minecraft = Minecraft.getInstance();
            float partialTick = minecraft != null ? minecraft.getTimer().getGameTimeDeltaPartialTick(true) : 0f;
            time = trainState.getTime() + partialTick;
        }

        int blockX = region.getOriginX() + LocalSectionIndex.unpackX(sectionIndex) * SodiumSceneryHelper.CHUNK_SIZE;
        int blockY = region.getOriginY() + LocalSectionIndex.unpackY(sectionIndex) * SodiumSceneryHelper.CHUNK_SIZE;
        int blockZ = region.getOriginZ() + LocalSectionIndex.unpackZ(sectionIndex) * SodiumSceneryHelper.CHUNK_SIZE;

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
                trainMoving,
                trainSpeed,
                time
        );
    }

    @Inject(method = "delete", at = @At("HEAD"))
    private void appletrain$cleanupResources(CommandList commandList, CallbackInfo ci) {
        if (this.appletrain$glBuffer != null) {
            commandList.deleteBuffer(this.appletrain$glBuffer);
            this.appletrain$glBuffer = null;
        }
        if (appletrain$offsetBuffer != null) {
            MemoryUtil.memFree(appletrain$offsetBuffer);
            appletrain$offsetBuffer = null;
        }
    }
}
