package com.mike5321.appletrain.item;

import com.mike5321.appletrain.registry.ModCosmetics;
import com.mike5321.appletrain.registry.ModDataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Implemented by weapons supporting selectable skins (Knife, Revolver).
 * Replaces Wathe's ItemMixin by tagging the OWNER component directly in inventoryTick().
 */
public interface SkinnedItem {
    ModCosmetics.ItemSkinsManager getSkinManager();

    default void ensureOwnerComponent(ItemStack stack, Entity entity) {
        if (entity instanceof Player player) {
            String uuid = player.getStringUUID();
            if (!uuid.equals(stack.get(ModDataComponents.OWNER.get()))) {
                stack.set(ModDataComponents.OWNER.get(), uuid);
            }
        }
    }
}
