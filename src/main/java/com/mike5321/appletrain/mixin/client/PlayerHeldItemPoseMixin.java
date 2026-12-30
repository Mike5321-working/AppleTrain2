package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Handles player Bat arm pose and hides held Note arm poses.
 */
@Mixin(PlayerRenderer.class)
public class PlayerHeldItemPoseMixin {
    @Inject(method = "getArmPose", at = @At("TAIL"), cancellable = true)
    private static void appletrain$batArmPose(AbstractClientPlayer player, InteractionHand hand, CallbackInfoReturnable<HumanoidModel.ArmPose> cir) {
        if (player.getItemInHand(hand).is(ModItems.BAT.get())) {
            cir.setReturnValue(HumanoidModel.ArmPose.CROSSBOW_CHARGE);
        }
    }

    @ModifyExpressionValue(
            method = "getArmPose",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/player/AbstractClientPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"
            )
    )
    private static ItemStack appletrain$hideHeldNotePose(ItemStack original, AbstractClientPlayer player, InteractionHand hand) {
        if (hand == InteractionHand.MAIN_HAND && original.is(ModItems.NOTE.get())) {
            return ItemStack.EMPTY;
        }
        return original;
    }
}
