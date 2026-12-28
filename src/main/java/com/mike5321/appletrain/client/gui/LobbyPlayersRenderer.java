package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.AutoStartState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.util.TooltipTextUtil;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public final class LobbyPlayersRenderer {
    private static final String CREDITS_FALLBACK =
            "Thank you for playing The Last Voyage of the Harpy Express!\n"
                    + "Me and my team spent a lot of time working\n"
                    + "on this mod and we hope you enjoy it.\n"
                    + "If you do and wish to make a video or stream\n"
                    + "please make sure to credit my channel,\n"
                    + "video and the mod page!\n"
                    + " - RAT / doctor4t";

    private LobbyPlayersRenderer() {
    }

    public static void renderHud(@NotNull Font font, @NotNull LocalPlayer player, @NotNull GuiGraphics guiGraphics) {
        Level level = player.level();
        GameState game = level.getData(ModAttachments.GAME_STATE);
        if (game.isRunning()) {
            return;
        }

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(guiGraphics.guiWidth() / 2f, 6f, 0f);
        List<? extends Player> players = level.players();
        int count = players.size();
        int readyPlayerCount = GameFunctions.getReadyPlayerCount(level);
        MutableComponent playerCountText = Component.translatable("lobby.players.count", readyPlayerCount, count);
        guiGraphics.drawString(font, playerCountText, -font.width(playerCountText) / 2, 0, 0xFFFFFFFF);

        AutoStartState autoStart = level.getData(ModAttachments.AUTO_START);
        if (autoStart.isAutoStartActive()) {
            MutableComponent autoStartText;
            int color = 0xFFAAAAAA;
            if (readyPlayerCount >= game.getGameMode().minPlayerCount) {
                int seconds = autoStart.getTime() / 20;
                autoStartText = Component.translatable(seconds <= 0 ? "lobby.autostart.starting" : "lobby.autostart.time", seconds);
                color = 0xFF00BC16;
            } else {
                autoStartText = Component.translatable("lobby.autostart.active");
            }
            guiGraphics.drawString(font, autoStartText, -font.width(autoStartText) / 2, 10, color);
        }
        guiGraphics.pose().popPose();

        guiGraphics.pose().pushPose();
        float scale = 0.75f;
        guiGraphics.pose().translate(0f, guiGraphics.guiHeight(), 0f);
        guiGraphics.pose().scale(scale, scale, 1f);
        int i = 0;
        MutableComponent thanksText = Component.translatable("credits.appletrain.thank_you");
        if (!thanksText.getString().contains(" - RAT / doctor4t")) {
            thanksText = Component.literal(CREDITS_FALLBACK);
        }
        for (Component text : TooltipTextUtil.getWithLineBreaks(thanksText)) {
            i++;
            guiGraphics.drawString(font, text, 10, -90 + 10 * i, 0xFFFFFFFF);
        }
        guiGraphics.pose().popPose();
    }
}
