package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.client.scenery.SceneryClientManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Controls lightmap atmosphere:
 * <ul>
 *   <li>Smoothly attenuates sky-light inside the carriage when the train enters a tunnel while
 *       preserving warm interior carriage lamps and tunnel block-lights.</li>
 *   <li>Replaces vanilla's final +0.04 ambient lightmap floor with true darkness (-0.04).</li>
 * </ul>
 */
@Mixin(LightTexture.class)
public abstract class TrueDarknessLightTextureMixin {
    private static final float TRUE_DARKNESS_FLOOR = -0.04f;

    @WrapOperation(
            method = "updateLightTexture",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/ClientLevel;getSkyDarken(F)F"
            )
    )
    private float appletrain$darkenSkyLightInTunnel(
            ClientLevel instance,
            float partialTick,
            Operation<Float> original
    ) {
        float baseSky = original.call(instance, partialTick);
        float enclosure = SceneryClientManager.getTunnelEnclosure(partialTick);
        if (enclosure <= 0.001f) {
            return baseSky;
        }
        return baseSky * (1.0f - 0.92f * Mth.clamp(enclosure, 0.0f, 1.0f));
    }

    @WrapOperation(
            method = "updateLightTexture",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/joml/Vector3f;lerp(Lorg/joml/Vector3fc;F)Lorg/joml/Vector3f;",
                    ordinal = 6
            )
    )
    private Vector3f appletrain$trueDarknessAmbientFloor(
            Vector3f instance,
            Vector3fc other,
            float t,
            Operation<Vector3f> original
    ) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && client.level != null) {
            return original.call(instance, new Vector3f(0.75f, 0.75f, 0.75f), TRUE_DARKNESS_FLOOR);
        }
        return original.call(instance, other, t);
    }
}
