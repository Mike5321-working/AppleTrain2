package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Swaps the vanilla hotbar and selection sprites for AppleTrain's stylized golden hotbar while alive in survival/adventure.
 */
@Mixin(Gui.class)
public class GuiHotbarTextureMixin {
    @Unique
    private static final ResourceLocation APPLETRAIN_HOTBAR_SPRITE = AppleTrainMod.id("hud/hotbar");

    @Unique
    private static final ResourceLocation APPLETRAIN_HOTBAR_SELECTION_SPRITE = AppleTrainMod.id("hud/hotbar_selection");

    @WrapOperation(
            method = "renderItemHotbar",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V",
                    ordinal = 0
            )
    )
    private void appletrain$overrideHotbarSprite(
            GuiGraphics instance,
            ResourceLocation sprite,
            int x,
            int y,
            int width,
            int height,
            @NotNull Operation<Void> original
    ) {
        original.call(instance, ClientStateCache.isPlayerAliveAndInSurvival() ? APPLETRAIN_HOTBAR_SPRITE : sprite, x, y, width, height);
    }

    @WrapOperation(
            method = "renderItemHotbar",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V",
                    ordinal = 1
            )
    )
    private void appletrain$overrideHotbarSelectionSprite(
            GuiGraphics instance,
            ResourceLocation sprite,
            int x,
            int y,
            int width,
            int height,
            @NotNull Operation<Void> original
    ) {
        original.call(instance, ClientStateCache.isPlayerAliveAndInSurvival() ? APPLETRAIN_HOTBAR_SELECTION_SPRITE : sprite, x, y, width, height);
    }
}
