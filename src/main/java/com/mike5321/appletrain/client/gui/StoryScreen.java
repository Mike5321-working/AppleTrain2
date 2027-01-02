package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Standalone fallback character card screen (used post-round when passenger inventory is inactive
 * and by headless client verification). Shares {@link StoryPanel} with the in-match backpack UI.
 */
public final class StoryScreen extends Screen {
    private final StoryPanel panel;

    public StoryScreen() {
        super(Component.literal("白榆线 · 人物卡"));
        this.panel = new StoryPanel();
    }

    public StoryScreen(boolean purse) {
        super(Component.literal("白榆线 · 人物卡"));
        this.panel = new StoryPanel(purse);
    }

    @Override
    protected void init() {
        int span = Math.min(405, width - 24);
        int left = (width - span) / 2;
        int top = Math.max(8, (height - 286) / 2);
        int bottom = height - top;
        panel.init(minecraft, font, left, top, span, bottom,
                this::addRenderableWidget, this::rebuildWidgets, this::onClose, false);
    }

    @Override
    public void tick() {
        panel.tick(this::onClose);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float dt) {
        g.fill(0, 0, width, height, 0xB8000000);
        panel.render(g, 1f);
        for (var widget : renderables) {
            widget.render(g, mx, my, dt);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float dt) {
    }

    private static void banner(GuiGraphics g, int y, String message, int accent, int textColor) {
        var font = Minecraft.getInstance().font;
        String text = font.plainSubstrByWidth(message, g.guiWidth() - 24);
        int x = 7;
        g.fill(x, y, x + font.width(text) + 12, y + 15, 0xCC0A0C0E);
        g.fill(x, y, x + 2, y + 15, accent);
        g.drawString(font, text, x + 6, y + 3, textColor, false);
    }

    public static boolean isFaceToFaceBill(net.minecraft.nbt.CompoundTag wallet) {
        return wallet.getBoolean("pureGift")
                || wallet.getBoolean("p2pTrade")
                || wallet.getBoolean("gift")
                || wallet.contains("partnerUuid");
    }

    public static boolean isFaceToFaceInvite(net.minecraft.nbt.CompoundTag invite) {
        return !"寻人".equals(invite.getString("kind"));
    }

    public static boolean shouldShowHudNotice(net.minecraft.nbt.CompoundTag card) {
        String note = StoryPanel.notice(card);
        if (note.isEmpty()) return false;
        var wallet = card.getCompound("wallet");
        if (wallet.contains("bill") && (note.startsWith("请按 G")
                || note.contains("待签：对准对方长按")
                || note.contains("请面对对方长按")
                || note.contains("等待对方长按")
                || note.contains("等待对方确认"))) {
            return false;
        }
        return true;
    }

    public static void hud(GuiGraphics g) {
        var mc = Minecraft.getInstance();
        var card = ClientStateCache.story;
        if (mc.screen != null || card.isEmpty() || card.getBoolean("finished") || mc.player == null || mc.player.isSpectator()) return;
        String key = ClientStateCache.STORY_KEY.getTranslatedKeyMessage().getString();
        String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
        String holdOrCard = "长按 " + holdKey + " / " + key;
        if (card.contains("question")) {
            String hint = key + " · 行车表决 " + StoryPanel.secondsLeft() + "s";
            int w = mc.font.width(hint);
            int x = g.guiWidth() - w - 13;
            g.fill(x, 5, g.guiWidth() - 5, 19, 0xCC0A0C0E);
            g.fill(g.guiWidth() - 7, 5, g.guiWidth() - 5, 19, 0xFFFFFFFF);
            g.drawString(mc.font, hint, x + 4, 8, 0xFFFFFFFF, false);
        }
        int y = 36;
        var wallet = card.getCompound("wallet");
        if (wallet.contains("bill")) {
            String status = wallet.getBoolean("received") ? "待签" : wallet.getBoolean("waiting") ? "等待签收" : "待确认";
            String prefix = isFaceToFaceBill(wallet) ? holdOrCard : key;
            banner(g, y, prefix + " · " + status + "　" + wallet.getString("party") + "　" + StoryPanel.leftSeconds(wallet.getLong("expires")) + "s",
                    0xFFFFFFFF, 0xFFFFFFFF);
            y += 17;
        }
        var invites = StoryPanel.invitations(card);
        if (!invites.isEmpty()) {
            var i = invites.getCompound(0);
            String invitePrefix = isFaceToFaceInvite(i) ? holdOrCard : key;
            banner(g, y, invitePrefix + " · " + i.getString("kind") + (i.getBoolean("incoming") ? "邀请　" : "已发　") + i.getString("who")
                    + "　" + StoryPanel.leftSeconds(i.getLong("expires")) + "s" + (invites.size() > 1 ? "　共 " + invites.size() + " 条" : ""),
                    0xFFFFFFFF, 0xFFF2F2F2);
            y += 17;
        }
        String guide = StoryPanel.guidance(card.getCompound("guide"));
        if (!guide.isEmpty()) {
            banner(g, y, "寻人 · " + guide, 0xC8FFFFFF, 0xFFE6E6E6);
            y += 17;
        }
        if (shouldShowHudNotice(card)) {
            banner(g, y, StoryPanel.notice(card), 0x99FFFFFF, 0xFFDCDCDC);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (panel.isTyping() && key != GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(key, scan, mods);
        if (ClientStateCache.STORY_KEY.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
