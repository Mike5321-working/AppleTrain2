package com.mike5321.appletrain.datagen;

import com.mike5321.appletrain.block.OrnamentBlock;
import com.mike5321.appletrain.block.TrimmedBedBlock;
import com.mike5321.appletrain.block.property.OrnamentShape;
import net.minecraft.advancements.critereon.StatePropertiesPredicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.loot.BlockLootSubProvider;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.functions.SetItemCountFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemBlockStatePropertyCondition;
import net.minecraft.world.level.storage.loot.predicates.ExplosionCondition;
import net.minecraft.world.level.storage.loot.providers.number.ConstantValue;

import java.util.List;
import java.util.Set;

import static com.mike5321.appletrain.registry.ModBlocks.*;

final class ModBlockLoot extends BlockLootSubProvider {
    ModBlockLoot(HolderLookup.Provider lookup) {
        super(Set.of(), FeatureFlags.REGISTRY.allFlags(), lookup);
    }

    @Override
    protected Iterable<Block> getKnownBlocks() {
        // The original pack omits these tables entirely. Require an explicit choice for new blocks.
        var withoutTable = Set.of(
                COCKPIT_DOOR, DARK_STEEL, DARK_STEEL_STAIRS, DARK_STEEL_SLAB, DARK_STEEL_WALL, DARK_STEEL_WALKWAY,
                DARK_STEEL_BRANCH, DARK_STEEL_PILLAR, SMALL_GLASS_DOOR, SMALL_WOOD_DOOR, ANTHRACITE_STEEL,
                ANTHRACITE_STEEL_PANEL, ANTHRACITE_STEEL_TILES, ANTHRACITE_STEEL_TILES_PANEL,
                SMOOTH_ANTHRACITE_STEEL, SMOOTH_ANTHRACITE_STEEL_STAIRS, SMOOTH_ANTHRACITE_STEEL_SLAB,
                SMOOTH_ANTHRACITE_STEEL_PANEL, SMOOTH_ANTHRACITE_STEEL_WALL, ANTHRACITE_STEEL_DOOR, KHAKI_STEEL,
                KHAKI_STEEL_PANEL, KHAKI_STEEL_TILES, KHAKI_STEEL_TILES_PANEL, SMOOTH_KHAKI_STEEL,
                SMOOTH_KHAKI_STEEL_STAIRS, SMOOTH_KHAKI_STEEL_SLAB, SMOOTH_KHAKI_STEEL_PANEL,
                SMOOTH_KHAKI_STEEL_WALL, KHAKI_STEEL_DOOR, MAROON_STEEL, MAROON_STEEL_PANEL, MAROON_STEEL_TILES,
                MAROON_STEEL_TILES_PANEL, SMOOTH_MAROON_STEEL, SMOOTH_MAROON_STEEL_STAIRS,
                SMOOTH_MAROON_STEEL_SLAB, SMOOTH_MAROON_STEEL_PANEL, SMOOTH_MAROON_STEEL_WALL, MAROON_STEEL_DOOR,
                MUNTZ_STEEL, MUNTZ_STEEL_PANEL, MUNTZ_STEEL_TILES, MUNTZ_STEEL_TILES_PANEL, SMOOTH_MUNTZ_STEEL,
                SMOOTH_MUNTZ_STEEL_STAIRS, SMOOTH_MUNTZ_STEEL_SLAB, SMOOTH_MUNTZ_STEEL_PANEL,
                SMOOTH_MUNTZ_STEEL_WALL, MUNTZ_STEEL_DOOR, NAVY_STEEL, NAVY_STEEL_PANEL, NAVY_STEEL_TILES,
                NAVY_STEEL_TILES_PANEL, SMOOTH_NAVY_STEEL, SMOOTH_NAVY_STEEL_STAIRS, SMOOTH_NAVY_STEEL_SLAB,
                SMOOTH_NAVY_STEEL_PANEL, SMOOTH_NAVY_STEEL_WALL, NAVY_STEEL_DOOR, RHOMBUS_HULL_GLASS, RED_MOQUETTE,
                BROWN_MOQUETTE, BLUE_MOQUETTE, HORN, FOOD_PLATTER, DRINK_TRAY, CHIMNEY, BARRIER_PANEL,
                LIGHT_BARRIER);
        return BLOCKS.getEntries().stream()
                .filter(block -> !withoutTable.contains(block))
                .<Block>map(block -> block.get())
                .toList();
    }

