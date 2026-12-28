package com.mike5321.appletrain.mixin.client.items;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;
import java.util.UUID;

/**
 * Hides held Note items in third-person and substitutes hallucinated psychosis items when the local player's mood is low.
 */
@Mixin(ItemInHandLayer.class)
public class HeldItemPsychosisMixin {
    @WrapOperation(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"
            )
    )
    private ItemStack appletrain$hideNoteAndRenderPsychosisItems(LivingEntity instance, Operation<ItemStack> original) {
        ItemStack stack = original.call(instance);
        if (stack.is(ModItems.NOTE.get())) {
            stack = ItemStack.EMPTY;
        }
        PlayerMoodState mood = ClientStateCache.getLocalMood();
        if (mood != null && mood.isLowerThanMid()) {
            Map<UUID, ItemStack> psychosisItems = mood.getPsychosisItems();
            ItemStack fake = psychosisItems.get(instance.getUUID());
            if (fake != null) {
                stack = fake;
            }
        }
        return stack;
    }
}
