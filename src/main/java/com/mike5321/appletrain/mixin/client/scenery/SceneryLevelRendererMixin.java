package com.mike5321.appletrain.mixin.client.scenery;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import com.mike5321.appletrain.client.scenery.VanillaScenerySections;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
import com.mojang.blaze3d.shaders.Uniform;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla only. Keep the original layer loop, shader lifecycle and NeoForge render-stage hooks. */
@Mixin(LevelRenderer.class)
public abstract class SceneryLevelRendererMixin {
    @Unique private static final String APPLETRAIN_VISIBLE =
            "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections:Lit/unimi/dsi/fastutil/objects/ObjectArrayList;";
    @Shadow private ViewArea viewArea;
    @Unique private VanillaScenerySections appletrain$sections;

    @Inject(method = "allChanged", at = @At("HEAD"))
    private void appletrain$invalidateSections(CallbackInfo ci) {
        appletrain$sections = null;
    }

    @ModifyExpressionValue(method = "compileSections", at = @At(value = "FIELD", target = APPLETRAIN_VISIBLE))
    private ObjectArrayList<RenderSection> appletrain$compileList(ObjectArrayList<RenderSection> original, Camera camera) {
        var frame = SceneryClientManager.currentFrame();
        if (frame == null || !SceneryClientManager.isScrollingActive()) {
            appletrain$sections = null;
            return original;
        }
        if (appletrain$sections == null) appletrain$sections = new VanillaScenerySections();
        LevelRenderer renderer = (LevelRenderer) (Object) this;
        return appletrain$sections.prepare(original, viewArea, renderer.getSectionRenderDispatcher(),
                camera, renderer.getFrustum(), frame);
    }

    @ModifyExpressionValue(method = "renderSectionLayer", at = @At(value = "FIELD", target = APPLETRAIN_VISIBLE))
    private ObjectArrayList<RenderSection> appletrain$drawList(ObjectArrayList<RenderSection> original) {
        return appletrain$sections == null ? original : appletrain$sections.drawList();
    }

    @WrapOperation(method = "renderSectionLayer", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/shaders/Uniform;set(FFF)V", ordinal = 0))
    private void appletrain$offset(Uniform uniform, float x, float y, float z, Operation<Void> original,
            @Local BlockPos origin) {
        var frame = SceneryClientManager.currentFrame();
        if (appletrain$sections != null && frame != null
                && SceneryClientManager.isProtectedStagingSlot(origin.getX() >> 4, origin.getZ() >> 4)) {
            var shift = SceneryScrollMath.computeSectionShift(frame, origin.getX(), origin.getY(), origin.getZ(), 0);
            x += (float) shift.deltaX();
            y += (float) shift.deltaY();
            z += (float) shift.deltaZ();
        }
        original.call(uniform, x, y, z);
    }
}
