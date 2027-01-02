package com.mike5321.appletrain.client.startup;

import com.mike5321.appletrain.client.screen.AppleTrainTitleScreen;
import com.mike5321.appletrain.client.screen.TitleMusicController;
import com.mike5321.appletrain.early.AppleTrainEarlyWindow;
import com.mike5321.appletrain.early.StartupScene;
import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.fml.loading.progress.ProgressMeter;
import net.neoforged.fml.loading.progress.StartupNotificationManager;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL30C;

import java.io.IOException;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Initial Minecraft {@link LoadingOverlay} handed off from {@link AppleTrainEarlyWindow}.
 * Continues rendering the exact same {@link StartupScene} clock, animation state, and GPU atlas
 * texture through the initial resource reload, then fades in place over the first stretch of track.
 */
public final class AppleTrainLoadingOverlay extends LoadingOverlay {
    private final Minecraft minecraft;
    private final ReloadInstance reload;
    private final Consumer<Optional<Throwable>> onFinish;
    private final AppleTrainEarlyWindow earlyWindow;
    private final StartupScene scene;
    private final ProgressMeter progressMeter;
    private DynamicTexture fallbackAtlas;
    private boolean fallbackAttempted;
    private float currentProgress;
    private long fadeOutStart = -1L;

    public AppleTrainLoadingOverlay(Minecraft minecraft, ReloadInstance reload,
                                    Consumer<Optional<Throwable>> onFinish,
                                    AppleTrainEarlyWindow earlyWindow) {
        super(minecraft, reload, onFinish, false);
        this.minecraft = minecraft;
        this.reload = reload;
        this.onFinish = onFinish;
        this.earlyWindow = earlyWindow;
        this.scene = earlyWindow.getScene();
        this.scene.setVolume(minecraft.options.getSoundSourceVolume(SoundSource.MASTER));
        this.progressMeter = StartupNotificationManager.prependProgressBar("Minecraft Progress", 1000);
    }

    public static Supplier<LoadingOverlay> newInstance(Supplier<Minecraft> mc,
                                                       Supplier<ReloadInstance> reload,
                                                       Consumer<Optional<Throwable>> handler,
                                                       AppleTrainEarlyWindow earlyWindow) {
        return () -> new AppleTrainLoadingOverlay(mc.get(), reload.get(), handler, earlyWindow);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        long millis = StartupScene.nowMillis();
        float fadeOutTimer = this.fadeOutStart > -1L ? (float) (millis - this.fadeOutStart) / 1000.0F : -1.0F;
        this.currentProgress = Mth.clamp(this.currentProgress * 0.95F + this.reload.getActualProgress() * 0.05F, 0.0F, 1.0F);
        this.progressMeter.setAbsolute(Mth.ceil(this.currentProgress * 1000));

        float duration = this.minecraft.screen instanceof AppleTrainTitleScreen ? 1.5F : 1.0F;
        float progress = Mth.clamp((fadeOutTimer - 1.0F) / duration, 0.0F, 1.0F);
        TitleMusicController.onStartupOverlay(
                fadeOutTimer,
                progress,
                this.minecraft.screen == null || this.minecraft.screen instanceof AppleTrainTitleScreen
        );
        float fade = 1 - progress;
        if (fadeOutTimer >= 1.0F) {
            if (this.minecraft.screen instanceof AppleTrainTitleScreen title) {
                fade = title.renderArrival(graphics, partialTick, progress);
            } else if (this.minecraft.screen != null) {
                this.minecraft.screen.render(graphics, 0, 0, partialTick);
                graphics.flush();
            }
        } else {
            GlStateManager._clearColor(0.0F, 0.0F, 0.0F, 1.0F);
            GlStateManager._clear(GlConst.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        }

        int fbWidth = this.minecraft.getWindow().getWidth();
        int fbHeight = this.minecraft.getWindow().getHeight();
        int textureId = resolveAtlasTextureId();

        if (textureId != 0 && fbWidth > 0 && fbHeight > 0 && fade > 0.0F) {
            RenderSystem.backupProjectionMatrix();
            Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
            modelViewStack.pushMatrix();
            modelViewStack.identity();
            RenderSystem.applyModelViewMatrix();
            try {
                GL30C.glViewport(0, 0, fbWidth, fbHeight);
                RenderSystem.enableBlend();
                RenderSystem.blendFunc(GlConst.GL_SRC_ALPHA, GlConst.GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager._activeTexture(GlConst.GL_TEXTURE0);
                RenderSystem.disableCull();
                RenderSystem.disableDepthTest();
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, fade);
                RenderSystem.setProjectionMatrix(
                        new Matrix4f().setOrtho(0.0F, fbWidth, 0.0F, fbHeight, 0.1F, -0.1F),
                        VertexSorting.ORTHOGRAPHIC_Z
                );
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                RenderSystem.setShaderTexture(0, textureId);

                BufferBuilder buffer = Tesselator.getInstance()
                        .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                float targetProgress = AppleTrainEarlyWindow.EARLY_PROGRESS_CAP
                        + (1.0F - AppleTrainEarlyWindow.EARLY_PROGRESS_CAP) * this.reload.getActualProgress();
                this.scene.emitQuads(fbWidth, fbHeight, targetProgress,
                        (x0, y0, u0, v0, x1, y1, u1, v1, x2, y2, u2, v2, x3, y3, u3, v3, argb) -> {
                            buffer.addVertex(x0, y0, 0.0F).setUv(u0, v0).setColor(argb);
                            buffer.addVertex(x1, y1, 0.0F).setUv(u1, v1).setColor(argb);
                            buffer.addVertex(x2, y2, 0.0F).setUv(u2, v2).setColor(argb);
                            buffer.addVertex(x3, y3, 0.0F).setUv(u3, v3).setColor(argb);
                        });
                BufferUploader.drawWithShader(buffer.buildOrThrow());
            } finally {
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                modelViewStack.popMatrix();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.restoreProjectionMatrix();
                RenderSystem.enableDepthTest();
                RenderSystem.enableCull();
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableBlend();
            }
        }

        if (progress >= 1.0F) {
            TitleMusicController.onStartupOverlayFinished();
            this.progressMeter.complete();
            this.minecraft.setOverlay(null);
            closeResources();
            return;
        }

        if (this.fadeOutStart == -1L && this.reload.isDone()) {
            long finished = StartupScene.nowMillis();
            try {
                this.reload.checkExceptions();
                this.onFinish.accept(Optional.empty());
            } catch (Throwable throwable) {
                this.onFinish.accept(Optional.of(throwable));
            }

            if (this.minecraft.screen != null) {
                this.minecraft.screen.init(
                        this.minecraft,
                        this.minecraft.getWindow().getGuiScaledWidth(),
                        this.minecraft.getWindow().getGuiScaledHeight()
                );
            }
            this.fadeOutStart = this.scene.scheduleFade(finished);
        }
    }

    private int resolveAtlasTextureId() {
        int earlyId = this.earlyWindow.getAtlasTextureId();
        if (earlyId != 0) {
            return earlyId;
        }
        if (this.fallbackAtlas == null && !this.fallbackAttempted) {
            this.fallbackAttempted = true;
            try {
                this.fallbackAtlas = StartupAnimation.loadAtlasTexture();
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("Unable to load fallback AppleTrain startup atlas", e);
            }
        }
        return this.fallbackAtlas != null ? this.fallbackAtlas.getId() : 0;
    }

    private void closeResources() {
        if (this.fallbackAtlas != null) {
            this.fallbackAtlas.close();
            this.fallbackAtlas = null;
        }
        this.earlyWindow.close();
    }
}
