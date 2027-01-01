package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.client.cold.ColdClientController;
import com.mike5321.appletrain.config.ClientConfig;
import com.mike5321.appletrain.game.ColdExposure;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

public final class ColdRenderer {
    private static boolean warming;
    private static int reliefTicks;
    private static int soundDelay;
    private static int reliefDelay;
    private static float previousFrost;
    private static float frost;

    private ColdRenderer() {
    }

    public static void clear() {
        WindowFrost.release();
        warming = false;
        reliefTicks = 0;
        soundDelay = reliefDelay = 0;
        previousFrost = frost = 0;
    }

    private static boolean active(LocalPlayer player) {
        return player != null && player.isAlive() && !player.isSpectator() && !player.isCreative()
                && player.level().getData(ModAttachments.GAME_STATE).getGameStatus() == GameState.GameStatus.ACTIVE;
    }

    public static void tick(LocalPlayer player) {
        if (!active(player)) {
            clear();
            return;
        }
        var vars = player.getData(ModAttachments.PLAYER_VARS);
        float cold = vars.getCold();
        if (soundDelay > 0) soundDelay--;
        if (reliefDelay > 0) reliefDelay--;
        if (vars.isWarming() && !warming && cold >= ColdExposure.RELIEF && reliefDelay == 0) {
            reliefTicks = 55;
            reliefDelay = 100;
            player.playSound(ModSounds.COLD_RELIEF.get(), 0.75f, 1f);
        }
        warming = vars.isWarming();
        if (!warming && cold >= ColdExposure.SHIVER && !player.getData(ModAttachments.PLAYER_DOWNED).isIncapacitated()
                && soundDelay == 0) {
            player.playSound(ModSounds.COLD_CHILL.get(), 0.72f, 0.92f + player.getRandom().nextFloat() * 0.15f);
            ColdClientController.triggerChillShudder(cold >= ColdExposure.SEVERE ? 1.0f : 0.68f, player.getRandom());
            soundDelay = (cold >= ColdExposure.SEVERE ? 240 : 140) + player.getRandom().nextInt(60);
        }
        if (!warming) reliefTicks = 0;
        else if (reliefTicks > 0) reliefTicks--;

        previousFrost = frost;
        float target = cold < ColdExposure.FROST ? 0 : 0.18f + 0.82f * (cold - ColdExposure.FROST)
                / (ColdExposure.MAX - ColdExposure.FROST);
        frost = Mth.lerp(0.075f, frost, warming ? target * 0.62f : target);
    }

    public static void render(GuiGraphics graphics, DeltaTracker delta) {
        var client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (client.options.hideGui || !active(player)) return;
        var vars = player.getData(ModAttachments.PLAYER_VARS);
        var downed = player.getData(ModAttachments.PLAYER_DOWNED);
        float cold = vars.getCold();
        float pt = delta.getGameTimeDeltaPartialTick(true);
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();
        float alpha = Mth.lerp(pt, previousFrost, frost);
        if (alpha > 0.005f) {
            float danger = Mth.clamp((cold - ColdExposure.SEVERE) / 20f, 0f, 1f);
            float shudder = warming ? 0f : ColdClientController.getShudderEnvelope(pt);
            if (downed.isIncapacitated()) alpha *= 0.85f;
            if (!warming && (danger > 0 || shudder > 0.05f)) {
                float breath = 0.5f + 0.5f * Mth.cos((player.tickCount + pt) * Mth.TWO_PI / 60f);
                int edgeAlpha = Mth.clamp((int) (danger * (80 + breath * 40) + shudder * 34f), 0, 145);
                int edge = (edgeAlpha << 24) | 0x143555;
                graphics.fillGradient(0, 0, w, h / 2, edge, 0x00143555);
                graphics.fillGradient(0, h / 2, w, h, 0x00143555, edge);
            }
            WindowFrost.render(graphics, alpha, warming, player.tickCount + pt);
        }
        if (reliefTicks > 0) {
            float glow = Math.min(1f, Math.min(55 - reliefTicks + pt, reliefTicks - pt) / 14f);
            int amber = ((int) (glow * 75) << 24) | 0xffad52;
            graphics.fillGradient(0, h * 2 / 3, w, h, 0x00ffad52, amber);
        }

        if (downed.isIncapacitated()) return;
        Font font = client.font;
        boolean critical = cold >= ColdExposure.MAX && !warming && !downed.isWeak();
        if (critical || reliefTicks > 0) {
            Component hint = Component.translatable(critical ? "heat.appletrain.danger" : "heat.appletrain.relief");
            int x = 10, y = h - 45;
            int length = Math.max(59, font.width(hint));
            int color = critical ? 0xffc7ebff : 0xffffd297;
            graphics.fill(x - 4, y - 4, x + length + 4, y + (critical ? 17 : 12), 0xb6101924);
            graphics.fill(x - 5, y - 4, x - 4, y + (critical ? 17 : 12), color);
            graphics.drawString(font, hint, x, y, color);
            // Vanilla hearts are hidden during a round. Show health only while freezing.
            if (critical) {
                float fraction = player.getHealth() / player.getMaxHealth();
                for (int i = 0; i < 10; i++) {
                    int left = x + i * length / 10;
                    int right = x + (i + 1) * length / 10 - 1;
                    graphics.fill(left, y + 11, right, y + 14, 0xff405365);
                    int fill = Math.round((right - left) * Mth.clamp(fraction * 10 - i, 0, 1));
                    if (fill > 0) graphics.fill(left, y + 11, left + fill, y + 14, fraction <= 0.3f ? 0xffff9984 : color);
                }
            }
        }
        if (ClientConfig.showColdMeter() && cold > 0) {
            int color = warming ? 0xffffbb65 : 0xffa5e6ff;
            String label = warming ? "warming" : cold >= ColdExposure.SEVERE ? "severe" : "cold";
            Component text = Component.translatable("heat.appletrain." + label, (int) cold);
            int length = Math.max(60, font.width(text));
            int y = w < 400 ? h - 76 : h - 21;
            graphics.fill(6, y - 3, 14 + length, y + 16, 0x99101720);
            graphics.drawString(font, text, 10, y, color);
            graphics.fill(10, y + 11, 10 + length, y + 13, 0xff456070);
            graphics.fill(10, y + 11, 10 + Math.round(length * cold / ColdExposure.MAX), y + 13, color);
        }
    }
}
