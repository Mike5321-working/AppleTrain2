package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.game.Boarding;
import com.mike5321.appletrain.game.Luggage;
import com.mike5321.appletrain.game.PassengerInventory;
import com.mike5321.appletrain.journey.PersonalCard;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;

import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;

/** Both painting and hit testing use the same 640 x 360 design coordinates. */
final class PassengerView {
    private static final ResourceLocation WHEEL = AppleTrainMod.id("startup/atlas.png");
    private static final ResourceLocation SYMBOLS = AppleTrainMod.id("textures/gui/title/symbols.png");
    private static final int LEFT = 38, WIDTH = 225, RIGHT = 413, ROUTE = 179, STEP = 47;
    private static final int SIZE = PassengerInventory.SIZE;
    private final BagMotion motion;
    private final Font font = Minecraft.getInstance().font;
    private float scale, x0, y0, bagX;
    private GuiGraphics g;
    private long now;
    private int sampler, originalSampler;

    // Vanilla's nearest sampling drops entire strokes of Chinese glyphs at fractional scales.
    // A local sampler leaves the shared Minecraft glyph textures and item atlases unchanged.
    private void filterText() {
        if (!GL.getCapabilities().OpenGL33 && !GL.getCapabilities().GL_ARB_sampler_objects) return;
        if (sampler == 0) {
            sampler = GL33C.glGenSamplers();
            GL33C.glSamplerParameteri(sampler, GL33C.GL_TEXTURE_MIN_FILTER, GL33C.GL_LINEAR);
            GL33C.glSamplerParameteri(sampler, GL33C.GL_TEXTURE_MAG_FILTER, GL33C.GL_NEAREST);
        }
        originalSampler = GL33C.glGetIntegeri(GL33C.GL_SAMPLER_BINDING, 0);
        GL33C.glBindSampler(0, sampler);
    }

    void release() {
        if (sampler != 0) GL33C.glDeleteSamplers(sampler);
        sampler = 0;
    }

    PassengerView(BagMotion motion) { this.motion = motion; }

    int hit(double x, double y) {
        if (scale == 0) return -1;
        double localY = (y - y0) / scale;
        int index = (int)Math.floor(((x - x0) / scale - bagX + 5) / STEP);
        return localY >= 238 && localY < 315 && PassengerInventory.visible(index) ? index : -1;
    }

    void render(GuiGraphics graphics, int mx, int my, long time, List<ItemStack> items, int selected,
                @Nullable PersonalCard card, Boarding boarding, double meters, long terminus, int speed) {
        g = graphics;
        now = time;
        vignette(motion.focus(now));
        filterText();
        try {
            panels(mx, my, items, selected, card, boarding, meters, terminus, speed);
            g.flush();
        } finally {
            if (sampler != 0) GL33C.glBindSampler(0, originalSampler);
            g = null;
        }
    }

    private void panels(int mx, int my, List<ItemStack> items, int selected, @Nullable PersonalCard card,
                        Boarding boarding, double meters, long terminus, int speed) {
        scale = Math.min(g.guiWidth() / 640f, g.guiHeight() / 360f);
        x0 = (g.guiWidth() - scale * 640) / 2;
        y0 = (g.guiHeight() - scale * 360) / 2;
        g.pose().pushPose();
        g.pose().translate(x0, y0, 0);
        g.pose().scale(scale, scale, 1);
        float fade = motion.fade(now, 180);
        float goals = motion.enter(now, 0, 470) * fade;
        float bag = motion.enter(now, 120, 460) * fade;
        float route = motion.enter(now, 170, 490) * fade;
        bagX = LEFT - 24 * (1 - bag);
        int hover = hit(mx, my);
        motion.hover(now, hover, hover < 0 ? ItemStack.EMPTY : items.get(hover));

        push(LEFT - 24 * (1 - goals), 0, 1);
        goals(card, goals);
        g.pose().popPose();
        push(bagX, 194, 1);
        luggage(items, selected, boarding.localPacked(), bag);
        g.pose().popPose();
        push(RIGHT - 22 * (1 - route), 0, 1);
        float lift = motion.lift(now);
        push(0, 123 - 71 * lift, 1);
        journey(meters, terminus, speed, route);
        g.pose().popPose();
        float a = motion.detail(now) * route;
        if (motion.slot >= 0 && a > .02f) {
            push(0, 195 + 8 * (1 - lift), 1);
            text("物品详情", 0, 0, 1, a);
            line(0, 16, ROUTE, 1, a * .44f);
            float out = motion.outgoing(now);
            float in = motion.incoming(now);
            push(0, -3 * (1 - out), 1);
            details(motion.previous, motion.oldSlot, boarding, a * out);
            g.pose().popPose();
            push(0, 4 * (1 - in), 1);
            details(motion.current, motion.slot, boarding, a * in);
            g.pose().popPose();
            g.pose().popPose();
        }
        g.pose().popPose();
        g.pose().popPose();

    }

