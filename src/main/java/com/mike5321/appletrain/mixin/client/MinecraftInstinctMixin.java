package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mike5321.appletrain.registry.ModItemTags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.InteractionHand;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Core client hook on Minecraft suppressing gun re-equip animation reset on right-click.
 */
@Mixin(Minecraft.class)
public class MinecraftInstinctMixin {
    @Shadow
    @Nullable
    public LocalPlayer player;

    @WrapWithCondition(
            method = "startUseItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;itemUsed(Lnet/minecraft/world/InteractionHand;)V"
            )
    )
    private boolean appletrain$cancelGunUseEquipReset(ItemInHandRenderer instance, InteractionHand hand) {
        return this.player == null || !this.player.getItemInHand(hand).is(ModItemTags.GUNS);
    }
}
