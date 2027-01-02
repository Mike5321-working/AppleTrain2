package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.config.ClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;

import java.util.List;

/** Left-anchored monochrome railway UI in the {@link PassengerView} 640 x 360 design coordinate system. */
final class PlayerInteractionView {
    private static final ResourceLocation WHEEL = AppleTrainMod.id("startup/atlas.png");
    private static final ResourceLocation SYMBOLS = AppleTrainMod.id("textures/gui/title/symbols.png");

    private static final int LEFT = 36;
    private static final int PANEL_WIDTH = 220;
    private static final int HEADER_Y = 48;
    private static final int LIST_TOP = 114;
    private static final int LIST_TOP_COMPACT = 108;
    private static final int ROW_STEP = 34;
    private static final int ROW_STEP_COMPACT = 27;
    private static final int RAIL_X = 9;
    private static final int LABEL_X = 24;
    private static final int DETAIL_Y = 256;
    private static final int FOOTER_Y = 326;
    private static final int ALERT_RGB = 0xF5DEC0;

    private final InteractionMotion motion;
    private final Font font = Minecraft.getInstance().font;
    private float scale, y0, panelX;
    private GuiGraphics g;
    private long now;
    private int sampler, originalSampler;

    PlayerInteractionView(InteractionMotion motion) {
        this.motion = motion;
    }

    private static int listTop(int count) {
        return count > 4 ? LIST_TOP_COMPACT : LIST_TOP;
    }

    private static int rowStep(int count) {
        return count > 4 ? ROW_STEP_COMPACT : ROW_STEP;
    }

    // Vanilla's nearest sampling drops entire strokes of Chinese glyphs at fractional scales.
    // A local sampler leaves the shared Minecraft glyph textures unchanged.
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

    int hit(double mouseX, double mouseY, int count) {
        if (scale <= 0 || count <= 0) return -1;
        double localX = mouseX / scale - panelX;
        double localY = (mouseY - y0) / scale;
        if (localX < -10 || localX > PANEL_WIDTH + 10) return -1;
        double relY = localY - (listTop(count) - 4);
        if (relY < 0) return -1;
        int index = (int) Math.floor(relY / rowStep(count));
        return index >= 0 && index < count ? index : -1;
    }

    boolean inPanel(double mouseX, double mouseY) {
        if (scale <= 0) return false;
        double localX = mouseX / scale - panelX;
        double localY = (mouseY - y0) / scale;
        return localX >= -22 && localX <= PANEL_WIDTH + 24 && localY >= 32 && localY <= 346;
    }

    void render(GuiGraphics graphics, long time, boolean fromHold, Component headerTitle, Component targetLine,
                @Nullable String badge, PlayerInteractionScreen.Action[] actions, @Nullable String[] statusBadges,
                Component detailHeader, Component controlsHint) {
        g = graphics;
        now = time;
        boolean animateWheel = !ClientConfig.isScreenShakeDisabled();
        motion.advanceWheel(now, animateWheel);
        leftBackdrop(fromHold ? Math.max(.45f * motion.fade(now, 240), motion.focus(now)) : motion.focus(now));
        filterText();
        try {
            panel(fromHold, headerTitle, targetLine, badge, actions, statusBadges, detailHeader, controlsHint);
            g.flush();
        } finally {
            if (sampler != 0) GL33C.glBindSampler(0, originalSampler);
            g = null;
        }
    }

    private void panel(boolean fromHold, Component headerTitle, Component targetLine, @Nullable String badge,
                       PlayerInteractionScreen.Action[] actions, @Nullable String[] statusBadges,
                       Component detailHeader, Component controlsHint) {
        scale = Math.min(g.guiWidth() / 640f, g.guiHeight() / 360f);
        y0 = (g.guiHeight() - scale * 360f) / 2f;

        float fade = motion.fade(now, 190);
        float exitShift = -22f * motion.slideOut(now);
        float headerEnter = fromHold ? 1f : motion.enter(now, 0, 410);
        float listEnter = motion.enter(now, fromHold ? 0 : 70, 390);
        float detailEnter = motion.enter(now, fromHold ? 110 : 165, 400);
        float footerEnter = motion.enter(now, fromHold ? 155 : 210, 360);

        panelX = LEFT - 28f * (1f - listEnter) + exitShift;

        g.pose().pushPose();
        g.pose().translate(0, y0, 0);
        g.pose().scale(scale, scale, 1);

        // Header section
        push(LEFT - 28f * (1f - headerEnter) + exitShift, HEADER_Y, 1);
        renderHeader(fromHold, headerTitle, targetLine, badge, actions.length, headerEnter * fade);
        g.pose().popPose();

        // Vertical railway action list
        push(panelX, listTop(actions.length), 1);
        renderActionList(actions, statusBadges, listEnter * fade);
        g.pose().popPose();

        // Action detail / feedback section
        push(LEFT - 22f * (1f - detailEnter) + exitShift, DETAIL_Y, 1);
        renderDetails(actions, detailHeader, detailEnter * fade);
        g.pose().popPose();

        // Footer control hint
        push(LEFT - 16f * (1f - footerEnter) + exitShift, FOOTER_Y, 1);
        String controls = controlsHint.getString();
        text(controls, 0, 0, fit(controls, .92f, PANEL_WIDTH + 68), .66f * footerEnter * fade);
        g.pose().popPose();

        g.pose().popPose();
    }

