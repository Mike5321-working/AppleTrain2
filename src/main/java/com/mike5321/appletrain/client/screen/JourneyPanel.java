package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.journey.PersonalCard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Passive inventory margin. Does not capture mouse input or open a second menu. */
public final class JourneyPanel {
    private static final int WIDTH = 202;
    private static final int PAD = 7;
    private record Line(FormattedCharSequence text, int color, int y) {}

    private JourneyPanel() {}

    static @Nullable PersonalCard current() {
        var state = ClientStateCache.getGameState();
        return state != null && state.isRunning() ? state.privateCard() : null;
    }

    public static void onVanillaInventory(ScreenEvent.Render.Post event) {
        if (event.getScreen() instanceof InventoryScreen screen && !screen.getRecipeBookComponent().isVisible()) {
            render(event.getGuiGraphics(), screen.getGuiLeft());
        }
    }

    static void render(GuiGraphics g, int inventoryLeft) {
        PersonalCard card = current();
        if (card == null || inventoryLeft <= 10) return;
        var font = Minecraft.getInstance().font;
        var lines = new ArrayList<Line>();
        int y = wrap(font, lines, card.note(), 0xC3CED0, 29);
        for (var goal : card.goals()) {
            String text = goal.earned() + "/" + goal.max() + "  " + goal.text();
            y = wrap(font, lines, text, goal.earned() == goal.max() ? 0x91DBAA : 0xF4EFE4, y + 5);
        }
        y = wrap(font, lines, "按时到站 · 存活 · 超过 " + PersonalCard.THRESHOLD + " 分", 0xE2BB77, y + 8);
        int height = y + PAD;
        float scale = Math.min(1f, Math.min((inventoryLeft - 10f) / WIDTH, (g.guiHeight() - 12f) / height));
        g.pose().pushPose();
        g.pose().translate(inventoryLeft - 5 - WIDTH * scale, (g.guiHeight() - height * scale) / 2, 0);
        g.pose().scale(scale, scale, 1);
        g.fill(0, 0, WIDTH, height, 0xEF17232B);
        g.drawString(font, card.title(), PAD, PAD, 0xF6D597, false);
        String score = card.score() + " / " + PersonalCard.TOTAL;
        g.drawString(font, score, WIDTH - PAD - font.width(score), PAD, 0xFFFFFF, false);
        g.fill(PAD, 20, WIDTH - PAD, 23, 0xFF455462);
        g.fill(PAD, 20, PAD + (WIDTH - 2 * PAD) * card.score() / PersonalCard.TOTAL, 23, 0xFFE2BB77);
        for (var line : lines) g.drawString(font, line.text(), PAD, line.y(), line.color(), false);
        g.pose().popPose();
    }

    private static int wrap(Font font, List<Line> lines, String text, int color, int y) {
        for (var row : font.split(Component.literal(text), WIDTH - 2 * PAD)) {
            lines.add(new Line(row, color, y));
            y += font.lineHeight + 2;
        }
        return y;
    }
}
