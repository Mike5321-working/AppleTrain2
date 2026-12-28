package com.mike5321.appletrain.mixin.client.restrictions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Suppresses restricted vanilla keybindings (jump, chat, command, swap-hand, drop, F5, advancements)
 * for alive survival/adventure players when server gameplay restrictions are enabled.
 */
@Mixin(KeyMapping.class)
public abstract class KeyMappingRestrictionMixin {
    @Unique
    private boolean appletrain$shouldSuppressKey() {
        if (!ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) {
            return false;
        }
        Options options = mc.options;
        Object self = this;
        return self == options.keySwapOffhand
                || self == options.keyChat
                || self == options.keyCommand
                || self == options.keyJump
                || self == options.keyTogglePerspective
                || self == options.keyDrop
                || self == options.keyAdvancements;
    }

    @ModifyReturnValue(method = "consumeClick", at = @At("RETURN"))
    private boolean appletrain$restrainConsumeClick(boolean original) {
        return !this.appletrain$shouldSuppressKey() && original;
    }

    @ModifyReturnValue(method = "isDown", at = @At("RETURN"))
    private boolean appletrain$restrainIsDown(boolean original) {
        return !this.appletrain$shouldSuppressKey() && original;
    }

    @ModifyReturnValue(method = "matches", at = @At("RETURN"))
    private boolean appletrain$restrainMatches(boolean original) {
        return !this.appletrain$shouldSuppressKey() && original;
    }
}