    private void renderHeader(boolean fromHold, Component headerTitle, Component targetLine,
                              @Nullable String badge, int count, float a) {
        if (a <= .02f) return;
        String heading = headerTitle.getString();
        text(heading, 0, 0, fit(heading, 1.45f, PANEL_WIDTH - 64), a);
        float counterAlpha = fromHold ? motion.enter(now, 20, 260) * a : a;
        String current = String.format("%02d", motion.selected + 1);
        String total = String.format("/ %02d", count);
        right(total, PANEL_WIDTH, 4, .94f, .76f * counterAlpha);
        right(current, PANEL_WIDTH - font.width(total) - 3, 0, 1.45f, counterAlpha);

        int barWidth = fromHold ? PANEL_WIDTH : Math.round(PANEL_WIDTH * motion.enter(now, 65, 390));
        line(0, 22, barWidth, 2, .30f * a);
        float targetProgress = count <= 0 ? 0f : Mth.clamp((motion.wheelSlot() + 1f) / count, 0f, 1f);
        float progress = fromHold ? Mth.lerp(motion.enter(now, 0, 260), 1f, targetProgress) : targetProgress;
        line(0, 22, Math.min(barWidth, Math.round(PANEL_WIDTH * progress)), 2, a);

        String targetText = targetLine.getString();
        if (badge != null && !badge.isBlank()) {
            int badgeMax = 76;
            float badgeScale = fit(badge, .84f, badgeMax);
            int badgeWidth = Math.round(font.width(badge) * badgeScale);
            right(badge, PANEL_WIDTH, 32, badgeScale, .68f * counterAlpha);
            text(targetText, 0, 31, fit(targetText, .96f, PANEL_WIDTH - badgeWidth - 10), .88f * a);
        } else {
            text(targetText, 0, 31, fit(targetText, .96f, PANEL_WIDTH), .88f * a);
        }
    }

