package com.mike5321.appletrain.mixin.client.scenery;

import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.state.world.TrainState;
import com.mike5321.appletrain.client.window.WindowClient;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.vertex.VertexBuffer;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla renderer infinite train scenery scrolling.
 * Disabled automatically by {@code ModMixinPlugin} when Sodium is loaded in Phase 6.
 */
@Mixin(LevelRenderer.class)
public abstract class SceneryLevelRendererMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private int ticks;

    @Shadow
    public abstract Frustum getFrustum();

    @Inject(
            method = "renderSectionLayer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ShaderInstance;apply()V",
                    shift = At.Shift.AFTER
            ),
            cancellable = true
    )
    private void appletrain$renderScenery(
            RenderType renderType,
            double x,
            double y,
            double z,
            Matrix4f frustumMatrix,
            Matrix4f projectionMatrix,
            CallbackInfo ci,
            @Local ObjectListIterator<SectionRenderDispatcher.RenderSection> objectListIterator,
            @Local ShaderInstance shaderInstance
    ) {
        TrainState trainState = ClientStateCache.getTrainState();
        boolean procedural = WindowClient.live();
        if (trainState == null || (!procedural && !trainState.legacyScrolling()) || this.minecraft.cameraEntity == null) {
            if (!this.minecraft.smartCull) {
                this.minecraft.smartCull = true;
            }
            return;
        }

        Uniform chunkOffset = shaderInstance.CHUNK_OFFSET;
        float trainSpeed = trainState.getSpeed(); // in km/h
        int chunkSize = 16;
        int tileWidth = 15 * chunkSize;
        int height = 116;
        int tileLength = 32 * chunkSize;
        int tileSize = tileLength * 3;

        float time = trainState.getTime() + this.minecraft.getTimer().getGameTimeDeltaPartialTick(true);
        boolean isForward = renderType != RenderType.translucent();
        ChunkPos cameraChunk = new ChunkPos(this.minecraft.cameraEntity.blockPosition());
        float maxRange = trainState.getTimeOfDay() == TrainState.TimeOfDay.SUNDOWN ? 320f : 160f;

        while (isForward ? objectListIterator.hasNext() : objectListIterator.hasPrevious()) {
            boolean tooFar = false;
            this.minecraft.smartCull = false;

            SectionRenderDispatcher.RenderSection section = isForward ? objectListIterator.next() : objectListIterator.previous();
            if (!section.getCompiled().isEmpty(renderType)) {
                VertexBuffer vertexBuffer = section.getBuffer(renderType);
                BlockPos origin = section.getOrigin();

                if (chunkOffset != null) {
                    boolean trainSection = SectionPos.blockToSectionCoord(origin.getY()) >= 4;
                    float v1 = (float) ((double) origin.getX() - x);
                    float v2 = (float) ((double) origin.getY() - y);
                    float v3 = (float) ((double) origin.getZ() - z);

                    int zSection = origin.getZ() / chunkSize - cameraChunk.z;

                    if (procedural && (!trainSection || Math.abs(zSection) >= 8)) continue;

                    float finalX = v1;
                    float finalY = v2;
                    float finalZ = v3;

                    if (zSection <= -8) {
                        finalX = ((v1 - tileLength + (time / 73.8f * trainSpeed)) % tileSize - tileSize / 2f);
                        finalY = v2 + height;
                        finalZ = v3 + tileWidth;
                    } else if (zSection >= 8) {
                        finalX = ((v1 + tileLength + (time / 73.8f * trainSpeed)) % tileSize - tileSize / 2f);
                        finalY = v2 + height;
                        finalZ = v3 - tileWidth;
                    } else if (!trainSection) {
                        finalX = ((v1 + (time / 73.8f * trainSpeed)) % tileSize - tileSize / 2f);
                        finalY = v2 + height;
                        finalZ = v3;
                    }

                    if (Math.abs(finalX) < maxRange) {
                        chunkOffset.set(finalX, finalY, finalZ);
                        chunkOffset.upload();
                    } else {
                        tooFar = true;
                    }
                }

                if (!tooFar) {
                    vertexBuffer.bind();
                    vertexBuffer.draw();
                }
            }
        }

        if (chunkOffset != null) {
            chunkOffset.set(0.0F, 0.0F, 0.0F);
        }

        shaderInstance.clear();
        VertexBuffer.unbind();
        this.minecraft.getProfiler().pop();
        net.neoforged.neoforge.client.ClientHooks.dispatchRenderStage(
                renderType,
                (LevelRenderer) (Object) this,
                frustumMatrix,
                projectionMatrix,
                this.ticks,
                this.minecraft.gameRenderer.getMainCamera(),
                this.getFrustum()
        );
        renderType.clearRenderState();
        ci.cancel();
    }
}
