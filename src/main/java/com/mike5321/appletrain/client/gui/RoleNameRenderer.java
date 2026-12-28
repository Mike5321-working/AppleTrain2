package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.entity.NoteEntity;
import com.mike5321.appletrain.game.GameFunctions;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.EntityHitResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class RoleNameRenderer {
    private static @Nullable Player target;
    private static TrainRole targetRole = TrainRole.BYSTANDER;
    private static float nametagAlpha = 0f;
    private static float noteAlpha = 0f;
    private static Component nametag = Component.empty();
    private static final Component[] NOTE_LINES = new Component[]{
            Component.empty(), Component.empty(), Component.empty(), Component.empty()
    };

    private RoleNameRenderer() {
    }

    public static void reset() {
        target = null;
        targetRole = TrainRole.BYSTANDER;
        nametagAlpha = 0f;
        noteAlpha = 0f;
        nametag = Component.empty();
    }

    public static void renderHud(@NotNull Font font, @NotNull LocalPlayer player, @NotNull GuiGraphics guiGraphics, @NotNull DeltaTracker deltaTracker) {
        BlockPos eyePos = BlockPos.containing(player.getEyePosition());
        if (player.level().getBrightness(LightLayer.BLOCK, eyePos) < 3
                && player.level().getBrightness(LightLayer.SKY, eyePos) < 10) {
            return;
        }
        GameState game = player.level().getData(ModAttachments.GAME_STATE);
        float delta = deltaTracker.getGameTimeDeltaPartialTick(true);
        float range = GameFunctions.isPlayerSpectatingOrCreative(player) ? 8f : 2f;

        if (ProjectileUtil.getHitResultOnViewVector(player, entity -> entity instanceof Player, range) instanceof EntityHitResult hit
                && hit.getEntity() instanceof Player targetPlayer) {
            nametagAlpha = Mth.lerp(delta / 4f, nametagAlpha, 1f);
            target = targetPlayer;
            nametag = targetPlayer.getDisplayName();
            targetRole = game.canUseKillerFeatures(targetPlayer) ? TrainRole.KILLER : TrainRole.BYSTANDER;
            boolean shouldObfuscate = targetPlayer.getData(ModAttachments.PLAYER_PSYCHO).getPsychoTicks() > 0;
            if (shouldObfuscate) {
                nametag = Component.literal("urscrewed" + "X".repeat(player.getRandom().nextInt(8)))
                        .withStyle(ChatFormatting.OBFUSCATED, ChatFormatting.DARK_RED);
            }
        } else {
            nametagAlpha = Mth.lerp(delta / 4f, nametagAlpha, 0f);
            if (nametagAlpha <= 0.05f || (target != null && target.isRemoved())) {
                target = null;
            }
        }

        if (nametagAlpha > 0.05f) {
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(guiGraphics.guiWidth() / 2f, guiGraphics.guiHeight() / 2f + 6f, 0f);
            guiGraphics.pose().scale(0.6f, 0.6f, 1f);
            int nameWidth = font.width(nametag);
            guiGraphics.drawString(font, nametag, -nameWidth / 2, 16, Mth.color(1f, 1f, 1f) | ((int) (nametagAlpha * 255f) << 24));
            if (game.isRunning() && target != null) {
                TrainRole playerRole = game.canUseKillerFeatures(player) ? TrainRole.KILLER : TrainRole.BYSTANDER;
                if (game.getGameMode() == ModGameModes.MURDER && playerRole == TrainRole.KILLER && targetRole == TrainRole.KILLER) {
                    displayCohortOverlay(font, guiGraphics);
                }
                if (game.getGameMode() == ModGameModes.SECRET_MURDER && ClientStateCache.SECRET_MURDER_FAKE_COHORTS.contains(target.getUUID())) {
                    displayCohortOverlay(font, guiGraphics);
                }
            }
            guiGraphics.pose().popPose();
        }

        if (ProjectileUtil.getHitResultOnViewVector(player, entity -> entity instanceof NoteEntity, range) instanceof EntityHitResult hit
                && hit.getEntity() instanceof NoteEntity noteEntity) {
            noteAlpha = Mth.lerp(delta / 4f, noteAlpha, 1f);
            nametagAlpha = Mth.lerp(delta, nametagAlpha, 0f);
            String[] lines = noteEntity.getLines();
            for (int i = 0; i < 4; i++) {
                NOTE_LINES[i] = Component.literal(i < lines.length && lines[i] != null ? lines[i] : "");
            }
        } else {
            noteAlpha = Mth.lerp(delta / 4f, noteAlpha, 0f);
        }

        if (noteAlpha > 0.05f) {
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(guiGraphics.guiWidth() / 2f, guiGraphics.guiHeight() / 2f + 6f, 0f);
            guiGraphics.pose().scale(0.6f, 0.6f, 1f);
            for (int i = 0; i < NOTE_LINES.length; i++) {
                Component line = NOTE_LINES[i];
                int lineWidth = font.width(line);
                guiGraphics.drawString(font, line, -lineWidth / 2, 16 + (i * (font.lineHeight + 2)), Mth.color(1f, 1f, 1f) | ((int) (noteAlpha * 255f) << 24));
            }
            guiGraphics.pose().popPose();
        }
    }

    private static void displayCohortOverlay(Font font, GuiGraphics guiGraphics) {
        guiGraphics.pose().translate(0f, 20f + font.lineHeight, 0f);
        MutableComponent roleText = Component.translatable("game.tip.cohort");
        int roleWidth = font.width(roleText);
        guiGraphics.drawString(font, roleText, -roleWidth / 2, 0, Mth.color(1f, 0f, 0f) | ((int) (nametagAlpha * 255f) << 24));
    }

    private enum TrainRole {
        KILLER,
        BYSTANDER
    }
}
