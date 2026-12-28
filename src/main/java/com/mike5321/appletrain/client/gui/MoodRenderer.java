package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.api.ModGameModes;
import com.mike5321.appletrain.api.Role;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.game.GameConstants;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerMoodState;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import com.mike5321.appletrain.state.world.GameState;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

public final class MoodRenderer {
    public static final ResourceLocation ARROW_UP = AppleTrainMod.id("hud/arrow_up");
    public static final ResourceLocation ARROW_DOWN = AppleTrainMod.id("hud/arrow_down");
    public static final ResourceLocation MOOD_HAPPY = AppleTrainMod.id("hud/mood_happy");
    public static final ResourceLocation MOOD_MID = AppleTrainMod.id("hud/mood_mid");
    public static final ResourceLocation MOOD_DEPRESSIVE = AppleTrainMod.id("hud/mood_depressive");
    public static final ResourceLocation MOOD_KILLER = AppleTrainMod.id("hud/mood_killer");
    public static final ResourceLocation MOOD_PSYCHO = AppleTrainMod.id("hud/mood_psycho");
    public static final ResourceLocation MOOD_PSYCHO_HIT = AppleTrainMod.id("hud/mood_psycho_hit");
    public static final ResourceLocation MOOD_PSYCHO_EYES = AppleTrainMod.id("hud/mood_psycho_eyes");

    private static final Map<PlayerMoodState.Task, TaskRenderer> RENDERERS = new HashMap<>();
    public static final Random RANDOM = new Random();
    public static float arrowProgress = 1f;
    public static float moodRender = 0f;
    public static float moodOffset = 0f;
    public static float moodTextWidth = 0f;
    public static float moodAlpha = 0f;

    private MoodRenderer() {
    }

    public static void reset() {
        RENDERERS.clear();
        arrowProgress = 0f;
        moodRender = 1f;
        moodOffset = 0f;
        moodTextWidth = 0f;
        moodAlpha = 0f;
    }

    public static void renderHud(@NotNull Player player, @NotNull Font font, @NotNull GuiGraphics guiGraphics, @NotNull DeltaTracker deltaTracker) {
        GameState game = player.level().getData(ModAttachments.GAME_STATE);
        if (!game.isRunning()) {
            if (!RENDERERS.isEmpty()) {
                reset();
            }
            return;
        }
        if (!ClientStateCache.isPlayerAliveAndInSurvival()
                || (game.getGameMode() != ModGameModes.MURDER && game.getGameMode() != ModGameModes.SECRET_MURDER)) {
            return;
        }
        float delta = deltaTracker.getGameTimeDeltaPartialTick(true);
        PlayerMoodState moodState = player.getData(ModAttachments.PLAYER_MOOD);
        float oldMood = moodRender;
        moodRender = Mth.lerp(delta / 8f, moodRender, moodState.getMood());
        moodAlpha = Mth.lerp(delta / 16f, moodAlpha, RENDERERS.isEmpty() ? 0f : 1f);

        PlayerPsychoState psycho = player.getData(ModAttachments.PLAYER_PSYCHO);
        if (psycho.getPsychoTicks() > 0) {
            renderPsycho(player, font, guiGraphics, psycho, delta);
            return;
        }

        for (PlayerMoodState.Task task : moodState.tasks.keySet()) {
            if (!RENDERERS.containsKey(task)) {
                for (TaskRenderer renderer : RENDERERS.values()) {
                    renderer.index++;
                }
                RENDERERS.put(task, new TaskRenderer());
            }
        }
        ArrayList<PlayerMoodState.Task> toRemove = new ArrayList<>();
        for (PlayerMoodState.Task taskType : PlayerMoodState.Task.values()) {
            TaskRenderer task = RENDERERS.get(taskType);
            if (task != null) {
                task.present = false;
                if (task.tick(moodState.tasks.get(taskType), delta)) {
                    toRemove.add(taskType);
                }
            }
        }
        for (PlayerMoodState.Task task : toRemove) {
            RENDERERS.remove(task);
        }
        if (!toRemove.isEmpty()) {
            ArrayList<TaskRenderer> renderersList = new ArrayList<>(RENDERERS.values());
            renderersList.sort((a, b) -> Float.compare(a.offset, b.offset));
            for (int i = 0; i < renderersList.size(); i++) {
                renderersList.get(i).index = i;
            }
        }

        TaskRenderer maxRenderer = null;
        for (Map.Entry<PlayerMoodState.Task, TaskRenderer> entry : RENDERERS.entrySet()) {
            TaskRenderer renderer = entry.getValue();
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(0f, 10f * renderer.offset, 0f);
            guiGraphics.drawString(font, renderer.text, 22, 6, Mth.color(1f, 1f, 1f) | ((int) (renderer.alpha * 255f) << 24));
            guiGraphics.pose().popPose();
            if (maxRenderer == null || renderer.offset > maxRenderer.offset) {
                maxRenderer = renderer;
            }
        }
        if (maxRenderer != null) {
            moodOffset = Mth.lerp(delta / 8f, moodOffset, maxRenderer.offset);
            moodTextWidth = Mth.lerp(delta / 32f, moodTextWidth, font.width(maxRenderer.text));
        }

        Role role = game.getRole(player);
        if (role != null) {
            if (role.getMoodType() == Role.MoodType.FAKE) {
                renderKiller(font, guiGraphics);
            } else if (role.getMoodType() == Role.MoodType.REAL) {
                renderCivilian(font, guiGraphics, oldMood);
            }
        }
        arrowProgress = Mth.lerp(delta / 24f, arrowProgress, 0f);
    }

