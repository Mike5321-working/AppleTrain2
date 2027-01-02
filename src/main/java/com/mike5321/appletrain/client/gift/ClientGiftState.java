package com.mike5321.appletrain.client.gift;

import com.mike5321.appletrain.client.gui.StoryPanel;
import com.mike5321.appletrain.client.screen.PlayerInteractionScreen;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.network.GiftOfferView;
import com.mike5321.appletrain.network.GiftSyncS2CPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Client-side mirror of private face-to-face physical gift offers and monochrome railway HUD banner.
 */
public final class ClientGiftState {
    private static List<GiftOfferView> offers = List.of();
    private static long revision;

    private ClientGiftState() {
    }

    public static void clear() {
        offers = List.of();
        revision++;
    }

    public static void onSync(GiftSyncS2CPayload payload) {
        offers = payload.offers();
        revision++;
        String feedback = payload.feedback();
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.screen instanceof PlayerInteractionScreen screen) {
            screen.onGiftStateUpdated(feedback);
        }
    }

    public static long revision() {
        return revision;
    }

    public static List<GiftOfferView> offers() {
        return offers;
    }

    public static @Nullable GiftOfferView incomingFrom(UUID senderUuid) {
        for (GiftOfferView offer : offers) {
            if (offer.incoming() && offer.otherUuid().equals(senderUuid)) {
                return offer;
            }
        }
        return null;
    }

    public static @Nullable GiftOfferView outgoingTo(UUID recipientUuid) {
        for (GiftOfferView offer : offers) {
            if (!offer.incoming() && offer.otherUuid().equals(recipientUuid)) {
                return offer;
            }
        }
        return null;
    }

    public static @Nullable GiftOfferView outgoing() {
        for (GiftOfferView offer : offers) {
            if (!offer.incoming()) {
                return offer;
            }
        }
        return null;
    }

    public static long leftSeconds(long expiresAt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) {
            return 0;
        }
        return Math.max(0, (expiresAt - mc.level.getGameTime() + 19) / 20);
    }

    /** Renders a monochrome railway banner matching StoryScreen.hud for active physical gift offers. */
    public static void renderHud(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.screen != null || mc.options.hideGui || mc.player == null || mc.player.isSpectator()
                || offers.isEmpty()) {
            return;
        }
        GiftOfferView primary = null;
        int incomingCount = 0;
        for (GiftOfferView offer : offers) {
            if (offer.incoming()) {
                incomingCount++;
                if (primary == null) {
                    primary = offer;
                }
            }
        }
        if (primary == null) {
            primary = offers.getFirst();
        }

        int y = computeBannerY();
        String key = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
        String itemName = primary.item().getHoverName().getString();
        long secs = leftSeconds(primary.expiresAt());
        String message;
        if (primary.incoming()) {
            message = "长按 " + key + " · 待收　" + primary.otherName() + "　" + itemName + "　" + secs + "s"
                    + (incomingCount > 1 ? "　共 " + incomingCount + " 件" : "");
        } else {
            message = "等候收下　" + primary.otherName() + "　" + itemName + "　" + secs + "s";
        }
        String text = mc.font.plainSubstrByWidth(message, g.guiWidth() - 24);
        int x = 7;
        g.fill(x, y, x + mc.font.width(text) + 12, y + 15, 0xCC0A0C0E);
        g.fill(x, y, x + 2, y + 15, primary.incoming() ? 0xFFFFFFFF : 0xB8FFFFFF);
        g.drawString(mc.font, text, x + 6, y + 3, primary.incoming() ? 0xFFFFFFFF : 0xFFE6E6E6, false);
    }

    private static int computeBannerY() {
        int y = 36;
        var card = ClientStateCache.story;
        if (card == null || card.isEmpty() || card.getBoolean("finished")) {
            return y;
        }
        var wallet = card.getCompound("wallet");
        if (wallet.contains("bill")) y += 17;
        if (!StoryPanel.invitations(card).isEmpty()) y += 17;
        if (!StoryPanel.guidance(card.getCompound("guide")).isEmpty()) y += 17;
        String note = StoryPanel.notice(card);
        if (!note.isEmpty() && !(wallet.contains("bill") && (note.startsWith("请按 G") || note.contains("待签：对准对方长按")))) {
            y += 17;
        }
        return y;
    }
}
