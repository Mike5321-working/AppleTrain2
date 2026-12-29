package com.mike5321.appletrain.mixin.client.scenery;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.util.AlwaysVisibleFrustum;
import com.mike5321.appletrain.state.world.TrainState;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Always-enabled LevelRenderer hooks for AlwaysVisibleFrustum, sky suppression during train motion,
 * and Instinct glowing outline colors. Separated from SceneryLevelRendererMixin so it remains active
 * even when Sodium disables vanilla chunk scrolling in Phase 6.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererEffectsMixin {
    @Inject(method = "offsetFrustum", at = @At("RETURN"), cancellable = true)
    private static void appletrain$wrapAlwaysVisibleFrustum(Frustum frustum, CallbackInfoReturnable<Frustum> cir) {
        if (ClientStateCache.usesLegacyScrolling()) {
            cir.setReturnValue(new AlwaysVisibleFrustum(cir.getReturnValue()));
        }
    }

    @WrapOperation(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;renderSky(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;ZLjava/lang/Runnable;)V"
            )
    )
    private void appletrain$disableSkyWhileMoving(
            LevelRenderer instance,
            Matrix4f frustumMatrix,
            Matrix4f projectionMatrix,
            float partialTick,
            Camera camera,
            boolean isFoggy,
            Runnable skyFogSetup,
            Operation<Void> original
    ) {
        TrainState train = ClientStateCache.getTrainState();
        if (!ClientStateCache.usesLegacyScrolling() || (train != null && train.getTimeOfDay() == TrainState.TimeOfDay.SUNDOWN)) {
            original.call(instance, frustumMatrix, projectionMatrix, partialTick, camera, isFoggy, skyFogSetup);
        }
    }

    @ModifyExpressionValue(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;getTeamColor()I"
            )
    )
    private int appletrain$overrideInstinctOutlineColor(int original, @Local Entity entity) {
        int highlight = ClientStateCache.getInstinctHighlight(entity);
        return highlight == -1 ? original : highlight;
    }
}
