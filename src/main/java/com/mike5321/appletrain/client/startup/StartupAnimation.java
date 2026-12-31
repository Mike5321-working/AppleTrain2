package com.mike5321.appletrain.client.startup;

import com.mike5321.appletrain.early.StartupScene;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.opengl.GL30C;

import java.io.IOException;
import java.io.InputStream;

/**
 * Fallback startup animation renderer used by {@code StartupOverlayMixin} only when NeoForge's
 * default {@code NeoForgeLoadingOverlay} is active (e.g., if early window override was disabled).
 */
public final class StartupAnimation implements AutoCloseable {
    private final DynamicTexture atlas;
    private final StartupScene scene;

    static DynamicTexture loadAtlasTexture() throws IOException {
        try (InputStream input = StartupScene.resource("atlas.png")) {
            DynamicTexture texture = new DynamicTexture(NativeImage.read(input));
            // The 4x artwork is often drawn at less than one eighth of its native size.
            texture.bind();
            GL30C.glTexParameteri(GL30C.GL_TEXTURE_2D, GL30C.GL_TEXTURE_MAX_LEVEL, 3);
            GL30C.glTexParameteri(GL30C.GL_TEXTURE_2D, GL30C.GL_TEXTURE_MAX_LOD, 3);
            GL30C.glGenerateMipmap(GL30C.GL_TEXTURE_2D);
            return texture;
        }
    }

    public static StartupAnimation open(Minecraft minecraft) {
        try {
            return new StartupAnimation(
                    loadAtlasTexture(),
                    minecraft.options.getSoundSourceVolume(SoundSource.MASTER)
            );
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Using the default NeoForge loading screen", e);
            return null;
        }
    }

    private StartupAnimation(DynamicTexture atlas, float volume) {
        this.atlas = atlas;
        this.scene = new StartupScene(volume, Util::getMillis);
        this.scene.startIfNeeded();
    }

    public long scheduleFade(long finished) {
        return this.scene.scheduleFade(finished);
    }

    public void render(Window window, float actualProgress, StartupScene.Arrival arrival) {
        if (arrival != null) RenderSystem.setShaderColor(1, 1, 1, 1);
        float w = window.getWidth();
        float h = window.getHeight();
        // NeoForge sets nearest-neighbour filtering on the bound texture before this pass.
        this.atlas.setFilter(true, true);
        RenderSystem.setShaderTexture(0, this.atlas.getId());
        BufferBuilder buffer = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        this.scene.emitQuads(w, h, actualProgress, arrival,
                (x0, y0, u0, v0, x1, y1, u1, v1, x2, y2, u2, v2, x3, y3, u3, v3, argb) -> {
                    buffer.addVertex(x0, y0, 0.0F).setUv(u0, v0).setColor(argb);
                    buffer.addVertex(x1, y1, 0.0F).setUv(u1, v1).setColor(argb);
                    buffer.addVertex(x2, y2, 0.0F).setUv(u2, v2).setColor(argb);
                    buffer.addVertex(x3, y3, 0.0F).setUv(u3, v3).setColor(argb);
                });
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    @Override
    public void close() {
        this.atlas.close();
    }
}