    @Override
    protected void generate() {
        for (var block : List.of(
                TARNISHED_GOLD, TARNISHED_GOLD_STAIRS, TARNISHED_GOLD_SLAB, TARNISHED_GOLD_WALL,
                TARNISHED_GOLD_PILLAR, GOLD, GOLD_STAIRS, GOLD_SLAB, GOLD_WALL, GOLD_PILLAR, PRISTINE_GOLD,
                PRISTINE_GOLD_STAIRS, PRISTINE_GOLD_SLAB, PRISTINE_GOLD_WALL, PRISTINE_GOLD_PILLAR, WHITE_HULL,
                WHITE_HULL_STAIRS, WHITE_HULL_SLAB, WHITE_HULL_WALL, CULLING_WHITE_HULL, BLACK_HULL,
                BLACK_HULL_STAIRS, BLACK_HULL_SLAB, BLACK_HULL_WALL, CULLING_BLACK_HULL, BLACK_HULL_SHEETS,
                BLACK_HULL_SHEET_STAIRS, BLACK_HULL_SHEET_SLAB, BLACK_HULL_SHEET_WALL, STAINLESS_STEEL,
                STAINLESS_STEEL_STAIRS, STAINLESS_STEEL_SLAB, STAINLESS_STEEL_WALL, STAINLESS_STEEL_WALKWAY,
                STAINLESS_STEEL_BRANCH, STAINLESS_STEEL_PILLAR, RAIL_BEAM, HULL_GLASS, CULLING_GLASS,
                MAHOGANY_PLANKS, MAHOGANY_STAIRS, MAHOGANY_SLAB, MAHOGANY_HERRINGBONE, MAHOGANY_HERRINGBONE_STAIRS,
                MAHOGANY_HERRINGBONE_SLAB, SMOOTH_MAHOGANY, SMOOTH_MAHOGANY_STAIRS, SMOOTH_MAHOGANY_SLAB,
                MAHOGANY_PANEL, MAHOGANY_CABINET, MAHOGANY_BOOKSHELF, BUBINGA_PLANKS, BUBINGA_STAIRS, BUBINGA_SLAB,
                BUBINGA_HERRINGBONE, BUBINGA_HERRINGBONE_STAIRS, BUBINGA_HERRINGBONE_SLAB, SMOOTH_BUBINGA,
                SMOOTH_BUBINGA_STAIRS, SMOOTH_BUBINGA_SLAB, BUBINGA_PANEL, BUBINGA_CABINET, BUBINGA_BOOKSHELF,
                EBONY_PLANKS, EBONY_STAIRS, EBONY_SLAB, EBONY_HERRINGBONE, EBONY_HERRINGBONE_STAIRS,
                EBONY_HERRINGBONE_SLAB, SMOOTH_EBONY, SMOOTH_EBONY_STAIRS, SMOOTH_EBONY_SLAB, EBONY_PANEL,
                EBONY_CABINET, TRIMMED_EBONY_STAIRS, EBONY_BOOKSHELF, STAINLESS_STEEL_VENT_SHAFT,
                DARK_STEEL_VENT_SHAFT, TARNISHED_GOLD_VENT_SHAFT, SMALL_BUTTON, ELEVATOR_BUTTON, WHEEL,
                RUSTED_WHEEL)) {
            add(block.get(), noDrop());
        }

        for (var block : List.of(
                GOLD_BAR, GOLD_LEDGE, METAL_SHEET, METAL_SHEET_STAIRS, METAL_SHEET_SLAB, METAL_SHEET_WALL,
                METAL_SHEET_WALKWAY, STAINLESS_STEEL_BAR, RHOMBUS_GLASS, GOLDEN_GLASS_PANEL, PRIVACY_GLASS_PANEL,
                MARBLE, MARBLE_STAIRS, MARBLE_SLAB, MARBLE_WALL, MARBLE_MOSAIC, DARK_MARBLE, DARK_MARBLE_STAIRS,
                DARK_MARBLE_SLAB, DARK_MARBLE_WALL, MARBLE_TILES, MARBLE_TILE_STAIRS, MARBLE_TILE_SLAB,
                MARBLE_TILE_WALL, STAINLESS_STEEL_VENT_HATCH, DARK_STEEL_VENT_HATCH, TARNISHED_GOLD_VENT_HATCH,
                STAINLESS_STEEL_LADDER, OAK_BRANCH, SPRUCE_BRANCH, BIRCH_BRANCH, JUNGLE_BRANCH, ACACIA_BRANCH,
                DARK_OAK_BRANCH, MANGROVE_BRANCH, CHERRY_BRANCH, BAMBOO_POLE, CRIMSON_STIPE, WARPED_STIPE,
                STRIPPED_OAK_BRANCH, STRIPPED_SPRUCE_BRANCH, STRIPPED_BIRCH_BRANCH, STRIPPED_JUNGLE_BRANCH,
                STRIPPED_ACACIA_BRANCH, STRIPPED_DARK_OAK_BRANCH, STRIPPED_MANGROVE_BRANCH, STRIPPED_CHERRY_BRANCH,
                STRIPPED_BAMBOO_POLE, STRIPPED_CRIMSON_STIPE, STRIPPED_WARPED_STIPE, TRIMMED_RAILING,
                PANEL_STRIPES, WHITE_LOUNGE_COUCH, WHITE_OTTOMAN, BLUE_LOUNGE_COUCH, GREEN_LOUNGE_COUCH,
                RED_LEATHER_COUCH, BROWN_LEATHER_COUCH, BEIGE_LEATHER_COUCH, COFFEE_TABLE, BAR_TABLE, BAR_STOOL, TELEPHONE, ROOM_TRUNK,
                DOCKING_BLOCK, TRIMMED_LANTERN, WALL_LAMP, NEON_PILLAR, NEON_TUBE, STAINLESS_STEEL_SPRINKLER, GOLD_SPRINKLER)) {
            dropSelf(block.get());
        }

        dropOther(TRIMMED_RAILING_POST.get(), TRIMMED_RAILING.get());
        dropOther(DIAGONAL_TRIMMED_RAILING.get(), TRIMMED_RAILING.get());
        add(METAL_SHEET_DOOR.get(), this::createDoorTable);
        add(CARGO_BOX.get(), this::createNameableBlockEntityTable);
        for (var bed : List.of(WHITE_TRIMMED_BED, RED_TRIMMED_BED)) {
            add(bed.get(), createSinglePropConditionTable(bed.get(), TrimmedBedBlock.PART, BedPart.HEAD));
        }
        add(GOLD_ORNAMENT.get(), this::ornamentDrops);
    }

    private LootTable.Builder ornamentDrops(Block block) {
        var entry = LootItem.lootTableItem(block).when(ExplosionCondition.survivesExplosion());
        for (var shape : OrnamentShape.values()) {
            var matchingShape = StatePropertiesPredicate.Builder.properties().hasProperty(OrnamentBlock.SHAPE, shape);
            entry.apply(SetItemCountFunction.setCount(ConstantValue.exactly(shape.getCount()))
                    .when(LootItemBlockStatePropertyCondition.hasBlockStateProperties(block).setProperties(matchingShape)));
        }
        return LootTable.lootTable().withPool(LootPool.lootPool().setRolls(ConstantValue.exactly(1)).add(entry));
    }
}
