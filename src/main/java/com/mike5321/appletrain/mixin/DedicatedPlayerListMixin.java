package com.mike5321.appletrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.config.ServerConfig;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DedicatedPlayerList.class)
public class DedicatedPlayerListMixin {
    @WrapOperation(
            method = "<init>",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/dedicated/DedicatedPlayerList;setViewDistance(I)V")
    )
    private void appletrain$forceServerViewDistance(DedicatedPlayerList instance, int viewDistance, Operation<Void> original) {
        original.call(instance, ServerConfig.isForceServerViewDistance() ? 32 : viewDistance);
    }
}
