package com.mike5321.appletrain.mixin.client;

import com.mike5321.appletrain.client.screen.TrainJoin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ToastComponent.class)
public abstract class JoinToastMixin {
    // Leave join notifications in the vanilla queue so they get their full time once the world is visible.
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void appletrain$deferJoinToasts(GuiGraphics graphics, CallbackInfo ci) {
        if (TrainJoin.isArriving(Minecraft.getInstance().screen)) ci.cancel();
    }
}
