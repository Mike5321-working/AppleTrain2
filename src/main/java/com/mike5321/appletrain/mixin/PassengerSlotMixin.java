package com.mike5321.appletrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.game.PassengerInventory;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Slot.class)
abstract class PassengerSlotMixin {
    @Shadow @Final public Container container;
    @Shadow public abstract int getContainerSlot();

    @ModifyReturnValue(method = "mayPlace", at = @At("RETURN"))
    private boolean appletrain$visible(boolean original) {
        return original && (PassengerInventory.visible(getContainerSlot())
                || !(container instanceof Inventory inv) || !PassengerInventory.active(inv.player));
    }

    @ModifyReturnValue(method = "getMaxStackSize(Lnet/minecraft/world/item/ItemStack;)I", at = @At("RETURN"))
    private int appletrain$limit(int original, @Local(argsOnly = true) ItemStack stack) {
        return container instanceof Inventory inv && PassengerInventory.active(inv.player)
                ? Math.min(PassengerInventory.maxAllowed(stack), original) : original;
    }
}
