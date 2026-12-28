package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Replaces vanilla's final +0.04 ambient lightmap floor with true darkness (-0.04) and smoothly
 * interpolates up to +0.5 when Instinct night-vision is held.
 */
@Mixin(LightTexture.class)
public abstract class TrueDarknessLightTextureMixin {
    @WrapOperation(
            method = "updateLightTexture",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/joml/Vector3f;lerp(Lorg/joml/Vector3fc;F)Lorg/joml/Vector3f;",
                    ordinal = 6
            )
    )
    private Vector3f appletrain$trueDarknessAndInstinctVision(
            Vector3f instance,
            Vector3fc other,
            float t,
            Operation<Vector3f> original
    ) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && client.level != null) {
            float partialTick = client.getTimer().getGameTimeDeltaPartialTick(false);
            float instinct = Mth.lerp(partialTick, ClientStateCache.prevInstinctLightLevel, ClientStateCache.instinctLightLevel);
            return original.call(instance, new Vector3f(0.75f, 0.75f, 0.75f), instinct);
        }
        return original.call(instance, other, t);
    }
}
