package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

public final class ModItemTags {
    public static final TagKey<Item> GUNS = create("guns");
    public static final TagKey<Item> PSYCHOSIS_ITEMS = create("psychosis_items");

    private ModItemTags() {
    }

    private static TagKey<Item> create(String id) {
        return TagKey.create(Registries.ITEM, AppleTrainMod.id(id));
    }
}
