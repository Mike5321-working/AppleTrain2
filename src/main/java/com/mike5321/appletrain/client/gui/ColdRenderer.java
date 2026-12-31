package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

public final class ColdRenderer {
    private static final ResourceLocation FROST = ResourceLocation.withDefaultNamespace("textures/misc/powder_snow_outline.png");

    private ColdRenderer() {
    }

    public static void renderHud(LocalPlayer player, Font font, GuiGraphics graphics) {
        if (player.isSpectator() || player.isCreative()
                || player.level().getData(ModAttachments.GAME_STATE).getGameStatus() != GameState.GameStatus.ACTIVE) {
            return;
        }
        var vars = player.getData(ModAttachments.PLAYER_VARS);
        float cold = vars.getCold();
        boolean warming = vars.isWarming();
        if (cold == 0 && !warming) {
            return;
        }

        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        if (cold >= ColdExposure.FROST) {
            float alpha = 0.12f + 0.62f * (cold - ColdExposure.FROST) / (ColdExposure.MAX - ColdExposure.FROST);
            RenderSystem.enableBlend();
            graphics.setColor(1, 1, 1, alpha);
            graphics.blit(FROST, 0, 0, 0, 0, width, height, width, height);
            graphics.setColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
        }

        boolean severe = cold >= ColdExposure.SEVERE;
        int color = warming ? 0xffffbb65 : severe ? 0xffff9081 : 0xffa5e6ff;
        String label = warming ? "warming" : severe ? "severe" : "cold";
        Component text = Component.translatable("heat.appletrain." + label, (int) cold);
        int x = 8;
        int y = height - (width < 350 ? 42 : 23);
        int length = Math.max(60, font.width(text));
        graphics.fill(x - 3, y - 3, x + length + 3, y + 16, 0x99101720);
        graphics.drawString(font, text, x, y, color);
        graphics.fill(x, y + 11, x + length, y + 13, 0xff456070);
        graphics.fill(x, y + 11, x + Math.round(length * cold / ColdExposure.MAX), y + 13, color);
        for (int step = 1; step < 5; step++) {
            int tick = x + step * length / 5;
            graphics.fill(tick, y + 11, tick + 1, y + 13, 0xff101720);
        }
    }
}
