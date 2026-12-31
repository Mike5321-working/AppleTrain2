package com.mike5321.appletrain.mixin.client.scenery;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.util.AlwaysVisibleFrustum;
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
 * Always-enabled {@link LevelRenderer} hooks for {@link AlwaysVisibleFrustum} during real-chunk
 * scenery scrolling, sky suppression deep inside enclosed tunnels, and Instinct outline colors.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererEffectsMixin {
    @Inject(method = "offsetFrustum", at = @At("RETURN"), cancellable = true)
    private static void appletrain$wrapAlwaysVisibleFrustum(Frustum frustum, CallbackInfoReturnable<Frustum> cir) {
        if (SceneryClientManager.usesSodium() && SceneryClientManager.isScrollingActive()) {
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
    private void appletrain$suppressSkyDeepInsideTunnel(
            LevelRenderer instance,
            Matrix4f frustumMatrix,
            Matrix4f projectionMatrix,
            float partialTick,
            Camera camera,
            boolean isFoggy,
            Runnable skyFogSetup,
            Operation<Void> original
    ) {
        if (SceneryClientManager.getTunnelEnclosure(partialTick) < 0.88f) {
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