    private static void renderCivilian(@NotNull Font font, @NotNull GuiGraphics guiGraphics, float prevMood) {
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0f, 3f * moodOffset, 0f);
        ResourceLocation mood = MOOD_HAPPY;
        if (moodRender < GameConstants.DEPRESSIVE_MOOD_THRESHOLD) {
            mood = MOOD_DEPRESSIVE;
        } else if (moodRender < GameConstants.MID_MOOD_THRESHOLD) {
            mood = MOOD_MID;
        }
        if (arrowProgress < 0.1f) {
            if (prevMood >= GameConstants.DEPRESSIVE_MOOD_THRESHOLD && moodRender < GameConstants.DEPRESSIVE_MOOD_THRESHOLD) {
                arrowProgress = -1f;
            } else if (prevMood >= GameConstants.MID_MOOD_THRESHOLD && moodRender < GameConstants.MID_MOOD_THRESHOLD) {
                arrowProgress = -1f;
            }
        }
        guiGraphics.blitSprite(mood, 5, 6, 14, 17);
        if (Math.abs(arrowProgress) > 0.01f) {
            boolean up = arrowProgress > 0f;
            ResourceLocation arrow = up ? ARROW_UP : ARROW_DOWN;
            guiGraphics.pose().pushPose();
            if (!up) {
                guiGraphics.pose().translate(0f, 4f, 0f);
            }
            guiGraphics.pose().translate(0f, arrowProgress * 4f, 0f);
            guiGraphics.blit(7, 6, 0, 10, 13, guiGraphics.sprites.getSprite(arrow), 1f, 1f, 1f, (float) Math.sin(Math.abs(arrowProgress) * Math.PI));
            guiGraphics.pose().popPose();
        }
        guiGraphics.pose().popPose();

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0f, 10f * moodOffset, 0f);
        guiGraphics.pose().translate(26f, 8f + font.lineHeight, 0f);
        guiGraphics.pose().scale((moodTextWidth - 8f) * moodRender, 1f, 1f);
        guiGraphics.fill(0, 0, 1, 1, Mth.hsvToRgb(moodRender / 3.0F, 1.0F, 1.0F) | ((int) (moodAlpha * 255f) << 24));
        guiGraphics.pose().popPose();
    }

    private static void renderKiller(@NotNull Font font, @NotNull GuiGraphics guiGraphics) {
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0f, 3f * moodOffset, 0f);
        guiGraphics.blitSprite(MOOD_KILLER, 5, 6, 14, 17);
        guiGraphics.pose().popPose();

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0f, 10f * moodOffset, 0f);
        guiGraphics.pose().translate(26f, 8f + font.lineHeight, 0f);
        guiGraphics.pose().scale((moodTextWidth - 8f) * moodRender, 1f, 1f);
        guiGraphics.fill(0, 0, 1, 1, Mth.hsvToRgb(0F, 1.0F, 0.6F) | ((int) (moodAlpha * 255f) << 24));
        guiGraphics.pose().popPose();
    }

    private static void renderPsycho(@NotNull Player player, @NotNull Font font, @NotNull GuiGraphics guiGraphics, PlayerPsychoState psycho, float partialTick) {
        int colour = Mth.hsvToRgb(0F, 1.0F, 0.5F);
        MutableComponent text = Component.translatable("game.psycho_mode.text").withColor(colour);
        int width = font.width(text);
        RANDOM.setSeed(System.currentTimeMillis());

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate((float) (RANDOM.nextGaussian() / 3.0), (float) (RANDOM.nextGaussian() / 3.0), 0f);
        guiGraphics.enableScissor(22, 6, 180, 23);
        for (int i = -1; i <= 3; i++) {
            float value = 1f - ((player.tickCount + partialTick) / 64f) % 1f;
            guiGraphics.pose().pushPose();
            guiGraphics.pose().translate(value * (width + 4), 6f, 0f);
            guiGraphics.drawString(font, text, i * (width + 4), 0, colour | (255 << 24));
            guiGraphics.pose().popPose();
        }
        guiGraphics.disableScissor();
        guiGraphics.pose().popPose();

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate((float) (RANDOM.nextGaussian() / 3.0), (float) (RANDOM.nextGaussian() / 3.0), 0f);
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(26f, 8f + font.lineHeight, 0f);
        float duration = Math.max(1f, psycho.getPsychoTicks() - partialTick) / GameConstants.PSYCHO_TIMER;
        guiGraphics.pose().scale(150f * duration, 1f, 1f);
        guiGraphics.fill(0, 0, 1, 1, colour | ((int) (0.9f * 255f) << 24));
        guiGraphics.pose().popPose();
        guiGraphics.pose().popPose();

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate((float) (RANDOM.nextGaussian() / 3.0), (float) (RANDOM.nextGaussian() / 3.0), 0f);
        for (int i = 1; i <= 12; i++) {
            int tick = (player.tickCount - i) * 40;
            if ((player.tickCount - i) % 2 != 0) {
                continue;
            }
            RANDOM.setSeed(tick);
            float alpha = (12 - i) / 12f;
            guiGraphics.pose().pushPose();
            float moodScale = 0.2f + (GameConstants.PSYCHO_MODE_ARMOUR - psycho.armour) * 0.8f;
            float eyeScale = 0.8f;
            guiGraphics.pose().translate(
                    (RANDOM.nextFloat() - RANDOM.nextFloat()) * moodScale * i,
                    (RANDOM.nextFloat() - RANDOM.nextFloat()) * moodScale * i,
                    -i * 3f
            );
            ResourceLocation psychoFace = psycho.armour == GameConstants.PSYCHO_MODE_ARMOUR ? MOOD_PSYCHO : MOOD_PSYCHO_HIT;
            guiGraphics.blit(5, 6, 0, 14, 17, guiGraphics.sprites.getSprite(psychoFace), 1f, 1f, 1f, alpha);
            guiGraphics.pose().translate(
                    (RANDOM.nextFloat() - RANDOM.nextFloat()) * eyeScale * i,
                    (RANDOM.nextFloat() - RANDOM.nextFloat()) * eyeScale * i,
                    1f
            );
            guiGraphics.blit(5, 6, 0, 14, 17, guiGraphics.sprites.getSprite(MOOD_PSYCHO_EYES), 1f, 1f, 1f, alpha);
            guiGraphics.pose().popPose();
        }
        guiGraphics.pose().popPose();
    }

    private static final class TaskRenderer {
        public int index = 0;
        public float offset = -1f;
        public float alpha = 0.075f;
        public boolean present = false;
        public Component text = Component.empty();

        public boolean tick(PlayerMoodState.TrainTask present, float delta) {
            if (present != null) {
                this.text = Component.translatable("task." + (ClientStateCache.isKiller() ? "fake" : "feel"))
                        .append(Component.translatable("task." + present.getName()));
            }
            this.present = present != null;
            this.alpha = Mth.lerp(delta / 16f, this.alpha, present != null ? 1f : 0f);
            this.offset = Mth.lerp(delta / 32f, this.offset, this.index);
            return this.alpha < 0.075f || (((int) (this.alpha * 255.0f) << 24) & -67108864) == 0;
        }
    }
}
