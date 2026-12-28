package com.mike5321.appletrain.util;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * Represents a purchasable item or ability in the killer shop.
 */
public class ShopEntry {
    private final ItemStack stack;
    private final int price;
    private final Type type;

    public enum Type {
        WEAPON("gui/shop_slot_weapon"),
        POISON("gui/shop_slot_poison"),
        TOOL("gui/shop_slot_tool");

        private final ResourceLocation texture;

        Type(String texture) {
            this.texture = AppleTrainMod.id(texture);
        }

        public ResourceLocation getTexture() {
            return this.texture;
        }
    }

    public ShopEntry(ItemStack stack, int price, Type type) {
        this.stack = stack;
        this.price = price;
        this.type = type;
    }

    public boolean onBuy(@NotNull Player player) {
        if (player.level().getData(ModAttachments.GAME_STATE).canUseKillerFeatures(player)) {
            return insertStackInFreeSlot(player, this.stack.copy());
        }
        return false;
    }

    public static boolean insertStackInFreeSlot(@NotNull Player player, ItemStack stackToInsert) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) {
                player.getInventory().setItem(i, stackToInsert);
                return true;
            }
        }
        return false;
    }

    public ItemStack stack() {
        return this.stack;
    }

    public int price() {
        return this.price;
    }

    public Type type() {
        return this.type;
    }
}