    // A single soft ellipse over the whole framebuffer, including ultrawide margins.
    private void vignette(float focus) {
        var matrix = g.pose().last().pose();
        var out = g.bufferSource().getBuffer(RenderType.gui());
        int cols = 32, rows = 18;
        float w = g.guiWidth() / (float)cols, h = g.guiHeight() / (float)rows;
        for (int y = 0; y < rows; y++) {
            int top = shade(0, y / (float)rows, focus);
            int bottom = shade(0, (y + 1f) / rows, focus);
            for (int x = 0; x < cols; x++) {
                out.addVertex(matrix, x * w, y * h, 0).setColor(top);
                out.addVertex(matrix, x * w, (y + 1) * h, 0).setColor(bottom);
                top = shade((x + 1f) / cols, y / (float)rows, focus);
                bottom = shade((x + 1f) / cols, (y + 1f) / rows, focus);
                out.addVertex(matrix, (x + 1) * w, (y + 1) * h, 0).setColor(bottom);
                out.addVertex(matrix, (x + 1) * w, y * h, 0).setColor(top);
            }
        }
        g.flush();
    }

    private static int shade(float x, float y, float focus) {
        double r = Math.min(1, Math.hypot((x - .5) / .67, (y - .48) / .66));
        return (int)(focus * (166 + 80 * r * r * (2 - r))) << 24;
    }

    private void goals(@Nullable PersonalCard card, float a) {
        if (card == null) {
            text("个人目标", 0, 52, 1.45f, a);
            text("等待目标同步", 0, 82, 1, .72f * a);
            return;
        }
        var rows = card.goals().stream().map(goal -> wrap(goal.text(), 159)).toList();
        String noteText = card.note().replaceFirst("^与旅客互相空手右键。", "");
        var note = wrap(noteText, WIDTH);
        boolean extra = !noteText.isBlank();
        int lines = rows.stream().mapToInt(List::size).sum();
        int gap = Math.clamp((102 - 11 * (lines + (extra ? note.size() : 0))) / rows.size(), 4, 13);
        int y = Math.min(52, 182 - 48 - lines * 11 - (rows.size() - 1) * gap - (extra ? note.size() * 11 : 0));
        float title = fit(card.title(), 1.45f, 112);
        text(card.title(), 0, y, title, a);
        text("个人目标", Math.round((font.width(card.title()) + card.title().length()) * title) + 9, y + 3, 1, a * .84f);
        amount(card.score(), "/ " + PersonalCard.TOTAL, WIDTH, y, a);
        line(0, y + 22, Math.round(WIDTH * motion.enter(now, 90, 420)), 2, .32f * a);
        float fill = motion.enter(now, 85, 430) * card.score() / PersonalCard.TOTAL;
        line(0, y + 22, Math.round(WIDTH * fill), 2, a);
        line(WIDTH * PersonalCard.THRESHOLD / PersonalCard.TOTAL, y + 20, 1, 6, a);
        text("按时到站 · 存活 · 超过 " + PersonalCard.THRESHOLD + " 分", 0, y + 32, 1, .85f * a);
        y += 54;
        if (extra) {
            for (var row : note) {
                if (a > .03f) g.drawString(font, row, 0, y - 5, white(.8f * a), false);
                y += 11;
            }
        }
        boolean next = true;
        for (int i = 0; i < rows.size(); i++) {
            var goal = card.goals().get(i);
            boolean done = goal.earned() == goal.max();
            float alpha = (done || next ? 1 : .73f) * a;
            int height = rows.get(i).size() * 11 + gap;
            if (i < rows.size() - 1) line(6, y + 11, 1, height - 14, .56f * a);
            marker(6, y + 4, done, next && !done, alpha);
            if (!done) next = false;
            right(goal.earned() + " / " + goal.max(), WIDTH, y, .9f, alpha);
            if (alpha > .02f) {
                int dy = 0;
                for (var row : rows.get(i)) {
                    g.drawString(font, row, 18, y + dy, white(alpha), false);
                    dy += 11;
                }
            }
            y += height;
        }
    }

