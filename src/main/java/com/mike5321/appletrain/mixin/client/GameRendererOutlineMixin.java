package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mike5321.appletrain.client.screen.PassengerScreen;
import com.mike5321.appletrain.client.screen.PlayerCommissionScreen;
import com.mike5321.appletrain.client.screen.PlayerInteractionScreen;
import com.mike5321.appletrain.client.screen.PlayerTradeScreen;
import com.mike5321.appletrain.client.screen.PlayerViewScreen;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.util.AdventureUsable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Abilities;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Allows block selection outlines to render in Adventure mode while holding an AdventureUsable item.
 */
@Mixin(GameRenderer.class)
public class GameRendererOutlineMixin {
    @Shadow
    @Final
    Minecraft minecraft;

    @ModifyExpressionValue(method = "processBlurEffect", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Options;getMenuBackgroundBlurriness()I"))
    private int appletrain$passengerBlur(int normal) {
        if (minecraft.screen instanceof PassengerScreen screen) {
            return screen.blurRadius();
        }
        if (minecraft.screen instanceof PlayerInteractionScreen screen) {
            return screen.blurRadius();
        }
        if (minecraft.screen instanceof PlayerTradeScreen screen) {
            return screen.blurRadius();
        }
        if (minecraft.screen instanceof PlayerCommissionScreen screen) {
            return screen.blurRadius();
        }
        if (minecraft.screen instanceof PlayerViewScreen screen) {
            return screen.blurRadius();
        }
        return normal;
    }

    @WrapOperation(
            method = "shouldRenderBlockOutline",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/entity/player/Abilities;mayBuild:Z",
                    opcode = Opcodes.GETFIELD
            )
    )
    private boolean appletrain$allowAdventureUsableOutline(Abilities instance, Operation<Boolean> original) {
        if (this.minecraft.getCameraEntity() instanceof LivingEntity entity
                && entity.getMainHandItem().getItem() instanceof AdventureUsable) {
            return true;
        }
        return original.call(instance);
    }
}
