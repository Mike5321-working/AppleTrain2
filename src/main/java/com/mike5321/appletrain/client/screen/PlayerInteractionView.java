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
import net.minecraft.world.item.ItemStack;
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
    private static final int LIST_TOP_SIX = 104;
    private static final int ROW_STEP = 34;
    private static final int ROW_STEP_COMPACT = 27;
    private static final int ROW_STEP_SIX = 23;
    private static final int RAIL_X = 9;
    private static final int LABEL_X = 24;
    private static final int DETAIL_Y = 256;
    private static final int FOOTER_Y = 326;
    private static final int ALERT_RGB = 0xF5DEC0;

    private final InteractionMotion motion;
    private final Font font = Minecraft.getInstance().font;
    private float scale, y0, panelX;
    private int lastListTop = LIST_TOP_COMPACT;
    private int lastRowStep = ROW_STEP_COMPACT;
    private int lastScrollOffset;
    private int lastVisibleCount;
    private GuiGraphics g;
    private long now;
    private int sampler, originalSampler;

    PlayerInteractionView(InteractionMotion motion) {
        this.motion = motion;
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

    int hit(double mouseX, double mouseY, int totalCount) {
        if (scale <= 0 || totalCount <= 0 || lastVisibleCount <= 0) return -1;
        double localX = mouseX / scale - panelX;
        double localY = (mouseY - y0) / scale;
        if (localX < -10 || localX > PANEL_WIDTH + 10) return -1;
        double relY = localY - (lastListTop - 4);
        if (relY < 0) return -1;
        int visibleIndex = (int) Math.floor(relY / lastRowStep);
        if (visibleIndex < 0 || visibleIndex >= lastVisibleCount) return -1;
        int actual = lastScrollOffset + visibleIndex;
        return actual >= 0 && actual < totalCount ? actual : -1;
    }

    boolean inPanel(double mouseX, double mouseY) {
        if (scale <= 0) return false;
        double localX = mouseX / scale - panelX;
        double localY = (mouseY - y0) / scale;
        return localX >= -22 && localX <= PANEL_WIDTH + 24 && localY >= 32 && localY <= 346;
    }

    void render(GuiGraphics graphics, long time, boolean fromHold, boolean subMenu,
                Component headerTitle, Component targetLine, @Nullable String badge,
                List<PlayerInteractionScreen.MenuEntry> entries, int scrollOffset, int maxVisible,
                Component detailHeader, Component controlsHint) {
        g = graphics;
        now = time;
        boolean animateWheel = !ClientConfig.isScreenShakeDisabled();
        motion.advanceWheel(now, animateWheel);
        leftBackdrop(fromHold ? Math.max(.45f * motion.fade(now, 240), motion.focus(now)) : motion.focus(now));
        filterText();
        try {
            panel(fromHold, subMenu, headerTitle, targetLine, badge, entries, scrollOffset, maxVisible, detailHeader, controlsHint);
            g.flush();
        } finally {
            if (sampler != 0) GL33C.glBindSampler(0, originalSampler);
            g = null;
        }
    }

    private void panel(boolean fromHold, boolean subMenu, Component headerTitle, Component targetLine,
                       @Nullable String badge, List<PlayerInteractionScreen.MenuEntry> entries,
                       int scrollOffset, int maxVisible, Component detailHeader, Component controlsHint) {
        scale = Math.min(g.guiWidth() / 640f, g.guiHeight() / 360f);
        y0 = (g.guiHeight() - scale * 360f) / 2f;

        float fade = motion.fade(now, 190);
        float exitShift = -22f * motion.slideOut(now);
        float headerEnter = fromHold && !subMenu ? 1f : motion.enter(now, 0, 410);
        float listEnter = subMenu
                ? motion.pageEnter(now, 0, 260) * motion.enter(now, 0, 240)
                : motion.enter(now, fromHold ? 0 : 70, 390) * motion.pageEnter(now, 0, 220);
        float detailEnter = motion.enter(now, fromHold ? 110 : 165, 400);
        float footerEnter = motion.enter(now, fromHold ? 155 : 210, 360);

        boolean denseSix = !subMenu && maxVisible >= 6 && entries.size() >= 6;
        boolean compact = subMenu || entries.size() > 4;
        lastListTop = denseSix ? LIST_TOP_SIX : compact ? LIST_TOP_COMPACT : LIST_TOP;
        lastRowStep = denseSix ? ROW_STEP_SIX : compact ? ROW_STEP_COMPACT : ROW_STEP;
        lastScrollOffset = scrollOffset;
        lastVisibleCount = Math.min(maxVisible, Math.max(0, entries.size() - scrollOffset));
        panelX = LEFT - 28f * (1f - listEnter) + exitShift;

        g.pose().pushPose();
        g.pose().translate(0, y0, 0);
        g.pose().scale(scale, scale, 1);

        // Header section
        push(LEFT - 28f * (1f - headerEnter) + exitShift, HEADER_Y, 1);
        renderHeader(fromHold && !subMenu, headerTitle, targetLine, badge, entries.size(), headerEnter * fade);
        g.pose().popPose();

        // Vertical railway action list
        push(panelX, lastListTop, 1);
        renderActionList(entries, scrollOffset, maxVisible, subMenu, lastRowStep, denseSix, listEnter * fade);
        g.pose().popPose();

        // Action detail / feedback section
        push(LEFT - 22f * (1f - detailEnter) + exitShift, DETAIL_Y, 1);
        renderDetails(entries, detailHeader, detailEnter * fade);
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
        int displayIndex = count <= 0 ? 0 : Mth.clamp(motion.selected + 1, 1, count);
        String current = String.format("%02d", displayIndex);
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

    private void renderActionList(List<PlayerInteractionScreen.MenuEntry> entries, int scrollOffset, int maxVisible,
                                  boolean subMenu, int rowStep, boolean denseSix, float a) {
        if (a <= .02f || entries.isEmpty()) return;

        int visibleCount = Math.min(maxVisible, Math.max(0, entries.size() - scrollOffset));
        if (visibleCount <= 0) return;

        int markerYOffset = (subMenu || denseSix) ? 10 : 12;

        // Subtle rail continuation indicators when the sub-menu scrolls.
        if (scrollOffset > 0) {
            text("▲", RAIL_X - 2.5f, -9, .62f, .52f * a);
        }
        if (scrollOffset + visibleCount < entries.size()) {
            text("▼", RAIL_X - 2.5f, (visibleCount - 1) * rowStep + markerYOffset + 10, .62f, .52f * a);
        }

        // Draw segmented vertical rail between visible stops, echoing PassengerView's track segments.
        for (int v = 0; v < visibleCount - 1; v++) {
            float segEnter = subMenu
                    ? motion.pageEnter(now, 45 + v * 28, 220)
                    : motion.enter(now, 120 + v * 38, 300);
            int yStart = v * rowStep + markerYOffset + 6;
            int fullLen = Math.max(4, rowStep - 12);
            int len = Math.round(fullLen * segEnter);
            line(RAIL_X, yStart, 1, len, .42f * a * segEnter);
        }

        // Draw each visible stop.
        for (int v = 0; v < visibleCount; v++) {
            int i = scrollOffset + v;
            PlayerInteractionScreen.MenuEntry entry = entries.get(i);
            float rowEnter = subMenu
                    ? motion.pageEnter(now, 25 + v * 28, 230)
                    : motion.enter(now, 90 + v * 38, 330);
            float rowAlpha = a * rowEnter;
            if (rowAlpha <= .02f) continue;

            int nodeY = v * rowStep + markerYOffset;
            float slide = -18f * (1f - rowEnter);
            float dist = Math.abs(motion.wheelSlot() - i);
            float focus = 1f - smoothRange(dist, 0f, .78f);
            float highlight = motion.highlight(now, i);

            // Hollow stop marker stays strictly aligned on RAIL_X and yields smoothly to the spoked wheel.
            float ringAlpha = smoothRange(dist, .24f, .52f);
            if (ringAlpha > .02f) {
                float ringScale = Mth.lerp(ringAlpha, .68f, 1f);
                push(RAIL_X, nodeY, ringScale);
                hollowMarker(0, 0, 3, (entry.accent() ? .96f : .72f) * rowAlpha * ringAlpha);
                g.pose().popPose();
            }

            float rowBaseX = LABEL_X + slide + 6f * focus;
            boolean hasIcon = entry.icon() != null && !entry.icon().isEmpty();
            float textStartX = hasIcon ? rowBaseX + 16f : rowBaseX;

            if (hasIcon) {
                renderItemIcon(entry.icon(), rowBaseX, nodeY - 6f);
            }

            int rightX = PANEL_WIDTH + Math.round(slide * .5f);
            int rightReserve;
            if (!subMenu) {
                // Root menu: show optional warm status pill beside stop number (01..05).
                String statusBadge = entry.tag();
                rightReserve = 38;
                if (statusBadge != null && !statusBadge.isBlank()) {
                    float badgeScale = fit(statusBadge, .82f, 64);
                    int badgeW = Math.round(font.width(statusBadge) * badgeScale);
                    int badgeX = PANEL_WIDTH - 22 - badgeW + Math.round(slide * .5f);
                    rightReserve = 28 + badgeW + 8;
                    int tintColor = tint(ALERT_RGB, .95f * rowAlpha);
                    g.fill(badgeX - 4, nodeY - 5, badgeX + badgeW + 4, nodeY + 5,
                            Mth.clamp(Math.round(.48f * rowAlpha * 255f), 0, 255) << 24);
                    g.fill(badgeX - 4, nodeY - 5, badgeX - 3, nodeY + 5, tintColor);
                    coloredText(statusBadge, badgeX, nodeY - 3, badgeScale, tintColor);
                }
                String num = String.format("%02d", i + 1);
                float numLight = Mth.lerp(focus, .42f, .92f);
                right(num, rightX, nodeY - 4, .84f, numLight * rowAlpha);
            } else {
                // Sub-menu: show category/status tag or stop index on right edge.
                String rightLabel = entry.tag() != null && !entry.tag().isBlank()
                        ? entry.tag()
                        : String.format("%02d", i + 1);
                float rightScale = entry.tag() != null && !entry.tag().isBlank() ? .78f : .84f;
                int rightWidth = Math.round(font.width(rightLabel) * rightScale);
                rightReserve = rightWidth + (entry.accent() && entry.tag() != null ? 14 : 10);
                if (entry.accent() && entry.tag() != null && !entry.tag().isBlank()) {
                    int tagLeft = rightX - rightWidth - 6;
                    int tagTop = nodeY - 6;
                    int tagBottom = nodeY + 5;
                    g.fill(tagLeft, tagTop, rightX, tagBottom, white(.12f * rowAlpha));
                    g.fill(tagLeft, tagTop, tagLeft + 1, tagBottom, tint(ALERT_RGB, .95f * rowAlpha));
                    coloredText(rightLabel, rightX - rightWidth - 2, nodeY - 4, rightScale, tint(ALERT_RGB, .96f * rowAlpha));
                } else {
                    float numLight = Mth.lerp(focus, .42f, .92f);
                    right(rightLabel, rightX, nodeY - 4, rightScale, numLight * rowAlpha);
                }
            }

            String label = entry.label().getString();
            float baseSize = subMenu ? .98f : 1.10f;
            float labelMaxW = Math.max(40f, PANEL_WIDTH - (textStartX - slide) - rightReserve);
            float labelScale = fit(label, baseSize, Math.round(labelMaxW));
            float baseLight = entry.enabled() ? .68f : .46f;
            float labelLight = Mth.lerp(focus, baseLight, entry.enabled() ? 1f : .74f);
            int labelY = subMenu ? nodeY - 4 : nodeY - 5;
            text(label, textStartX, labelY, labelScale, labelLight * rowAlpha);

            // Animated hover/selection underline, identical to PassengerView's slot underline.
            int underlineW = Math.round(font.width(label) * labelScale);
            if (highlight > .01f) {
                line(Math.round(textStartX), labelY + (subMenu ? 10 : 12), Math.round(underlineW * highlight), 1,
                        (entry.enabled() ? .86f : .44f) * rowAlpha);
            }
        }

        // Rolling spoked train wheel gliding along the vertical rail.
        float wheelAlpha = a * (subMenu ? motion.pageEnter(now, 25, 220) : motion.enter(now, 95, 310));
        if (wheelAlpha > .02f) {
            float relSlot = Mth.clamp(motion.wheelSlot() - scrollOffset, 0f, visibleCount - 1f);
            float wheelY = markerYOffset + relSlot * rowStep;
            push(RAIL_X, wheelY, 1);
            if (!ClientConfig.isScreenShakeDisabled()) {
                g.pose().mulPose(Axis.ZP.rotationDegrees(motion.wheelAngle()));
            }
            wheel(0, 0, subMenu ? 5 : 6, wheelAlpha);
            g.pose().popPose();
        }
    }

    private void renderItemIcon(ItemStack stack, float x, float y) {
        g.flush();
        if (sampler != 0) GL33C.glBindSampler(0, originalSampler);
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.75f, 0.75f, 1f);
        g.renderItem(stack, 0, 0);
        g.flush();
        g.pose().popPose();
        if (sampler != 0) GL33C.glBindSampler(0, sampler);
    }

    private void renderDetails(List<PlayerInteractionScreen.MenuEntry> entries, Component detailHeader, float a) {
        if (a <= .02f || entries.isEmpty()) return;

        text(detailHeader.getString(), 0, 0, 1f, .92f * a);
        PlayerInteractionScreen.MenuEntry current = entries.get(Mth.clamp(motion.selected, 0, entries.size() - 1));
        String detailTag = current.detailTag().getString();
        right(detailTag, PANEL_WIDTH, 0, fit(detailTag, .90f, 120), .76f * a);
        int dividerWidth = Math.round(PANEL_WIDTH * motion.enter(now, 200, 360));
        line(0, 14, dividerWidth, 1, .44f * a);

        if (motion.feedback != null) {
            float in = motion.incoming(now);
            float pulse = motion.feedbackPulse(now);
            float contentAlpha = a * in;
            push(0, 21 + 4f * (1f - in), 1);
            List<FormattedCharSequence> rows = wrap(motion.feedback.getString(), PANEL_WIDTH - 10);
            int maxRows = Math.min(rows.size(), 4);
            int barHeight = Math.max(10, maxRows * 10 - 1);
            line(0, 0, 2, barHeight, Mth.clamp(.76f + .24f * pulse, 0f, 1f) * contentAlpha);
            int y = 0;
            for (int i = 0; i < maxRows; i++) {
                if (contentAlpha > .03f) {
                    g.drawString(font, rows.get(i), 8, y, white(.96f * contentAlpha), false);
                }
                y += 10;
            }
            g.pose().popPose();
            return;
        }

        float out = motion.outgoing(now);
        if (motion.previous >= 0 && motion.previous < entries.size() && out > .02f) {
            push(0, 21 - 3f * (1f - out), 1);
            renderDescription(entries.get(motion.previous).description(), a * out);
            g.pose().popPose();
        }
        float in = motion.incoming(now);
        if (in > .02f) {
            push(0, 21 + 4f * (1f - in), 1);
            renderDescription(current.description(), a * in);
            g.pose().popPose();
        }
    }

    private void renderDescription(Component description, float a) {
        if (a <= .03f) return;
        int y = 0;
        int shown = 0;
        for (FormattedCharSequence row : wrap(description.getString(), PANEL_WIDTH)) {
            if (shown >= 4) return;
            g.drawString(font, row, 0, y, white(.86f * a), false);
            y += 10;
            shown++;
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

    private static int tint(int rgb, float a) {
        return (rgb & 0xFFFFFF) | (Mth.clamp(Math.round(a * 255f), 0, 255) << 24);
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

    private void coloredText(String s, float x, int y, float size, int color) {
        if ((color >>> 24) < 5) return;
        push(x, y, size);
        g.drawString(font, s, 0, 0, color, false);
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
