package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.api.Role;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.datafixers.util.Pair;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;

public final class TimeRenderer {
    public static TimeNumberRenderer view = new TimeNumberRenderer();
    public static float offsetDelta = 0f;

    private TimeRenderer() {
    }

    public static void reset() {
        view = new TimeNumberRenderer();
        offsetDelta = 0f;
    }

    public static void renderHud(@NotNull Font font, @NotNull LocalPlayer player, @NotNull GuiGraphics guiGraphics, float delta) {
        GameState game = player.level().getData(ModAttachments.GAME_STATE);
        Role role = game.getRole(player);
        if (game.isRunning() && ((role != null && role.canSeeTime()) || GameFunctions.isPlayerSpectatingOrCreative(player))) {
            int time = player.level().getData(ModAttachments.GAME_TIME).getTime();
            if (Math.abs(view.getTarget() - time) > 10) {
                offsetDelta = time > view.getTarget() ? 0.6f : -0.6f;
            }
            if (time < GameConstants.getInTicks(1, 0)) {
                offsetDelta = -0.9f;
            } else {
                offsetDelta = Mth.lerp(delta / 16f, offsetDelta, 0f);
            }
            view.setTarget(time);
            float r = offsetDelta > 0 ? 1f - offsetDelta : 1f;
            float g = offsetDelta < 0 ? 1f + offsetDelta : 1f;
            float b = 1f - Math.abs(offsetDelta);
            int colour = Mth.color(r, g, b) | 0xFF000000;
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(guiGraphics.guiWidth() / 2f, 6f, 0f);
            view.render(font, guiGraphics, 0, 0, colour, delta);
            guiGraphics.pose().popPose();
        }
    }

    public static void tick() {
        view.update();
    }

    public static class TimeNumberRenderer {
        private final Pair<ScrollingDigit, ScrollingDigit> minutes = Pair.of(new ScrollingDigit(7200, false), new ScrollingDigit(720, false));
        private final Pair<ScrollingDigit, ScrollingDigit> seconds = Pair.of(new ScrollingDigit(120, true), new ScrollingDigit(12, false));
        private float target;

        public void setTarget(float target) {
            this.target = target;
            float secs = target / 20f;
            float mins = secs / 60f;
            this.seconds.getFirst().setTarget(secs / 10f);
            this.seconds.getSecond().setTarget(secs);
            this.minutes.getFirst().setTarget(mins / 10f);
            this.minutes.getSecond().setTarget(mins);
        }

        public void update() {
            this.minutes.getFirst().update();
            this.minutes.getSecond().update();
            this.seconds.getFirst().update();
            this.seconds.getSecond().update();
        }

        public void render(@NotNull Font font, @NotNull GuiGraphics guiGraphics, int x, int y, int colour, float delta) {
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(x, y, 0f);
            guiGraphics.pose().translate(16f, 0f, 0f);
            this.seconds.getSecond().render(font, guiGraphics, colour, delta);
            guiGraphics.pose().translate(-8f, 0f, 0f);
            this.seconds.getFirst().render(font, guiGraphics, colour, delta);
            guiGraphics.pose().translate(-8f, 0f, 0f);
            guiGraphics.drawString(font, ":", 2, 0, colour);
            guiGraphics.pose().translate(-8f, 0f, 0f);
            this.minutes.getSecond().render(font, guiGraphics, colour, delta);
            guiGraphics.pose().translate(-8f, 0f, 0f);
            this.minutes.getFirst().render(font, guiGraphics, colour, delta);
            guiGraphics.pose().popPose();
        }

        public float getTarget() {
            return this.target;
        }
    }

    public static class ScrollingDigit {
        private final int power;
        private final boolean cap6;
        private float target;
        private float value;
        private float lastValue;

        public ScrollingDigit(int power, boolean cap6) {
            this.power = power;
            this.cap6 = cap6;
        }

        public void update() {
            this.lastValue = this.value;
            this.value = Mth.lerp(0.15f, this.value, this.target);
            if (Math.abs(this.value - this.target) < 0.01f) {
                this.value = this.target;
            }
        }

        public void render(@NotNull Font font, @NotNull GuiGraphics guiGraphics, int colour, float delta) {
            float value = Mth.lerp(delta, this.lastValue, this.value);
            int mod = this.cap6 ? 6 : 10;
            int digit = Math.floorMod(Mth.floor(value), mod);
            int digitNext = Math.floorMod(Mth.floor(value + 1f), mod);
            double frac = value - Mth.floor(value);
            double offset = Math.pow(frac, this.power);
            colour &= 0xFFFFFF;
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(0f, (float) (-offset * (font.lineHeight + 2)), 0f);
            double alpha = (1.0 - Math.abs(offset)) * 255.0;
            int baseColour = colour | ((int) alpha << 24);
            int nextColour = colour | ((int) (Math.abs(offset) * 255.0) << 24);
            if ((baseColour & -67108864) != 0) {
                guiGraphics.drawString(font, String.valueOf(digit), 0, 0, baseColour);
            }
            if ((nextColour & -67108864) != 0) {
                guiGraphics.drawString(font, String.valueOf(digitNext), 0, font.lineHeight + 2, nextColour);
            }
            guiGraphics.pose().popPose();
        }

        public void setTarget(float target) {
            this.target = target;
        }
    }
}
