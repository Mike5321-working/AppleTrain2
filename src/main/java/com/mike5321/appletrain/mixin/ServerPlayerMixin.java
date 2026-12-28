package com.mike5321.appletrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mike5321.appletrain.event.GameplayEventHandler;
import com.mojang.datafixers.util.Either;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
public class ServerPlayerMixin {
    /**
     * Suppresses vanilla's "sleep.not_possible" overlay when PLAYERS_SLEEPING_PERCENTAGE is set to 9999.
     */
    @WrapOperation(
            method = "startSleepInBed",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;displayClientMessage(Lnet/minecraft/network/chat/Component;Z)V")
    )
    private void appletrain$suppressSleepNotPossibleMessage(ServerPlayer instance, Component message, boolean overlay, Operation<Void> original) {
    }

    /**
     * Schedules bed scorpion sting check 40 ticks after successfully entering a bed.
     */
    @Inject(method = "startSleepInBed", at = @At("TAIL"))
    private void appletrain$scheduleBedPoison(BlockPos at, CallbackInfoReturnable<Either<Player.BedSleepingProblem, Unit>> cir) {
        if (cir.getReturnValue() != null && cir.getReturnValue().right().isPresent()) {
            GameplayEventHandler.scheduleBedPoison((ServerPlayer) (Object) this);
        }
    }
}