    private void renderActionList(PlayerInteractionScreen.Action[] actions, @Nullable String[] statusBadges, float a) {
        if (a <= .02f || actions.length == 0) return;
        int step = rowStep(actions.length);

        // Draw segmented vertical rail between stops, echoing PassengerView's horizontal track segments.
        for (int i = 0; i < actions.length - 1; i++) {
            float segEnter = motion.enter(now, 120 + i * 38, 300);
            int yStart = i * step + 18;
            int fullLen = Math.max(4, step - 12);
            int len = Math.round(fullLen * segEnter);
            line(RAIL_X, yStart, 1, len, .42f * a * segEnter);
        }

        // Draw each action stop.
        for (int i = 0; i < actions.length; i++) {
            float rowEnter = motion.enter(now, 90 + i * 38, 330);
            float rowAlpha = a * rowEnter;
            if (rowAlpha <= .02f) continue;

            int nodeY = i * step + 12;
            float slide = -18f * (1f - rowEnter);
            float dist = Math.abs(motion.wheelSlot() - i);
            float focus = 1f - smoothRange(dist, 0f, .78f);
            float highlight = motion.highlight(now, i);

            // Hollow stop marker stays strictly aligned on RAIL_X and yields smoothly to the spoked wheel.
            float ringAlpha = smoothRange(dist, .24f, .52f);
            if (ringAlpha > .02f) {
                float ringScale = Mth.lerp(ringAlpha, .68f, 1f);
                push(RAIL_X, nodeY, ringScale);
                hollowMarker(0, 0, 3, .72f * rowAlpha * ringAlpha);
                g.pose().popPose();
            }

            String statusBadge = statusBadges != null && i < statusBadges.length ? statusBadges[i] : null;
            int badgeReserve = 38;
            if (statusBadge != null && !statusBadge.isBlank()) {
                float badgeScale = fit(statusBadge, .82f, 64);
                int badgeW = Math.round(font.width(statusBadge) * badgeScale);
                int badgeX = PANEL_WIDTH - 22 - badgeW + Math.round(slide * .5f);
                badgeReserve = 28 + badgeW + 8;
                int tintColor = (ALERT_RGB & 0xFFFFFF) | (Mth.clamp(Math.round(.95f * rowAlpha * 255f), 0, 255) << 24);
                g.fill(badgeX - 4, nodeY - 5, badgeX + badgeW + 4, nodeY + 5,
                        Mth.clamp(Math.round(.48f * rowAlpha * 255f), 0, 255) << 24);
                g.fill(badgeX - 4, nodeY - 5, badgeX - 3, nodeY + 5, tintColor);
                push(badgeX, nodeY - 3, badgeScale);
                g.drawString(font, statusBadge, 0, 0, tintColor, false);
                g.pose().popPose();
            }

            float labelX = LABEL_X + slide + 6f * focus;
            String label = actions[i].label().getString();
            float labelScale = fit(label, 1.10f, Math.max(40, PANEL_WIDTH - LABEL_X - badgeReserve));
            float labelLight = Mth.lerp(focus, .68f, 1f);
            text(label, labelX, nodeY - 5, labelScale, labelLight * rowAlpha);

            // Animated hover/selection underline, identical to PassengerView's slot underline.
            int underlineW = Math.round(font.width(label) * labelScale);
            if (highlight > .01f) {
                line(Math.round(labelX), nodeY + 7, Math.round(underlineW * highlight), 1, .86f * rowAlpha);
            }

            // Right-aligned stop number (01..05).
            String num = String.format("%02d", i + 1);
            float numLight = Mth.lerp(focus, .42f, .92f);
            right(num, PANEL_WIDTH + Math.round(slide * .5f), nodeY - 4, .84f, numLight * rowAlpha);
        }

        // Rolling spoked train wheel gliding along the vertical rail.
        float wheelAlpha = a * motion.enter(now, 95, 310);
        if (wheelAlpha > .02f) {
            float wheelY = 12f + motion.wheelSlot() * step;
            push(RAIL_X, wheelY, 1);
            if (!ClientConfig.isScreenShakeDisabled()) {
                g.pose().mulPose(Axis.ZP.rotationDegrees(motion.wheelAngle()));
            }
            wheel(0, 0, 6, wheelAlpha);
            g.pose().popPose();
        }
    }

    private void renderDetails(PlayerInteractionScreen.Action[] actions, Component detailHeader, float a) {
        if (a <= .02f || actions.length == 0) return;

        text(detailHeader.getString(), 0, 0, 1f, .92f * a);
        PlayerInteractionScreen.Action current = actions[Mth.clamp(motion.selected, 0, actions.length - 1)];
        right(current.label().getString(), PANEL_WIDTH, 0, .90f, .76f * a);
        int dividerWidth = Math.round(PANEL_WIDTH * motion.enter(now, 200, 360));
        line(0, 14, dividerWidth, 1, .44f * a);

        if (motion.feedback != null) {
            float in = motion.incoming(now);
            float pulse = motion.feedbackPulse(now);
            float contentAlpha = a * in;
            push(0, 22 + 4f * (1f - in), 1);
            List<FormattedCharSequence> rows = wrap(motion.feedback.getString(), PANEL_WIDTH - 10);
            int barHeight = Math.max(10, Math.min(rows.size(), 3) * 11 - 2);
            line(0, 0, 2, barHeight, Mth.clamp(.76f + .24f * pulse, 0f, 1f) * contentAlpha);
            int y = 0;
            for (int i = 0; i < Math.min(rows.size(), 3); i++) {
                if (contentAlpha > .03f) {
                    g.drawString(font, rows.get(i), 8, y, white(.96f * contentAlpha), false);
                }
                y += 11;
            }
            g.pose().popPose();
            return;
        }

        float out = motion.outgoing(now);
        if (motion.previous >= 0 && motion.previous < actions.length && out > .02f) {
            push(0, 22 - 3f * (1f - out), 1);
            renderDescription(actions[motion.previous].description(), a * out);
            g.pose().popPose();
        }
        float in = motion.incoming(now);
        if (in > .02f) {
            push(0, 22 + 4f * (1f - in), 1);
            renderDescription(current.description(), a * in);
            g.pose().popPose();
        }
    }

