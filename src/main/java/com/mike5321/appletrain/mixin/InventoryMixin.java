package com.mike5321.appletrain.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.player.PlayerPsychoState;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Inventory.class)
public class InventoryMixin {
    @Shadow
    @Final
    public Player player;

    @WrapMethod(method = "swapPaint")
    private void appletrain$lockBatDuringPsycho(double direction, Operation<Void> original) {
        int oldSlot = this.player.getInventory().selected;
        original.call(direction);
        PlayerPsychoState psycho = this.player.getData(ModAttachments.PLAYER_PSYCHO);
        if (psycho.getPsychoTicks() > 0
                && this.player.getInventory().getItem(oldSlot).is(ModItems.BAT.get())
                && !this.player.getInventory().getItem(this.player.getInventory().selected).is(ModItems.BAT.get())) {
            this.player.getInventory().selected = oldSlot;
        }
    }
}
