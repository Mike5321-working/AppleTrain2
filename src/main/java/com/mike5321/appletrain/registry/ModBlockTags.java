package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

public final class ModBlockTags {
    public static final TagKey<Block> BRANCHES = create("branches");
    public static final TagKey<Block> VENT_SHAFTS = create("vent_shafts");
    public static final TagKey<Block> VENT_HATCHES = create("vent_hatches");
    public static final TagKey<Block> WALKWAYS = create("walkways");
    public static final TagKey<Block> SPRINKLERS = create("sprinklers");

    private ModBlockTags() {
    }

    private static TagKey<Block> create(String id) {
        return TagKey.create(Registries.BLOCK, AppleTrainMod.id(id));
    }
}