    private void renderDescription(Component description, float a) {
        if (a <= .03f) return;
        int y = 0;
        for (FormattedCharSequence row : wrap(description.getString(), PANEL_WIDTH)) {
            if (y > 36) return;
            g.drawString(font, row, 0, y, white(.86f * a), false);
            y += 11;
        }
    }

    /**
     * Left-weighted atmospheric vignette matching PassengerView's soft shader-free mesh,
     * keeping the left typography legible while leaving the target player on the right clear.
     */
    private void leftBackdrop(float focus) {
        if (focus <= .01f) return;
        var matrix = g.pose().last().pose();
        var out = g.bufferSource().getBuffer(RenderType.gui());
        int cols = 32, rows = 18;
        float w = g.guiWidth() / (float) cols, h = g.guiHeight() / (float) rows;
        for (int y = 0; y < rows; y++) {
            float ny0 = y / (float) rows;
            float ny1 = (y + 1f) / rows;
            int top = backdropShade(0f, ny0, focus);
            int bottom = backdropShade(0f, ny1, focus);
            for (int x = 0; x < cols; x++) {
                out.addVertex(matrix, x * w, y * h, 0).setColor(top);
                out.addVertex(matrix, x * w, (y + 1) * h, 0).setColor(bottom);
                float nx1 = (x + 1f) / cols;
                top = backdropShade(nx1, ny0, focus);
                bottom = backdropShade(nx1, ny1, focus);
                out.addVertex(matrix, (x + 1) * w, (y + 1) * h, 0).setColor(bottom);
                out.addVertex(matrix, (x + 1) * w, y * h, 0).setColor(top);
            }
        }
        g.flush();
    }

    private static int backdropShade(float nx, float ny, float focus) {
        // Strong cinema veil behind the left panel (nx 0..0.34), tapering softly across the center
        // so the player being spoken to stays clearly visible in the blurred scene.
        float leftVeil = 1f - smoothRange(nx, .26f, .68f);
        float verticalEdge = (float) Math.pow(Math.abs(ny - .5f) * 2f, 2.0);
        float alpha = focus * (28f + 178f * leftVeil + 36f * verticalEdge);
        return Mth.clamp(Math.round(alpha), 0, 232) << 24;
    }

    private static int previewSampler;

