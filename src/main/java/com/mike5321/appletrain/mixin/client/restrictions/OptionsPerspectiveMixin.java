package com.mike5321.appletrain.mixin.client.restrictions;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mike5321.appletrain.client.state.ClientStateCache;
import net.minecraft.client.CameraType;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Locks camera perspective to first-person for alive survival/adventure players when restrictions are enabled.
 */
@Mixin(Options.class)
public class OptionsPerspectiveMixin {
    @ModifyReturnValue(method = "getCameraType", at = @At("RETURN"))
    private CameraType appletrain$lockFirstPerson(CameraType original) {
        if (ClientStateCache.shouldEnforceRestrictionsForLocalPlayer()) {
            return CameraType.FIRST_PERSON;
        }
        return original;
    }
}
