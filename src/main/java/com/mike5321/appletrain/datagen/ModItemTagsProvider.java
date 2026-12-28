package com.mike5321.appletrain.datagen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModItemTags;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.data.tags.ItemTagsProvider;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.data.ExistingFileHelper;

import java.util.concurrent.CompletableFuture;

final class ModItemTagsProvider extends ItemTagsProvider {
    ModItemTagsProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookup,
                        CompletableFuture<TagLookup<Block>> blockTags, ExistingFileHelper files) {
        super(output, lookup, blockTags, AppleTrainMod.MOD_ID, files);
    }

    @Override
    protected void addTags(HolderLookup.Provider lookup) {
        tag(ModItemTags.GUNS).add(ModItems.REVOLVER.get(), ModItems.DERRINGER.get());
        tag(ModItemTags.PSYCHOSIS_ITEMS).add(
                Items.AIR, ModItems.LETTER.get(), ModItems.FIRECRACKER.get(), ModItems.KNIFE.get(),
                ModItems.REVOLVER.get(), ModItems.GRENADE.get(), ModItems.POISON_VIAL.get(),
                ModItems.SCORPION.get(), ModItems.LOCKPICK.get(), ModItems.CROWBAR.get(), ModItems.BODY_BAG.get());
    }
}