    private void luggage(List<ItemStack> items, int selected, int packed, float a) {
        int used = 0;
        for (int i = 0; i < SIZE; i++) if (!items.get(i).isEmpty()) used++;
        text("随身行李", 0, 0, 1.45f, a);
        amount(used, "/ " + SIZE, WIDTH, 0, a);
        float turn = motion.turn(now, selected);
        int capacity = Math.round(WIDTH * motion.enter(now, 205, 420));
        for (int i = 0; i < SIZE; i++) {
            line(i * 46, 22, Math.min(41, capacity - i * 46), 2, (i < used ? 1 : .32f) * a);
        }
        text("开局能量", 0, 32, 1, .85f * a);
        int cost = Luggage.cost(packed);
        for (int i = 0; i < Luggage.BUDGET; i++) line(41 + i * 7, 33, 5, 5, (i < cost ? 1 : .26f) * a);
        if (used == SIZE) {
            String hint = selected == PassengerInventory.EMPTY_HAND ? "已空手" : "再次点击已选物品可空手";
            text(hint, 0, 128, .92f, .74f * a);
        }
        var summary = new StringJoiner("   ");
        for (var option : Luggage.OPTIONS) {
            if (option.in(packed)) summary.add(option.stack().getHoverName().getString() + " " + option.cost + " 点");
        }
        String label = summary.toString();
        right(label, WIDTH, 32, fit(label, .86f, 159), a * .74f);
        for (int i = 0; i < SIZE; i++) {
            var stack = items.get(i);
            float t = motion.enter(now, 215 + i * 32, 300);
            float alpha = a * t;
            int x = 18 + STEP * i;
            float highlight = motion.highlight(now, i);
            boolean empty = stack.isEmpty();
            if (i > 0) line(x - STEP + 8, 84, STEP - 16, 1, .48f * alpha);
            if (selected == i) {
                push(x, 84, 1);
                g.pose().mulPose(Axis.ZP.rotationDegrees(turn));
                marker(0, 0, false, true, alpha);
                g.pose().popPose();
            } else marker(x, 84, !empty, false, alpha);
            if (empty) center("+", x, 58, 1.45f, .5f * alpha);
            else icon(stack, x - 10 * (1 - t), 63 - Math.round(highlight), 22 + Math.round(4 * highlight), alpha);
            String name = empty ? "空位" : stack.getHoverName().getString();
            float light = empty ? .58f : selected == i ? 1 : .8f + .2f * highlight;
            center(name, x, 95, fit(name, 1, 43), light * alpha);
            int half = Math.min(21, font.width(name) / 2);
            line(x - half, 106, Math.round(2 * half * highlight), 1, .86f * alpha);
            center(Integer.toString(i + 1), x, 111, .8f, .7f * alpha);
        }
    }

    private void journey(double meters, long terminus, int speed, float a) {
        boolean finite = terminus > 0 && terminus != Long.MAX_VALUE;
        double progress = finite ? Math.clamp(meters / terminus, 0, 1) : 0;
        text("列车行程", 0, 0, 1.45f, a);
        if (finite) amount((int)(100 * progress), "%", ROUTE, 0, a);
        else right(speed == 0 ? "停车中" : "行驶中", ROUTE, 3, .9f, a);
        int pos = (int)Math.round(ROUTE * progress);
        int track = Math.round(ROUTE * motion.enter(now, 260, 420));
        line(0, 45, track, 2, .39f * a);
        line(0, 45, Math.min(pos, track), 2, a);
        float coast = motion.enter(now, 245, 440);
        locomotive(Math.clamp(pos - 52, 0, ROUTE - 56) - Math.round(33 * (1 - coast)), 32, a * coast);
        marker(0, 46, true, false, a);
        marker(ROUTE, 46, progress >= 1, false, a * motion.enter(now, 470, 150));
        text("始发站", 0, 55, 1, .86f * a);
        if (finite) {
            marker(ROUTE / 2, 46, true, false, (progress >= .5 ? 1 : .45f) * a);
            center("半程", ROUTE / 2, 55, 1, .85f * a);
            right("终点站", ROUTE, 55, 1, .86f * a);
        }
        text("当前车速", 0, 86, 1, .86f * a);
        text(Integer.toString(speed), 0, 101, 1.68f, a);
        text("km/h", Math.round(font.width(Integer.toString(speed)) * 1.68f) + 4, 108, .84f, .84f * a);
        right(finite ? "距终点" : "已行驶", ROUTE, 86, 1, .86f * a);
        double distance = finite ? Math.max(0, terminus - meters) : meters;
        boolean km = distance >= 1000;
        right(km ? "km" : "m", ROUTE, 108, .84f, .84f * a);
        right(km ? String.format(Locale.ROOT, "%.1f", distance / 1000) : Long.toString(Math.round(distance)),
                ROUTE - (km ? 15 : 10), 101, 1.68f, a);
    }

