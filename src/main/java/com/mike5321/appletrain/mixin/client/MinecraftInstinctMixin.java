package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.registry.ModItemTags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Core client hooks on Minecraft for Instinct entity glowing and suppressing gun re-equip reset
 * on right-click.
 */
@Mixin(Minecraft.class)
public class MinecraftInstinctMixin {
    @Shadow
    @Nullable
    public LocalPlayer player;

    @ModifyReturnValue(method = "shouldEntityAppearGlowing", at = @At("RETURN"))
    private boolean appletrain$hasInstinctOutline(boolean original, @Local(argsOnly = true) Entity entity) {
        if (ClientStateCache.getInstinctHighlight(entity) != -1) {
            return true;
        }
        return original;
    }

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