    /** Subtle left-edge hold-progress preview while the player holds F before the menu opens. */
    public static void renderHoldPreview(GuiGraphics graphics, Component headerTitle, Component targetLine,
                                         Component holdHint, float progress) {
        if (progress <= .01f) return;
        float eased = InteractionMotion.glide(Mth.clamp(progress, 0f, 1f));
        float scale = Math.min(graphics.guiWidth() / 640f, graphics.guiHeight() / 360f);
        float y0 = (graphics.guiHeight() - scale * 360f) / 2f;
        Font font = Minecraft.getInstance().font;

        // Soft left-edge preview shade anticipating the full panel opening.
        var matrix = graphics.pose().last().pose();
        var out = graphics.bufferSource().getBuffer(RenderType.gui());
        float shadeW = graphics.guiWidth() * .42f;
        int leftCol = Mth.clamp(Math.round(96f * eased), 0, 255) << 24;
        int h = graphics.guiHeight();
        out.addVertex(matrix, 0, 0, 0).setColor(leftCol);
        out.addVertex(matrix, 0, h, 0).setColor(leftCol);
        out.addVertex(matrix, shadeW, h, 0).setColor(0);
        out.addVertex(matrix, shadeW, 0, 0).setColor(0);
        graphics.flush();

        int savedSampler = 0;
        boolean boundSampler = false;
        if (GL.getCapabilities().OpenGL33 || GL.getCapabilities().GL_ARB_sampler_objects) {
            if (previewSampler == 0) {
                previewSampler = GL33C.glGenSamplers();
                GL33C.glSamplerParameteri(previewSampler, GL33C.GL_TEXTURE_MIN_FILTER, GL33C.GL_LINEAR);
                GL33C.glSamplerParameteri(previewSampler, GL33C.GL_TEXTURE_MAG_FILTER, GL33C.GL_NEAREST);
            }
            savedSampler = GL33C.glGetIntegeri(GL33C.GL_SAMPLER_BINDING, 0);
            GL33C.glBindSampler(0, previewSampler);
            boundSampler = true;
        }

        try {
            float slideX = LEFT - 28f * (1f - eased);
            graphics.pose().pushPose();
            graphics.pose().translate(0, y0, 0);
            graphics.pose().scale(scale, scale, 1);
            graphics.pose().translate(slideX, HEADER_Y, 0);

            int whiteMain = 0xFFFFFF | (Mth.clamp(Math.round(255f * eased), 0, 255) << 24);
            int whiteSub = 0xFFFFFF | (Mth.clamp(Math.round(218f * eased), 0, 255) << 24);
            int whiteTrack = 0xFFFFFF | (Mth.clamp(Math.round(80f * eased), 0, 255) << 24);

            String heading = headerTitle.getString();
            float headingScale = Math.min(1.45f, (PANEL_WIDTH - 20f) / Math.max(1, font.width(heading)));
            graphics.pose().pushPose();
            graphics.pose().scale(headingScale, headingScale, 1);
            Component headingComp = heading.codePoints().anyMatch(c -> c > 127)
                    ? Component.literal(heading).withStyle(ChatFormatting.BOLD)
                    : Component.literal(heading);
            graphics.drawString(font, headingComp, 0, 0, whiteMain, false);
            graphics.pose().popPose();

            // Horizontal railway progress track filling left-to-right during the hold.
            graphics.fill(0, 22, PANEL_WIDTH, 24, whiteTrack);
            int filled = Math.round(PANEL_WIDTH * Mth.clamp(progress, 0f, 1f));
            if (filled > 0) {
                graphics.fill(0, 22, filled, 24, whiteMain);
            }
            // Small node dot at the leading edge of the progress bar.
            if (filled >= 2) {
                graphics.fill(filled - 2, 20, filled + 2, 26, whiteMain);
            }

            String target = targetLine.getString();
            float targetScale = Math.min(.96f, PANEL_WIDTH / (float) Math.max(1, font.width(target)));
            graphics.pose().pushPose();
            graphics.pose().translate(0, 31, 0);
            graphics.pose().scale(targetScale, targetScale, 1);
            graphics.drawString(font, target, 0, 0, whiteSub, false);
            graphics.pose().popPose();

            String hint = holdHint.getString();
            float hintScale = Math.min(.92f, PANEL_WIDTH / (float) Math.max(1, font.width(hint)));
            graphics.pose().pushPose();
            graphics.pose().translate(0, 47, 0);
            graphics.pose().scale(hintScale, hintScale, 1);
            int whiteHint = 0xFFFFFF | (Mth.clamp(Math.round(176f * eased), 0, 255) << 24);
            graphics.drawString(font, hint, 0, 0, whiteHint, false);
            graphics.pose().popPose();

            graphics.pose().popPose();
            graphics.flush();
        } finally {
            if (boundSampler) {
                GL33C.glBindSampler(0, savedSampler);
            }
        }
    }

    private static float smoothRange(float value, float start, float end) {
        return InteractionMotion.smooth(Mth.clampedMap(value, start, end, 0f, 1f));
    }

    private List<FormattedCharSequence> wrap(String s, int width) {
        return font.split(Component.literal(s), width);
    }

    private float fit(String s, float size, int max) {
        return Math.min(size, max / (float) Math.max(1, font.width(s)));
    }

    private void push(float x, float y, float size) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size, size, 1);
    }

    private static int white(float a) {
        return 0xFFFFFF | (Mth.clamp(Math.round(a * 255f), 0, 255) << 24);
    }

    private void text(String s, float x, int y, float size, float a) {
        if (a < .02f) return;
        push(x, y, size);
        if (size >= 1.3f && s.codePoints().anyMatch(c -> c > 127)) {
            g.drawString(font, Component.literal(s).withStyle(ChatFormatting.BOLD), 0, 0, white(a), false);
        } else {
            g.drawString(font, s, 0, 0, white(a), false);
        }
        g.pose().popPose();
    }

    private void right(String s, int x, int y, float size, float a) {
        text(s, x - font.width(s) * size, y, size, a);
    }

    private void line(int x, int y, int w, int h, float a) {
        if (a > .01f && w > 0 && h > 0) {
            g.fill(x, y, x + w, y + h, white(a));
        }
    }

    private void wheel(int x, int y, int radius, float a) {
        if (a < .02f) return;
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.innerBlit(WHEEL, x - radius, x + radius, y - radius, y + radius, 0,
                0, 96f / 717, 166f / 264, 262f / 264, 1, 1, 1, a);
        RenderSystem.disableBlend();
    }

    private void hollowMarker(int x, int y, int radius, float a) {
        if (a < .02f) return;
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.innerBlit(SYMBOLS, x - radius, x + radius, y - radius, y + radius, 0,
                5f / 6, 1, 0, 1, 1, 1, 1, a);
        RenderSystem.disableBlend();
    }
}
