package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.item.DerringerItem;
import com.mike5321.appletrain.item.KnifeItem;
import com.mike5321.appletrain.item.RevolverItem;
import com.mike5321.appletrain.registry.ModItems;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import org.jetbrains.annotations.NotNull;

public final class CrosshairRenderer {
    private static final ResourceLocation CROSSHAIR = AppleTrainMod.id("hud/crosshair");
    private static final ResourceLocation CROSSHAIR_TARGET = AppleTrainMod.id("hud/crosshair_target");
    private static final ResourceLocation KNIFE_ATTACK = AppleTrainMod.id("hud/knife_attack");
    private static final ResourceLocation KNIFE_PROGRESS = AppleTrainMod.id("hud/knife_progress");
    private static final ResourceLocation KNIFE_BACKGROUND = AppleTrainMod.id("hud/knife_background");
    private static final ResourceLocation BAT_ATTACK = AppleTrainMod.id("hud/bat_attack");
    private static final ResourceLocation BAT_PROGRESS = AppleTrainMod.id("hud/bat_progress");
    private static final ResourceLocation BAT_BACKGROUND = AppleTrainMod.id("hud/bat_background");

    private CrosshairRenderer() {
    }

    public static void renderCrosshair(@NotNull Minecraft client, @NotNull LocalPlayer player, @NotNull GuiGraphics guiGraphics, @NotNull DeltaTracker deltaTracker) {
        if (!client.options.getCameraType().isFirstPerson()
                || com.mike5321.appletrain.client.state.ClientStateCache.isLocalPlayerDowned()) {
            return;
        }
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        boolean target = false;

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(guiGraphics.guiWidth() / 2f, guiGraphics.guiHeight() / 2f, 0f);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();

        ItemStack mainHandStack = player.getMainHandItem();
        if (mainHandStack.is(ModItems.REVOLVER.get())
                && !player.getCooldowns().isOnCooldown(mainHandStack.getItem())
                && RevolverItem.getGunTarget(player) instanceof EntityHitResult) {
            target = true;
        } else if (mainHandStack.is(ModItems.DERRINGER.get())
                && !player.getCooldowns().isOnCooldown(mainHandStack.getItem())
                && DerringerItem.getGunTarget(player) instanceof EntityHitResult) {
            target = true;
        } else if (mainHandStack.is(ModItems.KNIFE.get())) {
            ItemCooldowns cooldowns = player.getCooldowns();
            if (!cooldowns.isOnCooldown(ModItems.KNIFE.get()) && KnifeItem.getKnifeTarget(player) instanceof EntityHitResult) {
                target = true;
                guiGraphics.blitSprite(KNIFE_ATTACK, -5, 5, 10, 7);
            } else {
                float f = 1f - cooldowns.getCooldownPercent(ModItems.KNIFE.get(), partialTick);
                guiGraphics.blitSprite(KNIFE_BACKGROUND, -5, 5, 10, 7);
                guiGraphics.blitSprite(KNIFE_PROGRESS, 10, 7, 0, 0, -5, 5, (int) (f * 10.0f), 7);
            }
        } else if (mainHandStack.is(ModItems.BAT.get())) {
            if (player.getAttackStrengthScale(partialTick) >= 1f
                    && client.hitResult instanceof EntityHitResult result
                    && result.getEntity() instanceof Player) {
                target = true;
                guiGraphics.blitSprite(BAT_ATTACK, -5, 5, 10, 7);
            } else {
                float f = player.getAttackStrengthScale(partialTick);
                guiGraphics.blitSprite(BAT_BACKGROUND, -5, 5, 10, 7);
                guiGraphics.blitSprite(BAT_PROGRESS, 10, 7, 0, 0, -5, 5, (int) (f * 10.0f), 7);
            }
        }

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(-1.5f, -1.5f, 0f);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.ONE_MINUS_DST_COLOR,
                GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ZERO
        );
        if (target) {
            guiGraphics.blitSprite(CROSSHAIR_TARGET, 0, 0, 3, 3);
        } else {
            guiGraphics.blitSprite(CROSSHAIR, 0, 0, 3, 3);
        }
        guiGraphics.pose().popPose();
        guiGraphics.pose().popPose();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }
}