    private void locomotive(int x, int y, float a) {
        for (int i = 0; i < 3; i++, x += 19) {
            int width = i == 2 ? 12 : 17;
            line(x, y, width, 2, a);
            line(x, y + 5, width, 3, a);
            for (int j = 0; j < width; j += 4) line(x + j, y + 2, 1, 3, a);
            if (i == 2) {
                line(x + 3, y - 2, 5, 2, a);
                line(x + 11, y + 1, 2, 2, a);
                line(x + 13, y + 3, 2, 2, a);
                line(x + 12, y + 5, 5, 3, a);
            }
            line(x + 2, y + 8, 3, 2, a);
            line(x + 11, y + 8, 3, 2, a);
            if (i < 2) line(x + 17, y + 6, 2, 1, a);
        }
    }

    private void details(ItemStack stack, int slot, Boarding boarding, float a) {
        if (stack.isEmpty() || a <= .02f) return;
        right("0" + (slot + 1) + " / 0" + SIZE, ROUTE, 0, .9f, a * .76f);
        icon(stack, 19, 49, 38, a);
        String name = stack.getHoverName().getString();
        text(name, 51, 35, fit(name, 1.4f, ROUTE - 51), a);
        String origin = "途中拾取";
        if (boarding.localOrigin(stack)) {
            origin = "房间配发";
            for (var option : Luggage.OPTIONS) {
                if (stack.is(option.stack().getItem())) origin = "开局携带  ·  " + option.cost + " 点能量";
            }
        }
        text(origin, 51, 55, 1, a * .88f);
        var tooltip = Screen.getTooltipFromItem(Minecraft.getInstance(), stack);
        if (tooltip.size() == 1 && stack.getUseAnimation() == UseAnim.DRINK) {
            text("长按使用键饮用", 0, 80, 1, a * .92f);
        }
        int y = 80;
        for (int i = 1; i < tooltip.size(); i++) {
            String line = tooltip.get(i).getString();
            if (line.isBlank()) continue;
            for (var row : wrap(line, ROUTE)) {
                if (y > 148) return;
                g.drawString(font, row, 0, y, white(a * .92f), false);
                y += 12;
            }
        }
    }

    private List<FormattedCharSequence> wrap(String s, int width) {
        return font.split(Component.literal(s), width);
    }

    private float fit(String s, float size, int max) {
        return Math.min(size, max / (float)Math.max(1, font.width(s)));
    }

    private void push(float x, float y, float size) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size, size, 1);
    }

    private int white(float a) { return 0xffffff | (Math.round(a * 255) << 24); }

    private void text(String s, float x, int y, float size, float a) {
        if (a < .02f) return;
        push(x, y, size);
        if (size >= 1.3f && s.codePoints().anyMatch(c -> c > 127)) {
            g.drawString(font, Component.literal(s).withStyle(ChatFormatting.BOLD), 0, 0, white(a), false);
        } else g.drawString(font, s, 0, 0, white(a), false);
        g.pose().popPose();
    }

    private void center(String s, int x, int y, float size, float a) {
        text(s, x - font.width(s) * size / 2, y, size, a);
    }

    private void right(String s, int x, int y, float size, float a) {
        text(s, x - font.width(s) * size, y, size, a);
    }

    private void amount(int n, String suffix, int x, int y, float a) {
        right(suffix, x, y + 4, .94f, .78f * a);
        right(Integer.toString(n), x - font.width(suffix) - 3, y, 1.5f, a);
    }

    private void line(int x, int y, int w, int h, float a) {
        if (a > .01f && w > 0 && h > 0) g.fill(x, y, x + w, y + h, white(a));
    }

    private void marker(int x, int y, boolean full, boolean wheel, float a) {
        if (a < .02f) return;
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        if (wheel) {
            g.innerBlit(WHEEL, x - 6, x + 6, y - 6, y + 6, 0,
                    0, 96f / 717, 166f / 264, 262f / 264, 1, 1, 1, a);
        } else if (full) {
            line(x - 2, y - 3, 4, 6, a);
            line(x - 3, y - 2, 1, 4, a);
            line(x + 2, y - 2, 1, 4, a);
        } else {
            g.innerBlit(SYMBOLS, x - 3, x + 3, y - 3, y + 3, 0, 5f / 6, 1, 0, 1, 1, 1, 1, a);
        }
        RenderSystem.disableBlend();
    }

    private void icon(ItemStack stack, float x, int y, int size, float a) {
        if (a < .02f) return;
        g.flush();
        push(x - size / 2f, y - size / 2f, size / 16f);
        RenderSystem.setShaderColor(1, 1, 1, a);
        if (sampler != 0) GL33C.glBindSampler(0, originalSampler);
        g.renderItem(stack, 0, 0);
        g.flush();
        if (sampler != 0) GL33C.glBindSampler(0, sampler);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        g.pose().popPose();
    }
}
