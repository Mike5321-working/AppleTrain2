package com.mike5321.appletrain.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.client.startup.StartupAnimation;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.neoforged.neoforge.client.loading.NeoForgeLoadingOverlay;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the initial NeoForge overlay uses this renderer. Keep its reload and window lifecycle intact. */
@Mixin(value = NeoForgeLoadingOverlay.class, remap = false)
public abstract class StartupOverlayMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private ReloadInstance reload;
    @Shadow private long fadeOutStart;

    @Unique private StartupAnimation appletrain$animation;
    @Unique private boolean appletrain$initialized;

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/BufferUploader;drawWithShader(Lcom/mojang/blaze3d/vertex/MeshData;)V"))
    private void appletrain$drawSplash(MeshData mesh, Operation<Void> original) {
        if (!appletrain$initialized) {
            appletrain$initialized = true;
            appletrain$animation = StartupAnimation.open(minecraft);
        }
        if (appletrain$animation == null) {
            original.call(mesh);
            return;
        }

        // Discard the border and early-window quads. The second pass already has the
        // framebuffer projection, texture shader, blend mode and menu fade we need.
        boolean textured = mesh.drawState().format() == DefaultVertexFormat.POSITION_TEX_COLOR;
        mesh.close();
        if (textured) {
            appletrain$animation.render(minecraft.getWindow(), reload.getActualProgress());
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void appletrain$afterRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (appletrain$animation == null) return;
        if (minecraft.getOverlay() != (Object) this) {
            appletrain$animation.close();
            appletrain$animation = null;
        } else if (fadeOutStart != -1L) {
            // NeoForge has already checked exceptions and invoked its finish callback.
            fadeOutStart = appletrain$animation.scheduleFade(fadeOutStart);
        }
    }
}
