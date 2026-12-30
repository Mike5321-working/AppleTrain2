package com.mike5321.appletrain.game;

import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.function.Supplier;

/** Wire order is stable. A bit identifies one existing stack, never a client-supplied item ID. */
public enum Luggage {
    NOTE(ModItems.NOTE, 1),
    MOJITO(ModItems.MOJITO, 1),
    CHAMPAGNE(ModItems.CHAMPAGNE, 1),
    FIRECRACKER(ModItems.FIRECRACKER, 2),
    MEDKIT(ModItems.MEDKIT, 2);

    public static final int BUDGET = 3;
    public static final List<Luggage> OPTIONS = List.of(values());
    private final Supplier<Item> item;
    public final int cost;

    Luggage(Supplier<Item> item, int cost) {
        this.item = item;
        this.cost = cost;
    }

    public ItemStack stack() {
        return new ItemStack(item.get());
    }

    public int bit() {
        return 1 << ordinal();
    }

    public boolean in(int mask) {
        return (mask & bit()) != 0;
    }

    public static int cost(int mask) {
        int cost = 0;
        for (Luggage option : OPTIONS) {
            if (option.in(mask)) cost += option.cost;
        }
        return cost;
    }

    public static boolean valid(int mask) {
        return mask >= 0 && mask < (1 << OPTIONS.size()) && cost(mask) <= BUDGET;
    }
}
