package com.mike5321.appletrain.client.gui;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.config.ClientConfig;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.lwjgl.opengl.GL11;

import java.io.IOException;

/** Screen-space crystalline ice. Capture the colour buffer before drawing to avoid texture feedback. */
public final class WindowFrost {
    private static final ResourceLocation TEXTURE = AppleTrainMod.id("textures/misc/window_frost.png");
    private static ShaderInstance shader;
    private static int scene = -1;
    private static int width, height;

    private WindowFrost() {}

    public static void registerShader(RegisterShadersEvent event) {
        shader = null;
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), AppleTrainMod.id("window_frost"),
                    DefaultVertexFormat.POSITION_TEX), loaded -> shader = loaded);
        } catch (IOException ex) {
            AppleTrainMod.LOGGER.warn("Frost refraction unavailable, using translucent ice", ex);
        }
    }

    static void release() {
        if (scene != -1) {
            TextureUtil.releaseTextureId(scene);
            scene = -1;
        }
    }

    private static void captureScene() {
        var target = Minecraft.getInstance().getMainRenderTarget();
        if (scene == -1 || width != target.width || height != target.height) {
            release();
            width = target.width;
            height = target.height;
            scene = TextureUtil.generateTextureId();
            TextureUtil.prepareImage(scene, width, height);
            RenderSystem.bindTexture(scene);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
        }
        RenderSystem.bindTexture(scene);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
        RenderSystem.bindTexture(0);
    }

    static void render(GuiGraphics gui, float coverage, boolean thaw, float time) {
        int w = gui.guiWidth(), h = gui.guiHeight();
        gui.flush();
        int previous = RenderSystem.getShaderTexture(1);
        RenderSystem.enableBlend();
        try {
            if (shader == null || ClientConfig.isUltraPerfMode()) {
                // A black background adds no light. Never cover the centre on a shader failure.
                RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
                gui.setColor(1, 1, 1, coverage * 0.72f);
                gui.blit(TEXTURE, 0, 0, 0, 0, w, h, w, h);
                return;
            }
            captureScene();
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            float yaw = camera.getYRot() * Mth.DEG_TO_RAD;
            float pitch = camera.getXRot() * Mth.DEG_TO_RAD;
            float glint = ClientConfig.isScreenShakeDisabled() ? 0 : 0.07f * Mth.sin(time * 0.055f);
            shader.safeGetUniform("Ice").set(coverage, 0.52f * Mth.sin(yaw) + glint,
                    -0.32f + 0.47f * Mth.sin(pitch), thaw ? 1f : 0f);
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, TEXTURE);
            RenderSystem.setShaderTexture(1, scene);
            var mat = gui.pose().last().pose();
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            buffer.addVertex(mat, 0, h, 0).setUv(0, 1);
            buffer.addVertex(mat, w, h, 0).setUv(1, 1);
            buffer.addVertex(mat, w, 0, 0).setUv(1, 0);
            buffer.addVertex(mat, 0, 0, 0).setUv(0, 0);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            RenderSystem.setShaderTexture(1, previous);
            gui.setColor(1, 1, 1, 1);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }
}
