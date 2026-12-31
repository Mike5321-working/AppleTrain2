package com.mike5321.appletrain.datagen;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.data.PackOutput;
import net.neoforged.neoforge.client.model.generators.BlockStateProvider;
import net.neoforged.neoforge.common.data.ExistingFileHelper;

import java.util.List;

import static com.mike5321.appletrain.registry.ModBlocks.*;

final class ModBlockStates extends BlockStateProvider {
    ModBlockStates(PackOutput output, ExistingFileHelper files) {
        super(output, AppleTrainMod.MOD_ID, files);
    }

    @Override
    protected void registerStatesAndModels() {
        // A single texture supplies the block model, default state and inventory model.
        for (var block : List.of(
                TARNISHED_GOLD, GOLD, PRISTINE_GOLD, WHITE_HULL, BLACK_HULL, BLACK_HULL_SHEETS, METAL_SHEET,
                STAINLESS_STEEL, DARK_STEEL, ANTHRACITE_STEEL, ANTHRACITE_STEEL_TILES, SMOOTH_ANTHRACITE_STEEL,
                KHAKI_STEEL, KHAKI_STEEL_TILES, SMOOTH_KHAKI_STEEL, MAROON_STEEL, MAROON_STEEL_TILES,
                SMOOTH_MAROON_STEEL, MUNTZ_STEEL, MUNTZ_STEEL_TILES, SMOOTH_MUNTZ_STEEL, NAVY_STEEL,
                NAVY_STEEL_TILES, SMOOTH_NAVY_STEEL, RHOMBUS_HULL_GLASS, RHOMBUS_GLASS, MARBLE, DARK_MARBLE,
                MARBLE_TILES, RED_MOQUETTE, BROWN_MOQUETTE, BLUE_MOQUETTE, MAHOGANY_PLANKS, MAHOGANY_HERRINGBONE,
                SMOOTH_MAHOGANY, BUBINGA_PLANKS, BUBINGA_HERRINGBONE, SMOOTH_BUBINGA, EBONY_PLANKS,
                EBONY_HERRINGBONE, SMOOTH_EBONY)) {
            simpleBlockWithItem(block.get(), cubeAll(block.get()));
        }

        // These models are hand-authored, but every state uses the same model.
        for (var block : List.of(
                SMALL_GLASS_DOOR, SMALL_WOOD_DOOR, ANTHRACITE_STEEL_DOOR, KHAKI_STEEL_DOOR, MAROON_STEEL_DOOR,
                MUNTZ_STEEL_DOOR, NAVY_STEEL_DOOR, COFFEE_TABLE, BAR_TABLE, BAR_STOOL, WHEEL, RUSTED_WHEEL,
                FOOD_PLATTER, LIGHT_BARRIER, DOCKING_BLOCK)) {
            simpleBlock(block.get(), models().getExistingFile(block.getId()));
        }

        // Items that inherit a hand-authored block model unchanged.
        for (var block : List.of(
                TARNISHED_GOLD_STAIRS, TARNISHED_GOLD_SLAB, TARNISHED_GOLD_PILLAR, GOLD_STAIRS, GOLD_SLAB,
                GOLD_PILLAR, PRISTINE_GOLD_STAIRS, PRISTINE_GOLD_SLAB, PRISTINE_GOLD_PILLAR, WHITE_HULL_STAIRS,
                WHITE_HULL_SLAB, BLACK_HULL_STAIRS, BLACK_HULL_SLAB, BLACK_HULL_SHEET_STAIRS,
                BLACK_HULL_SHEET_SLAB, METAL_SHEET_STAIRS, METAL_SHEET_SLAB, STAINLESS_STEEL_STAIRS,
                STAINLESS_STEEL_SLAB, STAINLESS_STEEL_PILLAR, DARK_STEEL_STAIRS, DARK_STEEL_SLAB,
                DARK_STEEL_PILLAR, RAIL_BEAM, SMOOTH_ANTHRACITE_STEEL_STAIRS, SMOOTH_ANTHRACITE_STEEL_SLAB,
                SMOOTH_KHAKI_STEEL_STAIRS, SMOOTH_KHAKI_STEEL_SLAB, SMOOTH_MAROON_STEEL_STAIRS,
                SMOOTH_MAROON_STEEL_SLAB, SMOOTH_MUNTZ_STEEL_STAIRS, SMOOTH_MUNTZ_STEEL_SLAB,
                SMOOTH_NAVY_STEEL_STAIRS, SMOOTH_NAVY_STEEL_SLAB, HULL_GLASS, MARBLE_STAIRS, MARBLE_SLAB,
                MARBLE_MOSAIC, DARK_MARBLE_STAIRS, DARK_MARBLE_SLAB, MARBLE_TILE_STAIRS, MARBLE_TILE_SLAB,
                MAHOGANY_STAIRS, MAHOGANY_SLAB, MAHOGANY_HERRINGBONE_STAIRS, MAHOGANY_HERRINGBONE_SLAB,
                SMOOTH_MAHOGANY_STAIRS, SMOOTH_MAHOGANY_SLAB, MAHOGANY_CABINET, MAHOGANY_BOOKSHELF,
                BUBINGA_STAIRS, BUBINGA_SLAB, BUBINGA_HERRINGBONE_STAIRS, BUBINGA_HERRINGBONE_SLAB,
                SMOOTH_BUBINGA_STAIRS, SMOOTH_BUBINGA_SLAB, BUBINGA_CABINET, BUBINGA_BOOKSHELF, EBONY_STAIRS,
                EBONY_SLAB, EBONY_HERRINGBONE_STAIRS, EBONY_HERRINGBONE_SLAB, SMOOTH_EBONY_STAIRS,
                SMOOTH_EBONY_SLAB, EBONY_CABINET, EBONY_BOOKSHELF, PANEL_STRIPES, WHITE_OTTOMAN,
                RED_LEATHER_COUCH, BROWN_LEATHER_COUCH, BEIGE_LEATHER_COUCH, COFFEE_TABLE, BAR_TABLE, BAR_STOOL,
                HORN, SMALL_BUTTON, ELEVATOR_BUTTON, STAINLESS_STEEL_SPRINKLER, GOLD_SPRINKLER, FOOD_PLATTER,
                DRINK_TRAY, DOCKING_BLOCK)) {
            itemModels().simpleBlockItem(block.getId());
        }
    }
}
