package com.mike5321.appletrain.client.screen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.early.StartupScene;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

import java.io.IOException;

/** A gently bowed cover. The final column extends its moving shadow over the landscape. */
final class TitleCover {
    private static ShaderInstance shader;

    static void registerShader(RegisterShadersEvent event) {
        shader = null;
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), AppleTrainMod.id("title_cover"),
                    DefaultVertexFormat.POSITION), loaded -> shader = loaded);
        } catch (IOException e) {
            AppleTrainMod.LOGGER.warn("Using a fade for the opening cover", e);
        }
    }

    static boolean available() {
        return shader != null;
    }

    static void render(GuiGraphics g, Window window, ResourceLocation atlas, float t) {
        if (t >= .94f) return;
        float w = (float) (window.getWidth() / window.getGuiScale());
        float h = (float) (window.getHeight() / window.getGuiScale());
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, atlas);
            shader.safeGetUniform("Page").set(w, h, t, StartupScene.wordmarkWidth(w, h));
            BufferBuilder mesh = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            int columns = 64, rows = 10;
            for (int i = 0; i <= columns; i++) {
                float x = (float) i / columns;
                float right = i == columns ? 1.19f : (float) (i + 1) / columns;
                for (int j = 0; j < rows; j++) {
                    float y = (float) j / rows, bottom = (float) (j + 1) / rows;
                    mesh.addVertex(x, y, 0);
                    mesh.addVertex(x, bottom, 0);
                    mesh.addVertex(right, bottom, 0);
                    mesh.addVertex(right, y, 0);
                }
            }
            BufferUploader.drawWithShader(mesh.buildOrThrow());
        } finally {
            RenderSystem.disableBlend();
        }
    }
}
