package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.RoleAnnouncementTexts;
import com.mike5321.appletrain.api.WinStatus;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.registry.ModSounds;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.RoundEndState;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class RoundTextRenderer {
    private static final Map<String, Optional<GameProfile>> FAIL_CACHE = new HashMap<>();
    private static final int WELCOME_DURATION = 200 + GameConstants.FADE_TIME * 2;
    private static final int END_DURATION = 200;

    private static RoleAnnouncementTexts.RoleAnnouncementText role = RoleAnnouncementTexts.CIVILIAN;
    private static int welcomeTime = 0;
    private static int killers = 0;
    private static int targets = 0;
    private static int endTime = 0;

    private RoundTextRenderer() {
    }

    public static void reset() {
        FAIL_CACHE.clear();
        welcomeTime = 0;
        endTime = 0;
        killers = 0;
        targets = 0;
        role = RoleAnnouncementTexts.CIVILIAN;
    }

    @SuppressWarnings("IntegerDivisionInFloatingPointContext")
    public static void renderHud(@NotNull Font font, @NotNull LocalPlayer player, @NotNull GuiGraphics guiGraphics) {
        GameState game = player.level().getData(ModAttachments.GAME_STATE);
        boolean isLooseEnds = game.getGameMode() == ModGameModes.LOOSE_ENDS;

        if (welcomeTime > 0) {
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(guiGraphics.guiWidth() / 2f, guiGraphics.guiHeight() / 2f + 3.5f, 0f);

            guiGraphics.pose().pushPose();
            guiGraphics.pose().scale(2.6f, 2.6f, 1f);
            int color = isLooseEnds ? 0x9F0000 : 0xFFFFFF;
            if (welcomeTime <= 180) {
                Component welcomeText = isLooseEnds ? Component.translatable("announcement.loose_ends.welcome") : role.welcomeText;
                guiGraphics.drawString(font, welcomeText, -font.width(welcomeText) / 2, -12, color);
            }
            guiGraphics.pose().popPose();

            guiGraphics.pose().pushPose();
            guiGraphics.pose().scale(1.2f, 1.2f, 1f);
            if (welcomeTime <= 120) {
                Component premiseText = isLooseEnds ? Component.translatable("announcement.loose_ends.premise") : role.premiseText.apply(killers);
                guiGraphics.drawString(font, premiseText, -font.width(premiseText) / 2, 0, color);
            }
            guiGraphics.pose().popPose();

            guiGraphics.pose().pushPose();
            guiGraphics.pose().scale(1f, 1f, 1f);
            if (welcomeTime <= 60) {
                Component goalText = isLooseEnds ? Component.translatable("announcement.loose_ends.goal") : role.goalText.apply(targets);
                guiGraphics.drawString(font, goalText, -font.width(goalText) / 2, 14, color);
            }
            guiGraphics.pose().popPose();
            guiGraphics.pose().popPose();
        }

        if (endTime > 0 && endTime < END_DURATION - (GameConstants.FADE_TIME * 2) && !game.isRunning() && game.getGameMode() != ModGameModes.DISCOVERY) {
            RoundEndState roundEnd = player.level().getData(ModAttachments.ROUND_END);
            if (roundEnd.getWinStatus() == WinStatus.NONE) {
                return;
            }
            UUID winnerId = game.getLooseEndWinner();
            Player winner = winnerId != null ? player.level().getPlayerByUUID(winnerId) : null;
            Component endText = role.getEndText(roundEnd.getWinStatus(), winner == null ? Component.empty() : winner.getDisplayName());
            if (endText == null) {
                return;
            }

            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(guiGraphics.guiWidth() / 2f, guiGraphics.guiHeight() / 2f - 40f, 0f);

            guiGraphics.pose().pushPose();
            guiGraphics.pose().scale(2.6f, 2.6f, 1f);
            guiGraphics.drawString(font, endText, -font.width(endText) / 2, -12, 0xFFFFFF);
            guiGraphics.pose().popPose();

            guiGraphics.pose().pushPose();
            guiGraphics.pose().scale(1.2f, 1.2f, 1f);
            MutableComponent winMessage = Component.translatable("game.win." + roundEnd.getWinStatus().name().toLowerCase(Locale.ROOT));
            guiGraphics.drawString(font, winMessage, -font.width(winMessage) / 2, -4, 0xFFFFFF);
            guiGraphics.pose().popPose();

            if (isLooseEnds) {
                guiGraphics.drawString(font, RoleAnnouncementTexts.LOOSE_END.titleText, -font.width(RoleAnnouncementTexts.LOOSE_END.titleText) / 2, 14, 0xFFFFFF);
                int looseEnds = 0;
                for (RoundEndState.RoundEndData entry : roundEnd.getPlayers()) {
                    guiGraphics.pose().pushPose();
                    guiGraphics.pose().scale(2f, 2f, 1f);
                    guiGraphics.pose().translate((float) (((looseEnds % 6) - 3.5) * 12), 14 + (looseEnds / 6) * 12, 0f);
                    looseEnds++;
                    renderPlayerHeadEntry(font, guiGraphics, entry, false);
                    guiGraphics.pose().popPose();
                }
            } else {
                int vigilanteTotal = 1;
                for (RoundEndState.RoundEndData entry : roundEnd.getPlayers()) {
                    if (entry.role() == RoleAnnouncementTexts.VIGILANTE) {
                        vigilanteTotal += 1;
                    }
                }
                guiGraphics.drawString(font, RoleAnnouncementTexts.CIVILIAN.titleText, -font.width(RoleAnnouncementTexts.CIVILIAN.titleText) / 2 - 60, 14, 0xFFFFFF);
                guiGraphics.drawString(font, RoleAnnouncementTexts.VIGILANTE.titleText, -font.width(RoleAnnouncementTexts.VIGILANTE.titleText) / 2 + 50, 14, 0xFFFFFF);
                guiGraphics.drawString(font, RoleAnnouncementTexts.KILLER.titleText, -font.width(RoleAnnouncementTexts.KILLER.titleText) / 2 + 50, 14 + 16 + 24 * (vigilanteTotal / 2), 0xFFFFFF);

                int civilians = 0;
                int vigilantes = 0;
                int killerCount = 0;
                for (RoundEndState.RoundEndData entry : roundEnd.getPlayers()) {
                    guiGraphics.pose().pushPose();
                    guiGraphics.pose().scale(2f, 2f, 1f);

                    if (entry.role() == RoleAnnouncementTexts.CIVILIAN) {
                        guiGraphics.pose().translate(-60 + (civilians % 4) * 12, 14 + (civilians / 4) * 12, 0f);
                        civilians++;
                    } else if (entry.role() == RoleAnnouncementTexts.VIGILANTE) {
                        guiGraphics.pose().translate(7 + (vigilantes % 2) * 12, 14 + (vigilantes / 2) * 12, 0f);
                        vigilantes++;
                    } else if (entry.role() == RoleAnnouncementTexts.KILLER) {
                        guiGraphics.pose().translate(0, 8 + (vigilanteTotal / 2) * 12, 0f);
                        guiGraphics.pose().translate(7 + (killerCount % 2) * 12, 14 + (killerCount / 2) * 12, 0f);
                        killerCount++;
                    }

                    renderPlayerHeadEntry(font, guiGraphics, entry, true);
                    guiGraphics.pose().popPose();
                }
            }
            guiGraphics.pose().popPose();
        }
    }

    private static void renderPlayerHeadEntry(Font font, GuiGraphics guiGraphics, RoundEndState.RoundEndData entry, boolean requireEntryForDeadCross) {
        PlayerInfo playerInfo = ClientStateCache.PLAYER_ENTRIES_CACHE.get(entry.player().getId());
        if (playerInfo != null) {
            ResourceLocation texture = playerInfo.getSkin().texture();
            if (texture != null) {
                RenderSystem.enableBlend();
                guiGraphics.pose().pushPose();
                guiGraphics.pose().translate(8f, 0f, 0f);
                float offColour = entry.wasDead() ? 0.4f : 1f;
                guiGraphics.innerBlit(texture, 0, 8, 0, 8, 0, 8 / 64f, 16 / 64f, 8 / 64f, 16 / 64f, 1f, offColour, offColour, 1f);
                guiGraphics.pose().translate(-0.5f, -0.5f, 0f);
                guiGraphics.pose().scale(1.125f, 1.125f, 1f);
                guiGraphics.innerBlit(texture, 0, 8, 0, 8, 0, 40 / 64f, 48 / 64f, 8 / 64f, 16 / 64f, 1f, offColour, offColour, 1f);
                guiGraphics.pose().popPose();
            }
            if (entry.wasDead()) {
                renderDeadCross(font, guiGraphics);
            }
        } else if (!requireEntryForDeadCross && entry.wasDead()) {
            renderDeadCross(font, guiGraphics);
        }
    }

    private static void renderDeadCross(Font font, GuiGraphics guiGraphics) {
        guiGraphics.pose().translate(13f, 0f, 0f);
        guiGraphics.pose().scale(2f, 1f, 1f);
        guiGraphics.drawString(font, "x", -font.width("x") / 2, 0, 0xE10000, false);
        guiGraphics.drawString(font, "x", -font.width("x") / 2, 1, 0x550000, false);
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getData(ModAttachments.GAME_STATE).getGameMode() != ModGameModes.DISCOVERY) {
            LocalPlayer player = mc.player;
            if (welcomeTime > 0) {
                if (player != null) {
                    switch (welcomeTime) {
                        case 200 -> player.level().playSound(player, player.getX(), player.getY(), player.getZ(), ModSounds.UI_RISER.get(), SoundSource.MASTER, 10f, 1f);
                        case 180 -> player.level().playSound(player, player.getX(), player.getY(), player.getZ(), ModSounds.UI_PIANO.get(), SoundSource.MASTER, 10f, 1.25f);
                        case 120 -> player.level().playSound(player, player.getX(), player.getY(), player.getZ(), ModSounds.UI_PIANO.get(), SoundSource.MASTER, 10f, 1.5f);
                        case 60 -> player.level().playSound(player, player.getX(), player.getY(), player.getZ(), ModSounds.UI_PIANO.get(), SoundSource.MASTER, 10f, 1.75f);
                        case 1 -> player.level().playSound(player, player.getX(), player.getY(), player.getZ(), ModSounds.UI_PIANO_STINGER.get(), SoundSource.MASTER, 10f, 1f);
                    }
                }
                welcomeTime--;
            }
            if (endTime > 0) {
                if (endTime == END_DURATION - (GameConstants.FADE_TIME * 2) && player != null
                        && player.level().getData(ModAttachments.ROUND_END).getWinStatus() != WinStatus.NONE) {
                    boolean won = player.level().getData(ModAttachments.ROUND_END).didWin(player.getUUID());
                    player.level().playSound(
                            player,
                            player.getX(), player.getY(), player.getZ(),
                            won ? ModSounds.UI_PIANO_WIN.get() : ModSounds.UI_PIANO_LOSE.get(),
                            SoundSource.MASTER, 10f, 1f
                    );
                }
                endTime--;
            }
            Options options = mc.options;
            if (options != null && options.keyPlayerList.isDown()) {
                endTime = Math.max(2, endTime);
            }
        }
    }

    public static void startWelcome(RoleAnnouncementTexts.RoleAnnouncementText role, int killers, int targets) {
        RoundTextRenderer.role = role;
        welcomeTime = WELCOME_DURATION;
        RoundTextRenderer.killers = killers;
        RoundTextRenderer.targets = targets;
    }

    public static void startEnd() {
        welcomeTime = 0;
        endTime = END_DURATION;
    }

    public static GameProfile getGameProfile(String disguise) {
        Optional<GameProfile> optional = SkullBlockEntity.fetchGameProfile(disguise).getNow(failCache(disguise));
        return optional.orElse(failCache(disguise).get());
    }

    public static PlayerSkin getSkinTextures(String disguise) {
        return Minecraft.getInstance().getSkinManager().getInsecureSkin(getGameProfile(disguise));
    }

    public static Optional<GameProfile> failCache(String name) {
        return FAIL_CACHE.computeIfAbsent(name, d -> Optional.of(new GameProfile(UUID.randomUUID(), name)));
    }
}
