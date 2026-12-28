package com.mike5321.appletrain.mixin.client.restrictions;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.InBedChatScreen;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Hides the chat input box and blocks chat typing while sleeping when gameplay restrictions are active,
 * leaving only the Leave Bed button and ESC wake-up key functional.
 */
@Mixin(InBedChatScreen.class)
public abstract class SleepingChatScreenMixin extends ChatScreen {
    @Shadow
    private Button leaveBedButton;

    @Shadow
    private void sendWakeUp() {
        throw new AssertionError();
    }

    public SleepingChatScreenMixin(String initial) {
        super(initial);
    }

    @WrapMethod(method = "render")
    private void appletrain$onlyRenderLeaveBedButton(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick, Operation<Void> original) {
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            if (this.leaveBedButton != null) {
                this.leaveBedButton.render(guiGraphics, mouseX, mouseY, partialTick);
            }
        } else {
            original.call(guiGraphics, mouseX, mouseY, partialTick);
        }
    }

    @WrapMethod(method = "charTyped")
    private boolean appletrain$disableSleepChatTyping(char codePoint, int modifiers, Operation<Boolean> original) {
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            return false;
        }
        return original.call(codePoint, modifiers);
    }

    @WrapMethod(method = "keyPressed")
    private boolean appletrain$disableSleepChatKeys(int keyCode, int scanCode, int modifiers, Operation<Boolean> original) {
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                this.sendWakeUp();
            }
            return false;
        }
        return original.call(keyCode, scanCode, modifiers);
    }

    @WrapMethod(method = "onPlayerWokeUp")
    private void appletrain$alwaysCloseOnWake(Operation<Void> original) {
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            if (this.minecraft != null) {
                this.minecraft.setScreen(null);
            }
            return;
        }
        original.call();
    }
}
