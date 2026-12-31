package com.mike5321.appletrain.mixin;

import com.mike5321.appletrain.game.PassengerInventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
abstract class PassengerMenuMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void appletrain$restrict(int id, int button, ClickType type, Player player, CallbackInfo ci) {
        if (!PassengerInventory.active(player)) return;
        AbstractContainerMenu menu = (AbstractContainerMenu)(Object)this;
        if (menu instanceof InventoryMenu) {
            // The bag only sends atomic position swaps. No crafting, armour or cursor storage.
            if (type != ClickType.SWAP || !PassengerInventory.visible(id - InventoryMenu.USE_ROW_SLOT_START)
                    || !PassengerInventory.visible(button)) ci.cancel();
        } else if (type == ClickType.SWAP && (!PassengerInventory.visible(button)
                || id < 0 || id >= menu.slots.size() || menu.getSlot(id).getItem().getCount() > 1)) {
            ci.cancel();
        }
    }
}
