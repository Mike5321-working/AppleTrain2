package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

public final class StoreRenderer {
    public static MoneyNumberRenderer view = new MoneyNumberRenderer();
    public static float offsetDelta = 0f;

    private StoreRenderer() {
    }

    public static void reset() {
        view = new MoneyNumberRenderer();
        offsetDelta = 0f;
    }

    public static void renderHud(@NotNull Font font, @NotNull LocalPlayer player, @NotNull GuiGraphics guiGraphics, float delta) {
        if (!player.level().getData(ModAttachments.GAME_STATE).canUseKillerFeatures(player)) {
            return;
        }
        int balance = player.getData(ModAttachments.PLAYER_SHOP).balance;
        if (view.getTarget() != balance) {
            offsetDelta = balance > view.getTarget() ? 0.6f : -0.6f;
            view.setTarget(balance);
        }
        float r = offsetDelta > 0 ? 1f - offsetDelta : 1f;
        float g = offsetDelta < 0 ? 1f + offsetDelta : 1f;
        float b = 1f - Math.abs(offsetDelta);
        int colour = Mth.color(r, g, b) | 0xFF000000;
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(guiGraphics.guiWidth() - 12f, 6f, 0f);
        view.render(font, guiGraphics, 0, 0, colour, delta);
        guiGraphics.pose().popPose();
        offsetDelta = Mth.lerp(delta / 16f, offsetDelta, 0f);
    }

    public static void tick() {
        view.update();
    }

    public static class MoneyNumberRenderer {
        private final List<ScrollingDigit> digits = new ArrayList<>();
        private float target;

        public void setTarget(float target) {
            this.target = target;
            int length = String.valueOf((int) target).length();
            while (this.digits.size() < length) {
                this.digits.add(new ScrollingDigit(this.digits.isEmpty()));
            }
            for (int i = 0; i < this.digits.size(); i++) {
                if (i == 0) {
                    this.digits.get(i).setTarget((float) (target / Math.pow(10, i)));
                } else {
                    this.digits.get(i).setTarget((int) (target / Math.pow(10, i)));
                }
            }
        }

        public void update() {
            for (ScrollingDigit digit : this.digits) {
                digit.update();
            }
        }

        public void render(@NotNull Font font, @NotNull GuiGraphics guiGraphics, int x, int y, int colour, float delta) {
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(x, y, 0f);
            guiGraphics.drawString(font, "\uE781", 0, 0, colour);
            int offset = -8;
            for (ScrollingDigit digit : this.digits) {
                guiGraphics.pose().pushPose();
                guiGraphics.pose().translate(offset, 0f, 0f);
                digit.render(font, guiGraphics, colour, delta);
                offset -= 8;
                guiGraphics.pose().popPose();
            }
            guiGraphics.pose().popPose();
        }

        public float getTarget() {
            return this.target;
        }
    }

    public static class ScrollingDigit {
        private final boolean force;
        private float target;
        private float value;
        private float lastValue;

        public ScrollingDigit(boolean force) {
            this.force = force;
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
            int digit = Math.floorMod(Mth.floor(value), 10);
            int digitNext = Math.floorMod(Mth.floor(value + 1f), 10);
            float offset = value - Mth.floor(value);
            colour &= 0xFFFFFF;
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(0f, -offset * (font.lineHeight + 2), 0f);
            float alpha = (1.0f - Math.abs(offset)) * 255.0f;
            if (value < 1f && !this.force) {
                alpha *= Math.max(0f, value);
            }
            int baseColour = colour | ((int) alpha << 24);
            int nextColour = colour | ((int) (Math.abs(offset) * 255.0f) << 24);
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
