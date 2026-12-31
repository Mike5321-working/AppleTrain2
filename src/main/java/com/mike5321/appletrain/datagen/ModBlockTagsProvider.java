package com.mike5321.appletrain.datagen;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModBlockTags;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.tags.BlockTags;
import net.neoforged.neoforge.common.data.BlockTagsProvider;
import net.neoforged.neoforge.common.data.ExistingFileHelper;

import java.util.concurrent.CompletableFuture;

import static com.mike5321.appletrain.registry.ModBlocks.*;

final class ModBlockTagsProvider extends BlockTagsProvider {
    ModBlockTagsProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookup, ExistingFileHelper files) {
        super(output, lookup, AppleTrainMod.MOD_ID, files);
    }

    @Override
    protected void addTags(HolderLookup.Provider lookup) {
        tag(ModBlockTags.BRANCHES).add(
                STAINLESS_STEEL_BRANCH.get(), DARK_STEEL_BRANCH.get(), OAK_BRANCH.get(), SPRUCE_BRANCH.get(),
                BIRCH_BRANCH.get(), JUNGLE_BRANCH.get(), ACACIA_BRANCH.get(), DARK_OAK_BRANCH.get(),
                MANGROVE_BRANCH.get(), CHERRY_BRANCH.get(), BAMBOO_POLE.get(), CRIMSON_STIPE.get(),
                WARPED_STIPE.get(), STRIPPED_OAK_BRANCH.get(), STRIPPED_SPRUCE_BRANCH.get(),
                STRIPPED_BIRCH_BRANCH.get(), STRIPPED_JUNGLE_BRANCH.get(), STRIPPED_ACACIA_BRANCH.get(),
                STRIPPED_DARK_OAK_BRANCH.get(), STRIPPED_MANGROVE_BRANCH.get(), STRIPPED_CHERRY_BRANCH.get(),
                STRIPPED_BAMBOO_POLE.get(), STRIPPED_CRIMSON_STIPE.get(), STRIPPED_WARPED_STIPE.get());
        tag(ModBlockTags.SPRINKLERS).add(STAINLESS_STEEL_SPRINKLER.get(), GOLD_SPRINKLER.get());
        tag(ModBlockTags.VENT_HATCHES).add(
                STAINLESS_STEEL_VENT_HATCH.get(), DARK_STEEL_VENT_HATCH.get(), TARNISHED_GOLD_VENT_HATCH.get());
        tag(ModBlockTags.VENT_SHAFTS).add(
                STAINLESS_STEEL_VENT_SHAFT.get(), DARK_STEEL_VENT_SHAFT.get(), TARNISHED_GOLD_VENT_SHAFT.get());
        tag(ModBlockTags.WALKWAYS).add(
                METAL_SHEET_WALKWAY.get(), STAINLESS_STEEL_WALKWAY.get(), DARK_STEEL_WALKWAY.get());

        tag(BlockTags.BEDS).add(WHITE_TRIMMED_BED.get(), RED_TRIMMED_BED.get());
        tag(BlockTags.CLIMBABLE).addTag(ModBlockTags.VENT_SHAFTS).add(STAINLESS_STEEL_LADDER.get());
        tag(BlockTags.DOORS).add(METAL_SHEET_DOOR.get(), COCKPIT_DOOR.get());
        tag(BlockTags.ENCHANTMENT_POWER_PROVIDER).add(
                MAHOGANY_BOOKSHELF.get(), BUBINGA_BOOKSHELF.get(), EBONY_BOOKSHELF.get());
        tag(BlockTags.FENCE_GATES);
        tag(BlockTags.GUARDED_BY_PIGLINS).add(
                TARNISHED_GOLD.get(), TARNISHED_GOLD_STAIRS.get(), TARNISHED_GOLD_SLAB.get(),
                TARNISHED_GOLD_WALL.get(), TARNISHED_GOLD_PILLAR.get(), GOLD.get(), GOLD_STAIRS.get(),
                GOLD_SLAB.get(), GOLD_WALL.get(), GOLD_PILLAR.get(), PRISTINE_GOLD.get(),
                PRISTINE_GOLD_STAIRS.get(), PRISTINE_GOLD_SLAB.get(), PRISTINE_GOLD_WALL.get(),
                PRISTINE_GOLD_PILLAR.get(), TARNISHED_GOLD_VENT_HATCH.get(), TARNISHED_GOLD_VENT_SHAFT.get(),
                GOLD_BAR.get(), GOLD_LEDGE.get(), TRIMMED_LANTERN.get(), WALL_LAMP.get(), GOLD_ORNAMENT.get());
        tag(BlockTags.INSIDE_STEP_SOUND_BLOCKS).addTag(ModBlockTags.WALKWAYS).add(
                MAHOGANY_PANEL.get(), BUBINGA_PANEL.get(), EBONY_PANEL.get()).addTag(ModBlockTags.VENT_SHAFTS);
        tag(BlockTags.MINEABLE_WITH_AXE).addTag(ModBlockTags.BRANCHES).add(
                MAHOGANY_HERRINGBONE.get(), MAHOGANY_HERRINGBONE_STAIRS.get(), MAHOGANY_HERRINGBONE_SLAB.get(),
                SMOOTH_MAHOGANY.get(), SMOOTH_MAHOGANY_STAIRS.get(), SMOOTH_MAHOGANY_SLAB.get(),
                MAHOGANY_CABINET.get(), MAHOGANY_PANEL.get(), BUBINGA_HERRINGBONE.get(),
                BUBINGA_HERRINGBONE_STAIRS.get(), BUBINGA_HERRINGBONE_SLAB.get(), SMOOTH_BUBINGA.get(),
                SMOOTH_BUBINGA_STAIRS.get(), SMOOTH_BUBINGA_SLAB.get(), BUBINGA_CABINET.get(), BUBINGA_PANEL.get(),
                EBONY_HERRINGBONE.get(), EBONY_HERRINGBONE_STAIRS.get(), EBONY_HERRINGBONE_SLAB.get(),
                SMOOTH_EBONY.get(), SMOOTH_EBONY_STAIRS.get(), SMOOTH_EBONY_SLAB.get(), EBONY_CABINET.get(),
                EBONY_PANEL.get(), PANEL_STRIPES.get(), TRIMMED_RAILING.get(), TRIMMED_RAILING_POST.get(),
                DIAGONAL_TRIMMED_RAILING.get(), TRIMMED_EBONY_STAIRS.get(), WHITE_LOUNGE_COUCH.get(),
                WHITE_OTTOMAN.get(), WHITE_TRIMMED_BED.get(), RED_TRIMMED_BED.get(), BLUE_LOUNGE_COUCH.get(),
                GREEN_LOUNGE_COUCH.get(), RED_LEATHER_COUCH.get(), BROWN_LEATHER_COUCH.get(),
                BEIGE_LEATHER_COUCH.get(), COFFEE_TABLE.get(), BAR_TABLE.get(), BAR_STOOL.get(),
                SMALL_BUTTON.get(), ELEVATOR_BUTTON.get(), MAHOGANY_BOOKSHELF.get(), BUBINGA_BOOKSHELF.get(),
                EBONY_BOOKSHELF.get());
        tag(BlockTags.MINEABLE_WITH_PICKAXE).addTag(ModBlockTags.VENT_SHAFTS).add(
                STAINLESS_STEEL_VENT_HATCH.get(), DARK_STEEL_VENT_HATCH.get(), TARNISHED_GOLD_VENT_HATCH.get(),
                TARNISHED_GOLD.get(), TARNISHED_GOLD_STAIRS.get(), TARNISHED_GOLD_SLAB.get(),
                TARNISHED_GOLD_WALL.get(), TARNISHED_GOLD_PILLAR.get(), GOLD.get(), GOLD_STAIRS.get(),
                GOLD_SLAB.get(), GOLD_WALL.get(), GOLD_PILLAR.get(), PRISTINE_GOLD.get(),
                PRISTINE_GOLD_STAIRS.get(), PRISTINE_GOLD_SLAB.get(), PRISTINE_GOLD_WALL.get(),
                PRISTINE_GOLD_PILLAR.get(), METAL_SHEET.get(), METAL_SHEET_STAIRS.get(), METAL_SHEET_SLAB.get(),
                METAL_SHEET_DOOR.get(), COCKPIT_DOOR.get(), METAL_SHEET_WALKWAY.get(),
                STAINLESS_STEEL_LADDER.get(), STAINLESS_STEEL.get(), STAINLESS_STEEL_STAIRS.get(),
                STAINLESS_STEEL_SLAB.get(), STAINLESS_STEEL_WALKWAY.get(), STAINLESS_STEEL_PILLAR.get(),
                DOCKING_BLOCK.get(), DARK_STEEL.get(), DARK_STEEL_STAIRS.get(), DARK_STEEL_SLAB.get(), DARK_STEEL_WALKWAY.get(),
                DARK_STEEL_PILLAR.get(), RHOMBUS_GLASS.get(), HULL_GLASS.get(), RHOMBUS_HULL_GLASS.get(),
                GOLDEN_GLASS_PANEL.get(), CULLING_GLASS.get(), MARBLE.get(), MARBLE_STAIRS.get(),
                MARBLE_SLAB.get(), MARBLE_TILES.get(), MARBLE_TILE_STAIRS.get(), MARBLE_TILE_SLAB.get(),
                DARK_MARBLE.get(), DARK_MARBLE_STAIRS.get(), DARK_MARBLE_SLAB.get(), MARBLE_MOSAIC.get(),
                WHITE_HULL.get(), WHITE_HULL_STAIRS.get(), WHITE_HULL_SLAB.get(), CULLING_WHITE_HULL.get(),
                BLACK_HULL.get(), BLACK_HULL_STAIRS.get(), BLACK_HULL_SLAB.get(), CULLING_BLACK_HULL.get(),
                BLACK_HULL_SHEETS.get(), BLACK_HULL_SHEET_STAIRS.get(), BLACK_HULL_SHEET_SLAB.get(),
                CARGO_BOX.get(), GOLD_BAR.get(), GOLD_LEDGE.get(), STAINLESS_STEEL_BAR.get(),
                TRIMMED_LANTERN.get(), WALL_LAMP.get(), NEON_PILLAR.get(), NEON_TUBE.get())
                .addTag(ModBlockTags.SPRINKLERS).add(
                ANTHRACITE_STEEL_PANEL.get(), ANTHRACITE_STEEL_TILES.get(), ANTHRACITE_STEEL_TILES_PANEL.get(),
                SMOOTH_ANTHRACITE_STEEL.get(), SMOOTH_ANTHRACITE_STEEL_STAIRS.get(),
                SMOOTH_ANTHRACITE_STEEL_SLAB.get(), SMOOTH_ANTHRACITE_STEEL_PANEL.get(), KHAKI_STEEL_PANEL.get(),
                KHAKI_STEEL_TILES.get(), KHAKI_STEEL_TILES_PANEL.get(), SMOOTH_KHAKI_STEEL.get(),
                SMOOTH_KHAKI_STEEL_STAIRS.get(), SMOOTH_KHAKI_STEEL_SLAB.get(), SMOOTH_KHAKI_STEEL_PANEL.get(),
                MAROON_STEEL_PANEL.get(), MAROON_STEEL_TILES.get(), MAROON_STEEL_TILES_PANEL.get(),
                SMOOTH_MAROON_STEEL.get(), SMOOTH_MAROON_STEEL_STAIRS.get(), SMOOTH_MAROON_STEEL_SLAB.get(),
                SMOOTH_MAROON_STEEL_PANEL.get(), MUNTZ_STEEL_PANEL.get(), MUNTZ_STEEL_TILES.get(),
                MUNTZ_STEEL_TILES_PANEL.get(), SMOOTH_MUNTZ_STEEL.get(), SMOOTH_MUNTZ_STEEL_STAIRS.get(),
                SMOOTH_MUNTZ_STEEL_SLAB.get(), SMOOTH_MUNTZ_STEEL_PANEL.get(), NAVY_STEEL_PANEL.get(),
                NAVY_STEEL_TILES.get(), NAVY_STEEL_TILES_PANEL.get(), SMOOTH_NAVY_STEEL.get(),
                SMOOTH_NAVY_STEEL_STAIRS.get(), SMOOTH_NAVY_STEEL_SLAB.get(), SMOOTH_NAVY_STEEL_PANEL.get(),
                RAIL_BEAM.get());
        tag(BlockTags.PLANKS).add(MAHOGANY_PLANKS.get(), BUBINGA_PLANKS.get(), EBONY_PLANKS.get());
        tag(BlockTags.SLABS).add(
                TARNISHED_GOLD_SLAB.get(), GOLD_SLAB.get(), PRISTINE_GOLD_SLAB.get(), METAL_SHEET_SLAB.get(),
                STAINLESS_STEEL_SLAB.get(), MARBLE_SLAB.get(), MARBLE_TILE_SLAB.get(), DARK_MARBLE_SLAB.get(),
                WHITE_HULL_SLAB.get(), BLACK_HULL_SLAB.get(), BLACK_HULL_SHEET_SLAB.get(),
                MAHOGANY_HERRINGBONE_SLAB.get(), SMOOTH_MAHOGANY_SLAB.get(), BUBINGA_HERRINGBONE_SLAB.get(),
                SMOOTH_BUBINGA_SLAB.get(), EBONY_HERRINGBONE_SLAB.get(), SMOOTH_EBONY_SLAB.get());
        tag(BlockTags.STAIRS).add(
                TARNISHED_GOLD_STAIRS.get(), GOLD_STAIRS.get(), PRISTINE_GOLD_STAIRS.get(),
                METAL_SHEET_STAIRS.get(), STAINLESS_STEEL_STAIRS.get(), MARBLE_STAIRS.get(),
                MARBLE_TILE_STAIRS.get(), DARK_MARBLE_STAIRS.get(), WHITE_HULL_STAIRS.get(),
                BLACK_HULL_STAIRS.get(), BLACK_HULL_SHEET_STAIRS.get(), MAHOGANY_HERRINGBONE_STAIRS.get(),
                SMOOTH_MAHOGANY_STAIRS.get(), BUBINGA_HERRINGBONE_STAIRS.get(), SMOOTH_BUBINGA_STAIRS.get(),
                EBONY_HERRINGBONE_STAIRS.get(), SMOOTH_EBONY_STAIRS.get());
        tag(BlockTags.WALLS).add(
                TARNISHED_GOLD_WALL.get(), GOLD_WALL.get(), PRISTINE_GOLD_WALL.get(), METAL_SHEET_WALL.get(),
                STAINLESS_STEEL_WALL.get(), MARBLE_WALL.get(), MARBLE_TILE_WALL.get(), DARK_MARBLE_WALL.get(),
                WHITE_HULL_WALL.get(), BLACK_HULL_WALL.get(), BLACK_HULL_SHEET_WALL.get());
        tag(BlockTags.WOODEN_BUTTONS).add(SMALL_BUTTON.get(), ELEVATOR_BUTTON.get());
        tag(BlockTags.WOODEN_DOORS);
        tag(BlockTags.WOODEN_FENCES);
        tag(BlockTags.WOODEN_SLABS).add(MAHOGANY_SLAB.get(), BUBINGA_SLAB.get(), EBONY_SLAB.get());
        tag(BlockTags.WOODEN_STAIRS).add(MAHOGANY_STAIRS.get(), BUBINGA_STAIRS.get(), EBONY_STAIRS.get());
        tag(BlockTags.WOODEN_TRAPDOORS);
    }
}
