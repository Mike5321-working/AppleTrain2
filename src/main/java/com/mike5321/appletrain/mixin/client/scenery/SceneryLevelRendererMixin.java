package com.mike5321.appletrain.mixin.client.scenery;

import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import com.mike5321.appletrain.client.util.AlwaysVisibleFrustum;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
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
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla renderer GPU {@code CHUNK_OFFSET} scrolling for staged real-chunk railway scenery.
 * Automatically disabled by {@code ModMixinPlugin} when Sodium is loaded.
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
    private void appletrain$renderStagedScenerySections(
            RenderType renderType,
            double camX,
            double camY,
            double camZ,
            Matrix4f frustumMatrix,
            Matrix4f projectionMatrix,
            CallbackInfo ci,
            @Local ObjectListIterator<SectionRenderDispatcher.RenderSection> objectListIterator,
            @Local ShaderInstance shaderInstance
    ) {
        SceneryScrollMath.FrameContext ctx = SceneryClientManager.currentFrame();
        if (!SceneryClientManager.isScrollingActive() || ctx == null || this.minecraft.cameraEntity == null) {
            if (!this.minecraft.smartCull) {
                this.minecraft.smartCull = true;
            }
            return;
        }

        Uniform chunkOffset = shaderInstance.CHUNK_OFFSET;
        boolean isForward = renderType != RenderType.translucent();
        int cameraSectionZ = SectionPos.posToSectionCoord(camZ);
        Frustum activeFrustum = this.getFrustum();
        AlwaysVisibleFrustum unwrapped = activeFrustum instanceof AlwaysVisibleFrustum avf ? avf : null;

        while (isForward ? objectListIterator.hasNext() : objectListIterator.hasPrevious()) {
            this.minecraft.smartCull = false;

            SectionRenderDispatcher.RenderSection section = isForward ? objectListIterator.next() : objectListIterator.previous();
            if (section.getCompiled().isEmpty(renderType)) {
                continue;
            }

            BlockPos origin = section.getOrigin();
            SceneryScrollMath.SectionShift shift = SceneryScrollMath.computeSectionShift(
                    ctx, origin.getX(), origin.getY(), origin.getZ(), cameraSectionZ
            );
            if (!shift.visible()) {
                continue;
            }

            double targetWorldX = origin.getX() + shift.deltaX();
            double targetWorldY = origin.getY() + shift.deltaY();
            double targetWorldZ = origin.getZ() + shift.deltaZ();

            double relX = targetWorldX - camX;
            double relY = targetWorldY - camY;
            double relZ = targetWorldZ - camZ;

            if (Math.abs(relX) > 368.0 || Math.abs(relZ) > 368.0) {
                continue;
            }
            if (unwrapped != null && !unwrapped.isActuallyVisible(new AABB(
                    targetWorldX, targetWorldY, targetWorldZ,
                    targetWorldX + 16.0, targetWorldY + 16.0, targetWorldZ + 16.0))) {
                continue;
            }

            if (chunkOffset != null) {
                chunkOffset.set((float) relX, (float) relY, (float) relZ);
                chunkOffset.upload();
            }

            VertexBuffer vertexBuffer = section.getBuffer(renderType);
            vertexBuffer.bind();
            vertexBuffer.draw();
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
