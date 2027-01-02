package com.mike5321.appletrain.mixin.client.items;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.mike5321.appletrain.client.render.MatrixParticleManager;
import com.mike5321.appletrain.client.render.MatrixUtils;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.weapon.WeaponAnimationController;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.registry.ModItems;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Renders first-person HandParticle muzzle flashes, samples third-person gun muzzle world coordinates,
 * prevents vanilla startUseItem equip-drop when initiating a low knife charge, and aligns the 3P held knife
 * forward during close-quarters charging and stabbing.
 */
@Mixin(ItemInHandRenderer.class)
public class ItemInHandVfxMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "itemUsed", at = @At("HEAD"), cancellable = true)
    private void appletrain$keepKnifeSteadyOnChargeStart(InteractionHand hand, CallbackInfo ci) {
        if (this.minecraft.player != null && this.minecraft.player.getItemInHand(hand).is(ModItems.KNIFE.get())) {
            ci.cancel();
        }
    }

    @Inject(
            method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD")
    )
    private void appletrain$pushThirdPersonKnifeGrip(
            LivingEntity entity,
            ItemStack itemStack,
            ItemDisplayContext displayContext,
            boolean leftHand,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            CallbackInfo ci,
            @Share("knifePushed") LocalBooleanRef knifePushed
    ) {
        if ((displayContext == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || displayContext == ItemDisplayContext.THIRD_PERSON_LEFT_HAND)
                && itemStack.is(ModItems.KNIFE.get())) {
            knifePushed.set(WeaponAnimationController.applyKnifeThirdPersonItemTransform(entity, leftHand, poseStack));
        }
    }

    @Inject(
            method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/ItemRenderer;renderStatic(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/level/Level;III)V",
                    shift = At.Shift.AFTER
            )
    )
    private void appletrain$renderHandParticlesAndSampleMuzzle(
            LivingEntity entity,
            ItemStack itemStack,
            ItemDisplayContext displayContext,
            boolean leftHand,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            CallbackInfo ci
    ) {
        if (displayContext.firstPerson()) {
            ClientStateCache.HAND_PARTICLE_MANAGER.render(poseStack, buffer, packedLight);
        }

        if (entity instanceof Player player && itemStack.is(ModItemTags.GUNS)) {
            Minecraft mc = Minecraft.getInstance();
            boolean isOtherPlayer = mc.player == null || !player.getUUID().equals(mc.player.getUUID());
            if (isOtherPlayer || !displayContext.firstPerson()) {
                MatrixParticleManager.setMuzzlePosForPlayer(player, MatrixUtils.matrixToVec(poseStack));
            }
        }
    }

    @Inject(
            method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("RETURN")
    )
    private void appletrain$popThirdPersonKnifeGrip(
            LivingEntity entity,
            ItemStack itemStack,
            ItemDisplayContext displayContext,
            boolean leftHand,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            CallbackInfo ci,
            @Share("knifePushed") LocalBooleanRef knifePushed
    ) {
        if (knifePushed.get()) {
            poseStack.popPose();
        }
    }
}
