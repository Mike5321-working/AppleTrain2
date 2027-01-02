package com.mike5321.appletrain.client.view;

import com.mike5321.appletrain.client.gift.ClientGiftState;
import com.mike5321.appletrain.client.gui.RoleNameRenderer;
import com.mike5321.appletrain.client.gui.StoryPanel;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.network.PlayerInspectionView;
import com.mike5321.appletrain.network.PresentationView;
import com.mike5321.appletrain.network.ViewSyncS2CPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Client-side mirror of active face-to-face presentations, live passive inspection snapshots,
 * and monochrome railway HUD banner.
 */
public final class ClientViewState {
    public interface Listener {
        void onViewStateUpdated(String feedback);
    }

    private static List<PresentationView> presentations = List.of();
    private static @Nullable PlayerInspectionView latestInspection;
    private static long revision;

    private ClientViewState() {
    }

    public static void clear() {
        presentations = List.of();
        latestInspection = null;
        revision++;
    }

    public static void clearInspection() {
        latestInspection = null;
        revision++;
    }

    public static void onSync(ViewSyncS2CPayload payload) {
        presentations = payload.presentations();
        if (payload.inspection() != null) {
            latestInspection = payload.inspection();
        }
        revision++;
        String feedback = payload.feedback();
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.screen instanceof Listener listener) {
            listener.onViewStateUpdated(feedback);
        }
    }

    public static long revision() {
        return revision;
    }

    public static List<PresentationView> presentations() {
        return presentations;
    }

    public static @Nullable PlayerInspectionView inspectionFor(UUID targetUuid) {
        PlayerInspectionView snap = latestInspection;
        return snap != null && snap.targetUuid().equals(targetUuid) ? snap : null;
    }

    public static @Nullable PresentationView incomingFrom(UUID presenterUuid) {
        for (PresentationView p : presentations) {
            if (p.incoming() && p.otherUuid().equals(presenterUuid)) {
                return p;
            }
        }
        return null;
    }

    public static @Nullable PresentationView outgoingTo(UUID audienceUuid) {
        for (PresentationView p : presentations) {
            if (!p.incoming() && p.otherUuid().equals(audienceUuid)) {
                return p;
            }
        }
        return null;
    }

    public static @Nullable PresentationView outgoing() {
        for (PresentationView p : presentations) {
            if (!p.incoming()) {
                return p;
            }
        }
        return null;
    }

    /** Renders a monochrome railway banner matching {@code StoryScreen.hud} and {@code ClientGiftState}. */
    public static void renderHud(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.screen != null || mc.options.hideGui || mc.player == null || mc.player.isSpectator()
                || presentations.isEmpty()) {
            return;
        }
        PresentationView primary = null;
        int incomingCount = 0;
        for (PresentationView p : presentations) {
            if (p.incoming()) {
                incomingCount++;
                if (primary == null) {
                    primary = p;
                }
            }
        }
        if (primary == null) {
            primary = presentations.getFirst();
        }

        boolean lit = RoleNameRenderer.hasEnoughLight(mc.player);
        int y = computeBannerY();
        String key = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
        String message;
        if (primary.incoming()) {
            if (lit) {
                message = "长按 " + key + " · 查看　" + primary.otherName() + " 出示「" + primary.title() + "」"
                        + (incomingCount > 1 ? "　共 " + incomingCount + " 项" : "");
            } else {
                message = "长按 " + key + " · 查看　光线昏暗，有人正向你出示物件";
            }
        } else {
            String peer = lit ? primary.otherName() : "???";
            message = "展示中　" + peer + " ← 「" + primary.title() + "」　离开 5 格收回";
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
        if (card != null && !card.isEmpty() && !card.getBoolean("finished")) {
            var wallet = card.getCompound("wallet");
            if (wallet.contains("bill")) y += 17;
            if (!StoryPanel.invitations(card).isEmpty()) y += 17;
            if (!StoryPanel.guidance(card.getCompound("guide")).isEmpty()) y += 17;
            String note = StoryPanel.notice(card);
            if (!note.isEmpty() && !(wallet.contains("bill") && (note.startsWith("请按 G") || note.contains("待签：对准对方长按")))) {
                y += 17;
            }
        }
        if (!ClientGiftState.offers().isEmpty()) {
            y += 17;
        }
        return y;
    }
}
