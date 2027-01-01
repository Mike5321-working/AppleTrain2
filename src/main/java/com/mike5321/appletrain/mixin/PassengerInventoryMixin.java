package com.mike5321.appletrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.game.PassengerInventory;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Inventory.class)
abstract class PassengerInventoryMixin {
    @Shadow @Final public Player player;
    @Shadow public int selected;

    @Inject(method = "getFreeSlot", at = @At("HEAD"), cancellable = true)
    private void appletrain$free(CallbackInfoReturnable<Integer> result) {
        if (PassengerInventory.active(player)) result.setReturnValue(PassengerInventory.free((Inventory)(Object)this));
    }

    @Inject(method = "getSlotWithRemainingSpace", at = @At("HEAD"), cancellable = true)
    private void appletrain$noStack(ItemStack stack, CallbackInfoReturnable<Integer> result) {
        if (PassengerInventory.active(player)) result.setReturnValue(-1);
    }

    @Inject(method = "add(ILnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"), cancellable = true)
    private void appletrain$insert(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (PassengerInventory.active(player)) {
            result.setReturnValue(PassengerInventory.insert((Inventory)(Object)this, slot, stack));
        }
    }

    // Vanilla splits BEFORE calling add(slot, ...). Keep bound Baiyu stacks intact while capping ordinary items to 1.
    @ModifyExpressionValue(method = "placeItemBackInInventory(Lnet/minecraft/world/item/ItemStack;Z)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getMaxStackSize()I"))
    private int appletrain$returnSize(int normal, @Local(argsOnly = true) ItemStack stack) {
        return PassengerInventory.active(player) ? Math.min(normal, PassengerInventory.maxAllowed(stack)) : normal;
    }

    @Inject(method = "swapPaint", at = @At("HEAD"), cancellable = true)
    private void appletrain$scroll(double delta, CallbackInfo ci) {
        if (PassengerInventory.active(player)) {
            if (selected == PassengerInventory.EMPTY_HAND) selected = delta > 0 ? PassengerInventory.SIZE - 1 : 0;
            else selected = Math.floorMod(selected - (int)Math.signum(delta), PassengerInventory.SIZE);
            ci.cancel();
        }
    }
}
