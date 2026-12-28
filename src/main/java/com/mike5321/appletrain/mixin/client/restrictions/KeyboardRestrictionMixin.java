package com.mike5321.appletrain.mixin.client.restrictions;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.client.KeyboardHandler;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Blocks F3 debug shortcuts (except F3+F4 gamemode switcher for operators) while restrictions are active.
 */
@Mixin(KeyboardHandler.class)
public class KeyboardRestrictionMixin {
    @WrapMethod(method = "handleDebugKeys")
    private boolean appletrain$disableF3Keybinds(int key, Operation<Boolean> original) {
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            return key == GLFW.GLFW_KEY_F4 && original.call(key);
        }
        return original.call(key);
    }
}
