package com.mike5321.appletrain.mixin.client.items;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hides held Note items in third-person rendering.
 */
@Mixin(ItemInHandLayer.class)
public class HeldNoteHideMixin {
    @WrapOperation(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"
            )
    )
    private ItemStack appletrain$hideHeldNote(LivingEntity instance, Operation<ItemStack> original) {
        ItemStack stack = original.call(instance);
        if (stack.is(ModItems.NOTE.get())) {
            return ItemStack.EMPTY;
        }
        return stack;
    }
}
