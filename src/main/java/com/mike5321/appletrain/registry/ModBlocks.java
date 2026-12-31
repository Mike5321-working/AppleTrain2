package com.mike5321.appletrain.registry;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.block.*;
import com.mike5321.appletrain.item.HeatSourceItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AppleTrainMod.MOD_ID);

    public static final BlockSetType METAL_SHEET_SET_TYPE = BlockSetType.register(new BlockSetType(
            AppleTrainMod.MOD_ID + ":metal_sheet",
            true,
            true,
            true,
            BlockSetType.COPPER.pressurePlateSensitivity(),
            BlockSetType.COPPER.soundType(),
            BlockSetType.COPPER.doorClose(),
            BlockSetType.COPPER.doorOpen(),
            BlockSetType.COPPER.trapdoorClose(),
            BlockSetType.COPPER.trapdoorOpen(),
            BlockSetType.COPPER.pressurePlateClickOff(),
            BlockSetType.COPPER.pressurePlateClickOn(),
            BlockSetType.COPPER.buttonClickOff(),
            BlockSetType.COPPER.buttonClickOn()
    ));

    // Metallic blocks
    public static final DeferredBlock<Block> TARNISHED_GOLD = registerBuilding("tarnished_gold",
            () -> new Block(BlockBehaviour.Properties.of().strength(-1.0f, 3600000.0f).sound(SoundType.NETHERITE_BLOCK)));
    public static final DeferredBlock<Block> TARNISHED_GOLD_STAIRS = registerBuilding("tarnished_gold_stairs",
            () -> new StairBlock(TARNISHED_GOLD.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(TARNISHED_GOLD.get())));
    public static final DeferredBlock<Block> TARNISHED_GOLD_SLAB = registerBuilding("tarnished_gold_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(TARNISHED_GOLD.get())));
    public static final DeferredBlock<Block> TARNISHED_GOLD_WALL = registerBuilding("tarnished_gold_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(TARNISHED_GOLD.get()).forceSolidOn()));
    public static final DeferredBlock<Block> TARNISHED_GOLD_PILLAR = registerBuilding("tarnished_gold_pillar",
            () -> new RotatedPillarBlock(BlockBehaviour.Properties.ofFullCopy(TARNISHED_GOLD.get())));

    public static final DeferredBlock<Block> GOLD = registerBuilding("gold",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(TARNISHED_GOLD.get())));
    public static final DeferredBlock<Block> GOLD_STAIRS = registerBuilding("gold_stairs",
            () -> new StairBlock(GOLD.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(GOLD.get())));
    public static final DeferredBlock<Block> GOLD_SLAB = registerBuilding("gold_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(GOLD.get())));
    public static final DeferredBlock<Block> GOLD_WALL = registerBuilding("gold_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(GOLD.get()).forceSolidOn()));
    public static final DeferredBlock<Block> GOLD_PILLAR = registerBuilding("gold_pillar",
            () -> new RotatedPillarBlock(BlockBehaviour.Properties.ofFullCopy(GOLD.get())));

    public static final DeferredBlock<Block> PRISTINE_GOLD = registerBuilding("pristine_gold",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(TARNISHED_GOLD.get())));
    public static final DeferredBlock<Block> PRISTINE_GOLD_STAIRS = registerBuilding("pristine_gold_stairs",
            () -> new StairBlock(PRISTINE_GOLD.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(PRISTINE_GOLD.get())));
    public static final DeferredBlock<Block> PRISTINE_GOLD_SLAB = registerBuilding("pristine_gold_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(PRISTINE_GOLD.get())));
    public static final DeferredBlock<Block> PRISTINE_GOLD_WALL = registerBuilding("pristine_gold_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(PRISTINE_GOLD.get()).forceSolidOn()));
    public static final DeferredBlock<Block> PRISTINE_GOLD_PILLAR = registerBuilding("pristine_gold_pillar",
            () -> new RotatedPillarBlock(BlockBehaviour.Properties.ofFullCopy(PRISTINE_GOLD.get())));

    public static final DeferredBlock<Block> WHITE_HULL = registerBuilding("white_hull",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(TARNISHED_GOLD.get()).mapColor(MapColor.SNOW)));
    public static final DeferredBlock<Block> WHITE_HULL_STAIRS = registerBuilding("white_hull_stairs",
            () -> new StairBlock(WHITE_HULL.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(WHITE_HULL.get())));
    public static final DeferredBlock<Block> WHITE_HULL_SLAB = registerBuilding("white_hull_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(WHITE_HULL.get())));
    public static final DeferredBlock<Block> WHITE_HULL_WALL = registerBuilding("white_hull_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(WHITE_HULL.get()).forceSolidOn()));
    public static final DeferredBlock<Block> CULLING_WHITE_HULL = registerBuilding("culling_white_hull",
            () -> new CullingBlock(BlockBehaviour.Properties.ofFullCopy(WHITE_HULL.get()).noOcclusion()));

    public static final DeferredBlock<Block> BLACK_HULL = registerBuilding("black_hull",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(WHITE_HULL.get()).mapColor(MapColor.COLOR_BLACK)));
    public static final DeferredBlock<Block> BLACK_HULL_STAIRS = registerBuilding("black_hull_stairs",
            () -> new StairBlock(BLACK_HULL.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(BLACK_HULL.get())));
    public static final DeferredBlock<Block> BLACK_HULL_SLAB = registerBuilding("black_hull_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(BLACK_HULL.get())));
    public static final DeferredBlock<Block> BLACK_HULL_WALL = registerBuilding("black_hull_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(BLACK_HULL.get()).forceSolidOn()));
    public static final DeferredBlock<Block> CULLING_BLACK_HULL = registerBuilding("culling_black_hull",
            () -> new CullingBlock(BlockBehaviour.Properties.ofFullCopy(BLACK_HULL.get()).noOcclusion()));

    public static final DeferredBlock<Block> BLACK_HULL_SHEETS = registerBuilding("black_hull_sheets",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(BLACK_HULL.get())));
    public static final DeferredBlock<Block> BLACK_HULL_SHEET_STAIRS = registerBuilding("black_hull_sheet_stairs",
            () -> new StairBlock(BLACK_HULL_SHEETS.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(BLACK_HULL_SHEETS.get())));
    public static final DeferredBlock<Block> BLACK_HULL_SHEET_SLAB = registerBuilding("black_hull_sheet_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(BLACK_HULL_SHEETS.get())));
    public static final DeferredBlock<Block> BLACK_HULL_SHEET_WALL = registerBuilding("black_hull_sheet_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(BLACK_HULL_SHEETS.get()).forceSolidOn()));

    public static final DeferredBlock<Block> GOLD_BAR = registerDecoration("gold_bar",
            () -> new BarBlock(BlockBehaviour.Properties.ofFullCopy(TARNISHED_GOLD.get()).noOcclusion().strength(0.5f)));
    public static final DeferredBlock<Block> GOLD_LEDGE = registerDecoration("gold_ledge",
            () -> new LedgeBlock(BlockBehaviour.Properties.ofFullCopy(TARNISHED_GOLD.get()).noOcclusion().strength(0.5f).dynamicShape()));

    public static final DeferredBlock<Block> METAL_SHEET = registerBuilding("metal_sheet",
            () -> new Block(BlockBehaviour.Properties.of().strength(2f).sound(SoundType.COPPER)));
    public static final DeferredBlock<Block> METAL_SHEET_STAIRS = registerBuilding("metal_sheet_stairs",
            () -> new StairBlock(METAL_SHEET.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(METAL_SHEET.get())));
    public static final DeferredBlock<Block> METAL_SHEET_SLAB = registerBuilding("metal_sheet_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(METAL_SHEET.get())));
    public static final DeferredBlock<Block> METAL_SHEET_WALL = registerBuilding("metal_sheet_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(METAL_SHEET.get()).forceSolidOn()));
    public static final DeferredBlock<Block> METAL_SHEET_WALKWAY = registerBuilding("metal_sheet_walkway",
            () -> new WalkwayBlock(BlockBehaviour.Properties.ofFullCopy(METAL_SHEET.get()).sound(SoundType.COPPER_GRATE).noOcclusion()));
    public static final DeferredBlock<Block> METAL_SHEET_DOOR = registerBuilding("metal_sheet_door",
            () -> new DoorBlock(METAL_SHEET_SET_TYPE, BlockBehaviour.Properties.of().requiresCorrectToolForDrops().strength(5.0F).noOcclusion().sound(SoundType.COPPER).pushReaction(PushReaction.DESTROY)));
    public static final DeferredBlock<Block> COCKPIT_DOOR = registerBuilding("cockpit_door",
            () -> new DoorBlock(METAL_SHEET_SET_TYPE, BlockBehaviour.Properties.ofFullCopy(METAL_SHEET_DOOR.get())));

    public static final DeferredBlock<Block> STAINLESS_STEEL = registerBuilding("stainless_steel",
            () -> new Block(BlockBehaviour.Properties.of().strength(-1.0f, 3600000.0f).sound(SoundType.COPPER).requiresCorrectToolForDrops()));
    public static final DeferredBlock<Block> STAINLESS_STEEL_STAIRS = registerBuilding("stainless_steel_stairs",
            () -> new StairBlock(STAINLESS_STEEL.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> STAINLESS_STEEL_SLAB = registerBuilding("stainless_steel_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> STAINLESS_STEEL_WALL = registerBuilding("stainless_steel_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get()).forceSolidOn()));
    public static final DeferredBlock<Block> STAINLESS_STEEL_WALKWAY = registerBuilding("stainless_steel_walkway",
            () -> new WalkwayBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get()).sound(SoundType.COPPER_GRATE).noOcclusion()));
    public static final DeferredBlock<Block> STAINLESS_STEEL_BRANCH = registerBranch("stainless_steel_branch", STAINLESS_STEEL, false);
    public static final DeferredBlock<Block> STAINLESS_STEEL_PILLAR = registerBuilding("stainless_steel_pillar",
            () -> new RotatedPillarBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));

    public static final DeferredBlock<Block> DARK_STEEL = registerBuilding("dark_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> DARK_STEEL_STAIRS = registerBuilding("dark_steel_stairs",
            () -> new StairBlock(DARK_STEEL.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get())));
    public static final DeferredBlock<Block> DARK_STEEL_SLAB = registerBuilding("dark_steel_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get())));
    public static final DeferredBlock<Block> DARK_STEEL_WALL = registerBuilding("dark_steel_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get()).forceSolidOn()));
    public static final DeferredBlock<Block> DARK_STEEL_WALKWAY = registerBuilding("dark_steel_walkway",
            () -> new WalkwayBlock(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get()).sound(SoundType.COPPER_GRATE).noOcclusion()));
    public static final DeferredBlock<Block> DARK_STEEL_BRANCH = registerBranch("dark_steel_branch", DARK_STEEL, false);
    public static final DeferredBlock<Block> DARK_STEEL_PILLAR = registerBuilding("dark_steel_pillar",
            () -> new RotatedPillarBlock(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get())));

    public static final DeferredBlock<Block> STAINLESS_STEEL_BAR = registerDecoration("stainless_steel_bar",
            () -> new BarBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get()).noOcclusion().strength(0.5f)));
    public static final DeferredBlock<Block> RAIL_BEAM = registerDecoration("rail_beam",
            () -> new RailBeamBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get()).forceSolidOn()));

    // Doors
    public static final DeferredBlock<Block> SMALL_GLASS_DOOR = registerDecoration("small_glass_door",
            () -> new SmallDoorBlock(ModBlockEntities.SMALL_GLASS_DOOR, BlockBehaviour.Properties.of()
                    .dynamicShape().strength(-1.0f, 3600000.0f).mapColor(MapColor.NONE).noLootTable()
                    .noOcclusion().isValidSpawn(Blocks::never).pushReaction(PushReaction.BLOCK).sound(SoundType.COPPER_BULB)));
    public static final DeferredBlock<Block> SMALL_WOOD_DOOR = registerDecoration("small_wood_door",
            () -> new SmallDoorBlock(ModBlockEntities.SMALL_WOOD_DOOR, BlockBehaviour.Properties.ofFullCopy(SMALL_GLASS_DOOR.get()).sound(SoundType.COPPER)));

    // Fancy steel — Anthracite
    public static final DeferredBlock<Block> ANTHRACITE_STEEL = registerBuilding("anthracite_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> ANTHRACITE_STEEL_PANEL = registerBuilding("anthracite_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> ANTHRACITE_STEEL_TILES = registerBuilding("anthracite_steel_tiles",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> ANTHRACITE_STEEL_TILES_PANEL = registerBuilding("anthracite_steel_tiles_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_ANTHRACITE_STEEL = registerBuilding("smooth_anthracite_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_ANTHRACITE_STEEL_STAIRS = registerBuilding("smooth_anthracite_steel_stairs",
            () -> new StairBlock(ANTHRACITE_STEEL.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_ANTHRACITE_STEEL_SLAB = registerBuilding("smooth_anthracite_steel_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_ANTHRACITE_STEEL_PANEL = registerBuilding("smooth_anthracite_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_ANTHRACITE_STEEL_WALL = registerBuilding("smooth_anthracite_steel_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get()).forceSolidOn()));
    public static final DeferredBlock<Block> ANTHRACITE_STEEL_DOOR = registerDecoration("anthracite_steel_door",
            () -> new TrainDoorBlock(ModBlockEntities.ANTHRACITE_STEEL_DOOR, BlockBehaviour.Properties.ofFullCopy(SMALL_GLASS_DOOR.get()).sound(SoundType.COPPER)));

    // Fancy steel — Khaki
    public static final DeferredBlock<Block> KHAKI_STEEL = registerBuilding("khaki_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> KHAKI_STEEL_PANEL = registerBuilding("khaki_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> KHAKI_STEEL_TILES = registerBuilding("khaki_steel_tiles",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> KHAKI_STEEL_TILES_PANEL = registerBuilding("khaki_steel_tiles_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_KHAKI_STEEL = registerBuilding("smooth_khaki_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_KHAKI_STEEL_STAIRS = registerBuilding("smooth_khaki_steel_stairs",
            () -> new StairBlock(KHAKI_STEEL.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_KHAKI_STEEL_SLAB = registerBuilding("smooth_khaki_steel_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_KHAKI_STEEL_PANEL = registerBuilding("smooth_khaki_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_KHAKI_STEEL_WALL = registerBuilding("smooth_khaki_steel_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get()).forceSolidOn()));
    public static final DeferredBlock<Block> KHAKI_STEEL_DOOR = registerDecoration("khaki_steel_door",
            () -> new TrainDoorBlock(ModBlockEntities.KHAKI_STEEL_DOOR, BlockBehaviour.Properties.ofFullCopy(SMALL_GLASS_DOOR.get()).sound(SoundType.COPPER)));

    // Fancy steel — Maroon
    public static final DeferredBlock<Block> MAROON_STEEL = registerBuilding("maroon_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get())));
    public static final DeferredBlock<Block> MAROON_STEEL_PANEL = registerBuilding("maroon_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> MAROON_STEEL_TILES = registerBuilding("maroon_steel_tiles",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> MAROON_STEEL_TILES_PANEL = registerBuilding("maroon_steel_tiles_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MAROON_STEEL = registerBuilding("smooth_maroon_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MAROON_STEEL_STAIRS = registerBuilding("smooth_maroon_steel_stairs",
            () -> new StairBlock(MAROON_STEEL.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MAROON_STEEL_SLAB = registerBuilding("smooth_maroon_steel_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MAROON_STEEL_PANEL = registerBuilding("smooth_maroon_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MAROON_STEEL_WALL = registerBuilding("smooth_maroon_steel_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get()).forceSolidOn()));
    public static final DeferredBlock<Block> MAROON_STEEL_DOOR = registerDecoration("maroon_steel_door",
            () -> new TrainDoorBlock(ModBlockEntities.MAROON_STEEL_DOOR, BlockBehaviour.Properties.ofFullCopy(SMALL_GLASS_DOOR.get()).sound(SoundType.COPPER)));

    // Fancy steel — Muntz
    public static final DeferredBlock<Block> MUNTZ_STEEL = registerBuilding("muntz_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get())));
    public static final DeferredBlock<Block> MUNTZ_STEEL_PANEL = registerBuilding("muntz_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> MUNTZ_STEEL_TILES = registerBuilding("muntz_steel_tiles",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> MUNTZ_STEEL_TILES_PANEL = registerBuilding("muntz_steel_tiles_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MUNTZ_STEEL = registerBuilding("smooth_muntz_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MUNTZ_STEEL_STAIRS = registerBuilding("smooth_muntz_steel_stairs",
            () -> new StairBlock(MUNTZ_STEEL.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MUNTZ_STEEL_SLAB = registerBuilding("smooth_muntz_steel_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MUNTZ_STEEL_PANEL = registerBuilding("smooth_muntz_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_MUNTZ_STEEL_WALL = registerBuilding("smooth_muntz_steel_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get()).forceSolidOn()));
    public static final DeferredBlock<Block> MUNTZ_STEEL_DOOR = registerDecoration("muntz_steel_door",
            () -> new TrainDoorBlock(ModBlockEntities.MUNTZ_STEEL_DOOR, BlockBehaviour.Properties.ofFullCopy(SMALL_GLASS_DOOR.get()).sound(SoundType.COPPER)));

    // Fancy steel — Navy
    public static final DeferredBlock<Block> NAVY_STEEL = registerBuilding("navy_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get())));
    public static final DeferredBlock<Block> NAVY_STEEL_PANEL = registerBuilding("navy_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> NAVY_STEEL_TILES = registerBuilding("navy_steel_tiles",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> NAVY_STEEL_TILES_PANEL = registerBuilding("navy_steel_tiles_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_NAVY_STEEL = registerBuilding("smooth_navy_steel",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_NAVY_STEEL_STAIRS = registerBuilding("smooth_navy_steel_stairs",
            () -> new StairBlock(NAVY_STEEL.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_NAVY_STEEL_SLAB = registerBuilding("smooth_navy_steel_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_NAVY_STEEL_PANEL = registerBuilding("smooth_navy_steel_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get())));
    public static final DeferredBlock<Block> SMOOTH_NAVY_STEEL_WALL = registerBuilding("smooth_navy_steel_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL.get()).forceSolidOn()));
    public static final DeferredBlock<Block> NAVY_STEEL_DOOR = registerDecoration("navy_steel_door",
            () -> new TrainDoorBlock(ModBlockEntities.NAVY_STEEL_DOOR, BlockBehaviour.Properties.ofFullCopy(SMALL_GLASS_DOOR.get()).sound(SoundType.COPPER)));

    // Glass
    public static final DeferredBlock<Block> HULL_GLASS = registerBuilding("hull_glass",
            () -> new PrivacyGlassBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BLACK_STAINED_GLASS).strength(-1.0f, 3600000.0f)));
    public static final DeferredBlock<Block> RHOMBUS_HULL_GLASS = registerBuilding("rhombus_hull_glass",
            () -> new StainedGlassBlock(DyeColor.BLACK, BlockBehaviour.Properties.ofFullCopy(Blocks.BLACK_STAINED_GLASS).strength(-1.0f, 3600000.0f)));
    public static final DeferredBlock<Block> RHOMBUS_GLASS = registerBuilding("rhombus_glass",
            () -> new StainedGlassBlock(DyeColor.BLACK, BlockBehaviour.Properties.ofFullCopy(Blocks.BLACK_STAINED_GLASS)));
    public static final DeferredBlock<Block> GOLDEN_GLASS_PANEL = registerDecoration("golden_glass_panel",
            () -> new GlassPanelBlock(BlockBehaviour.Properties.of().strength(0.3f).sound(SoundType.GLASS).isValidSpawn(Blocks::never)));
    public static final DeferredBlock<Block> PRIVACY_GLASS_PANEL = registerDecoration("privacy_glass_panel",
            () -> new PrivacyGlassPanelBlock(BlockBehaviour.Properties.of().strength(0.3f).sound(SoundType.GLASS).noOcclusion().isValidSpawn(Blocks::never)));
    public static final DeferredBlock<Block> CULLING_GLASS = registerDecoration("culling_glass",
            () -> new CullingGlassBlock(BlockBehaviour.Properties.of().forceSolidOn().strength(-1.0f, 3600000.0f).isValidSpawn(Blocks::never).sound(SoundType.GLASS)));

    // Stones
    public static final DeferredBlock<Block> MARBLE = registerBuilding("marble",
            () -> new Block(BlockBehaviour.Properties.of().strength(2f).sound(SoundType.CALCITE)));
    public static final DeferredBlock<Block> MARBLE_STAIRS = registerBuilding("marble_stairs",
            () -> new StairBlock(MARBLE.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(MARBLE.get())));
    public static final DeferredBlock<Block> MARBLE_SLAB = registerBuilding("marble_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(MARBLE.get())));
    public static final DeferredBlock<Block> MARBLE_WALL = registerBuilding("marble_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(MARBLE.get()).forceSolidOn()));
    public static final DeferredBlock<Block> MARBLE_MOSAIC = registerBuilding("marble_mosaic",
            () -> new GlazedTerracottaBlock(BlockBehaviour.Properties.ofFullCopy(MARBLE.get())));

    public static final DeferredBlock<Block> DARK_MARBLE = registerBuilding("dark_marble",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(MARBLE.get())));
    public static final DeferredBlock<Block> DARK_MARBLE_STAIRS = registerBuilding("dark_marble_stairs",
            () -> new StairBlock(DARK_MARBLE.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(DARK_MARBLE.get())));
    public static final DeferredBlock<Block> DARK_MARBLE_SLAB = registerBuilding("dark_marble_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(DARK_MARBLE.get())));
    public static final DeferredBlock<Block> DARK_MARBLE_WALL = registerBuilding("dark_marble_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(DARK_MARBLE.get()).forceSolidOn()));

    public static final DeferredBlock<Block> MARBLE_TILES = registerBuilding("marble_tiles",
            () -> new Block(BlockBehaviour.Properties.of().strength(2f).sound(SoundType.CALCITE)));
    public static final DeferredBlock<Block> MARBLE_TILE_STAIRS = registerBuilding("marble_tile_stairs",
            () -> new StairBlock(MARBLE_TILES.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(MARBLE_TILES.get())));
    public static final DeferredBlock<Block> MARBLE_TILE_SLAB = registerBuilding("marble_tile_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(MARBLE_TILES.get())));
    public static final DeferredBlock<Block> MARBLE_TILE_WALL = registerBuilding("marble_tile_wall",
            () -> new WallBlock(BlockBehaviour.Properties.ofFullCopy(MARBLE_TILES.get()).forceSolidOn()));

    // Carpets
    public static final DeferredBlock<Block> RED_MOQUETTE = registerBuilding("red_moquette",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.RED_WOOL).strength(-1.0f, 3600000.0f)));
    public static final DeferredBlock<Block> BROWN_MOQUETTE = registerBuilding("brown_moquette",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.BROWN_WOOL).strength(-1.0f, 3600000.0f)));
    public static final DeferredBlock<Block> BLUE_MOQUETTE = registerBuilding("blue_moquette",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.BLUE_WOOL).strength(-1.0f, 3600000.0f)));

    // Woods — Mahogany
    public static final DeferredBlock<Block> MAHOGANY_PLANKS = registerBuilding("mahogany_planks",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.MANGROVE_PLANKS).strength(-1.0f, 3600000.0f).sound(SoundType.CHERRY_WOOD)));
    public static final DeferredBlock<Block> MAHOGANY_STAIRS = registerBuilding("mahogany_stairs",
            () -> new StairBlock(MAHOGANY_PLANKS.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(MAHOGANY_PLANKS.get())));
    public static final DeferredBlock<Block> MAHOGANY_SLAB = registerBuilding("mahogany_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(MAHOGANY_PLANKS.get())));
    public static final DeferredBlock<Block> MAHOGANY_HERRINGBONE = registerBuilding("mahogany_herringbone",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(MAHOGANY_PLANKS.get())));
    public static final DeferredBlock<Block> MAHOGANY_HERRINGBONE_STAIRS = registerBuilding("mahogany_herringbone_stairs",
            () -> new StairBlock(MAHOGANY_HERRINGBONE.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(MAHOGANY_HERRINGBONE.get())));
    public static final DeferredBlock<Block> MAHOGANY_HERRINGBONE_SLAB = registerBuilding("mahogany_herringbone_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(MAHOGANY_HERRINGBONE.get())));
    public static final DeferredBlock<Block> SMOOTH_MAHOGANY = registerBuilding("smooth_mahogany",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(MAHOGANY_PLANKS.get())));
    public static final DeferredBlock<Block> SMOOTH_MAHOGANY_STAIRS = registerBuilding("smooth_mahogany_stairs",
            () -> new StairBlock(SMOOTH_MAHOGANY.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(SMOOTH_MAHOGANY.get())));
    public static final DeferredBlock<Block> SMOOTH_MAHOGANY_SLAB = registerBuilding("smooth_mahogany_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(SMOOTH_MAHOGANY.get())));
    public static final DeferredBlock<Block> MAHOGANY_PANEL = registerBuilding("mahogany_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(MAHOGANY_PLANKS.get())));
    public static final DeferredBlock<Block> MAHOGANY_CABINET = registerBuilding("mahogany_cabinet",
            () -> new CabinetBlock(BlockBehaviour.Properties.ofFullCopy(MAHOGANY_PLANKS.get()).noOcclusion()));
    public static final DeferredBlock<Block> MAHOGANY_BOOKSHELF = registerBuilding("mahogany_bookshelf",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(MAHOGANY_PLANKS.get())));

    // Woods — Bubinga
    public static final DeferredBlock<Block> BUBINGA_PLANKS = registerBuilding("bubinga_planks",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.ACACIA_PLANKS).strength(-1.0f, 3600000.0f).sound(SoundType.CHERRY_WOOD)));
    public static final DeferredBlock<Block> BUBINGA_STAIRS = registerBuilding("bubinga_stairs",
            () -> new StairBlock(BUBINGA_PLANKS.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(BUBINGA_PLANKS.get())));
    public static final DeferredBlock<Block> BUBINGA_SLAB = registerBuilding("bubinga_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(BUBINGA_PLANKS.get())));
    public static final DeferredBlock<Block> BUBINGA_HERRINGBONE = registerBuilding("bubinga_herringbone",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(BUBINGA_PLANKS.get())));
    public static final DeferredBlock<Block> BUBINGA_HERRINGBONE_STAIRS = registerBuilding("bubinga_herringbone_stairs",
            () -> new StairBlock(BUBINGA_HERRINGBONE.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(MAHOGANY_HERRINGBONE.get())));
    public static final DeferredBlock<Block> BUBINGA_HERRINGBONE_SLAB = registerBuilding("bubinga_herringbone_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(BUBINGA_HERRINGBONE.get())));
    public static final DeferredBlock<Block> SMOOTH_BUBINGA = registerBuilding("smooth_bubinga",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(BUBINGA_PLANKS.get())));
    public static final DeferredBlock<Block> SMOOTH_BUBINGA_STAIRS = registerBuilding("smooth_bubinga_stairs",
            () -> new StairBlock(SMOOTH_BUBINGA.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(SMOOTH_BUBINGA.get())));
    public static final DeferredBlock<Block> SMOOTH_BUBINGA_SLAB = registerBuilding("smooth_bubinga_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(SMOOTH_BUBINGA.get())));
    public static final DeferredBlock<Block> BUBINGA_PANEL = registerBuilding("bubinga_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(BUBINGA_PLANKS.get())));
    public static final DeferredBlock<Block> BUBINGA_CABINET = registerBuilding("bubinga_cabinet",
            () -> new CabinetBlock(BlockBehaviour.Properties.ofFullCopy(BUBINGA_PLANKS.get()).noOcclusion()));
    public static final DeferredBlock<Block> BUBINGA_BOOKSHELF = registerBuilding("bubinga_bookshelf",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(BUBINGA_PLANKS.get())));

    // Woods — Ebony
    public static final DeferredBlock<Block> EBONY_PLANKS = registerBuilding("ebony_planks",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.DARK_OAK_PLANKS).strength(-1.0f, 3600000.0f).sound(SoundType.CHERRY_WOOD)));
    public static final DeferredBlock<Block> EBONY_STAIRS = registerBuilding("ebony_stairs",
            () -> new StairBlock(EBONY_PLANKS.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(EBONY_PLANKS.get())));
    public static final DeferredBlock<Block> EBONY_SLAB = registerBuilding("ebony_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(EBONY_PLANKS.get())));
    public static final DeferredBlock<Block> EBONY_HERRINGBONE = registerBuilding("ebony_herringbone",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(EBONY_PLANKS.get())));
    public static final DeferredBlock<Block> EBONY_HERRINGBONE_STAIRS = registerBuilding("ebony_herringbone_stairs",
            () -> new StairBlock(EBONY_HERRINGBONE.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(MAHOGANY_HERRINGBONE.get())));
    public static final DeferredBlock<Block> EBONY_HERRINGBONE_SLAB = registerBuilding("ebony_herringbone_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(EBONY_HERRINGBONE.get())));
    public static final DeferredBlock<Block> SMOOTH_EBONY = registerBuilding("smooth_ebony",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(EBONY_PLANKS.get())));
    public static final DeferredBlock<Block> SMOOTH_EBONY_STAIRS = registerBuilding("smooth_ebony_stairs",
            () -> new StairBlock(SMOOTH_EBONY.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(SMOOTH_EBONY.get())));
    public static final DeferredBlock<Block> SMOOTH_EBONY_SLAB = registerBuilding("smooth_ebony_slab",
            () -> new SlabBlock(BlockBehaviour.Properties.ofFullCopy(SMOOTH_EBONY.get())));
    public static final DeferredBlock<Block> EBONY_PANEL = registerBuilding("ebony_panel",
            () -> new PanelBlock(BlockBehaviour.Properties.ofFullCopy(EBONY_PLANKS.get())));
    public static final DeferredBlock<Block> EBONY_CABINET = registerBuilding("ebony_cabinet",
            () -> new CabinetBlock(BlockBehaviour.Properties.ofFullCopy(EBONY_PLANKS.get()).noOcclusion()));
    public static final DeferredBlock<Block> TRIMMED_EBONY_STAIRS = registerBuilding("trimmed_ebony_stairs",
            () -> new TrimmedStairsBlock(BlockBehaviour.Properties.ofFullCopy(EBONY_PLANKS.get())));
    public static final DeferredBlock<Block> EBONY_BOOKSHELF = registerBuilding("ebony_bookshelf",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(EBONY_PLANKS.get())));

    // Vents
    public static final DeferredBlock<Block> STAINLESS_STEEL_VENT_SHAFT = registerDecoration("stainless_steel_vent_shaft",
            () -> new VentShaftBlock(BlockBehaviour.Properties.of().strength(-1.0f, 3600000.0f).sound(ModSounds.VENT_SHAFT).mapColor(MapColor.COLOR_GRAY)));
    public static final DeferredBlock<Block> STAINLESS_STEEL_VENT_HATCH = registerDecoration("stainless_steel_vent_hatch",
            () -> new VentHatchBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL_VENT_SHAFT.get()).strength(0.3f).sound(SoundType.COPPER).noOcclusion()));
    public static final DeferredBlock<Block> DARK_STEEL_VENT_HATCH = registerDecoration("dark_steel_vent_hatch",
            () -> new VentHatchBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL_VENT_HATCH.get())));
    public static final DeferredBlock<Block> TARNISHED_GOLD_VENT_HATCH = registerDecoration("tarnished_gold_vent_hatch",
            () -> new VentHatchBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL_VENT_HATCH.get())));
    public static final DeferredBlock<Block> DARK_STEEL_VENT_SHAFT = registerDecoration("dark_steel_vent_shaft",
            () -> new VentShaftBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL_VENT_SHAFT.get())));
    public static final DeferredBlock<Block> TARNISHED_GOLD_VENT_SHAFT = registerDecoration("tarnished_gold_vent_shaft",
            () -> new VentShaftBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL_VENT_SHAFT.get())));

    // Furniture / Decor
    public static final DeferredBlock<Block> STAINLESS_STEEL_LADDER = registerDecoration("stainless_steel_ladder",
            () -> new TrainLadderBlock(BlockBehaviour.Properties.of().noOcclusion().strength(0.5f).sound(SoundType.LANTERN)));

    public static final DeferredBlock<Block> OAK_BRANCH = registerBranch("oak_branch", () -> Blocks.OAK_WOOD, true);
    public static final DeferredBlock<Block> SPRUCE_BRANCH = registerBranch("spruce_branch", () -> Blocks.SPRUCE_WOOD, true);
    public static final DeferredBlock<Block> BIRCH_BRANCH = registerBranch("birch_branch", () -> Blocks.BIRCH_WOOD, true);
    public static final DeferredBlock<Block> JUNGLE_BRANCH = registerBranch("jungle_branch", () -> Blocks.JUNGLE_WOOD, true);
    public static final DeferredBlock<Block> ACACIA_BRANCH = registerBranch("acacia_branch", () -> Blocks.ACACIA_WOOD, true);
    public static final DeferredBlock<Block> DARK_OAK_BRANCH = registerBranch("dark_oak_branch", () -> Blocks.DARK_OAK_WOOD, true);
    public static final DeferredBlock<Block> MANGROVE_BRANCH = registerBranch("mangrove_branch", () -> Blocks.MANGROVE_WOOD, true);
    public static final DeferredBlock<Block> CHERRY_BRANCH = registerBranch("cherry_branch", () -> Blocks.CHERRY_WOOD, true);
    public static final DeferredBlock<Block> BAMBOO_POLE = registerBranch("bamboo_pole", () -> Blocks.BAMBOO_BLOCK, true);
    public static final DeferredBlock<Block> CRIMSON_STIPE = registerBranch("crimson_stipe", () -> Blocks.CRIMSON_HYPHAE, false);
    public static final DeferredBlock<Block> WARPED_STIPE = registerBranch("warped_stipe", () -> Blocks.WARPED_HYPHAE, false);
    public static final DeferredBlock<Block> STRIPPED_OAK_BRANCH = registerBranch("stripped_oak_branch", () -> Blocks.STRIPPED_OAK_WOOD, true);
    public static final DeferredBlock<Block> STRIPPED_SPRUCE_BRANCH = registerBranch("stripped_spruce_branch", () -> Blocks.STRIPPED_SPRUCE_WOOD, true);
    public static final DeferredBlock<Block> STRIPPED_BIRCH_BRANCH = registerBranch("stripped_birch_branch", () -> Blocks.STRIPPED_BIRCH_WOOD, true);
    public static final DeferredBlock<Block> STRIPPED_JUNGLE_BRANCH = registerBranch("stripped_jungle_branch", () -> Blocks.STRIPPED_JUNGLE_WOOD, true);
    public static final DeferredBlock<Block> STRIPPED_ACACIA_BRANCH = registerBranch("stripped_acacia_branch", () -> Blocks.STRIPPED_ACACIA_WOOD, true);
    public static final DeferredBlock<Block> STRIPPED_DARK_OAK_BRANCH = registerBranch("stripped_dark_oak_branch", () -> Blocks.STRIPPED_DARK_OAK_WOOD, true);
    public static final DeferredBlock<Block> STRIPPED_MANGROVE_BRANCH = registerBranch("stripped_mangrove_branch", () -> Blocks.STRIPPED_MANGROVE_WOOD, true);
    public static final DeferredBlock<Block> STRIPPED_CHERRY_BRANCH = registerBranch("stripped_cherry_branch", () -> Blocks.STRIPPED_CHERRY_WOOD, true);
    public static final DeferredBlock<Block> STRIPPED_BAMBOO_POLE = registerBranch("stripped_bamboo_pole", () -> Blocks.STRIPPED_BAMBOO_BLOCK, true);
    public static final DeferredBlock<Block> STRIPPED_CRIMSON_STIPE = registerBranch("stripped_crimson_stipe", () -> Blocks.STRIPPED_CRIMSON_HYPHAE, false);
    public static final DeferredBlock<Block> STRIPPED_WARPED_STIPE = registerBranch("stripped_warped_stipe", () -> Blocks.STRIPPED_WARPED_HYPHAE, false);

    public static final DeferredBlock<Block> TRIMMED_RAILING_POST = registerBlockOnly("trimmed_railing_post",
            () -> new RailingPostBlock(BlockBehaviour.Properties.of().sound(SoundType.CHERRY_WOOD_HANGING_SIGN).strength(1f).noOcclusion()));
    public static final DeferredBlock<Block> DIAGONAL_TRIMMED_RAILING = registerBlockOnly("diagonal_trimmed_railing",
            () -> new DiagonalRailingBlock(BlockBehaviour.Properties.ofFullCopy(TRIMMED_RAILING_POST.get())));
    public static final DeferredBlock<Block> TRIMMED_RAILING = registerDecoration("trimmed_railing",
            () -> new RailingBlock(DIAGONAL_TRIMMED_RAILING, TRIMMED_RAILING_POST, BlockBehaviour.Properties.ofFullCopy(TRIMMED_RAILING_POST.get())));

    public static final DeferredBlock<Block> PANEL_STRIPES = registerDecoration("panel_stripes",
            () -> new PanelStripesBlock(BlockBehaviour.Properties.of().sound(SoundType.CHISELED_BOOKSHELF).strength(0.5f).noOcclusion()));
    public static final DeferredBlock<Block> CARGO_BOX = registerDecoration("cargo_box",
            () -> new CargoBoxBlock(BlockBehaviour.Properties.of().strength(1).sound(SoundType.COPPER).mapColor(MapColor.COLOR_GRAY).noOcclusion()));

    public static final DeferredBlock<Block> WHITE_LOUNGE_COUCH = registerDecoration("white_lounge_couch",
            () -> new LoungeCouch(BlockBehaviour.Properties.of().noOcclusion().strength(0.5f).sound(SoundType.CHISELED_BOOKSHELF)));
    public static final DeferredBlock<Block> WHITE_OTTOMAN = registerDecoration("white_ottoman",
            () -> new OttomanBlock(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> BLUE_LOUNGE_COUCH = registerDecoration("blue_lounge_couch",
            () -> new LoungeCouch(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> GREEN_LOUNGE_COUCH = registerDecoration("green_lounge_couch",
            () -> new LoungeCouch(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> RED_LEATHER_COUCH = registerDecoration("red_leather_couch",
            () -> new LeatherCouch(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> BROWN_LEATHER_COUCH = registerDecoration("brown_leather_couch",
            () -> new LeatherCouch(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> BEIGE_LEATHER_COUCH = registerDecoration("beige_leather_couch",
            () -> new LeatherCouch(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> COFFEE_TABLE = registerDecoration("coffee_table",
            () -> new CoffeeTableBlock(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> BAR_TABLE = registerDecoration("bar_table",
            () -> new BarTableBlock(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> BAR_STOOL = registerDecoration("bar_stool",
            () -> new BarStoolBlock(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> WHITE_TRIMMED_BED = registerDecoration("white_trimmed_bed",
            () -> new TrimmedBedBlock(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> RED_TRIMMED_BED = registerDecoration("red_trimmed_bed",
            () -> new TrimmedBedBlock(BlockBehaviour.Properties.ofFullCopy(WHITE_LOUNGE_COUCH.get())));
    public static final DeferredBlock<Block> ROOM_TRUNK = registerDecoration("room_trunk",
            () -> new RoomTrunkBlock(BlockBehaviour.Properties.of().strength(2.0f).sound(SoundType.WOOD)
                    .noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final DeferredBlock<Block> TELEPHONE = registerDecoration("telephone",
            () -> new TelephoneBlock(BlockBehaviour.Properties.of().strength(1.0f).sound(SoundType.COPPER)
                    .noOcclusion().pushReaction(PushReaction.BLOCK).lightLevel(state -> state.getValue(TelephoneBlock.LIT) ? 4 : 0)));
    public static final DeferredBlock<Block> HORN = registerDecoration("horn",
            () -> new HornBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CHAIN).noOcclusion().noCollission()));

    // Lamps
    public static final DeferredBlock<Block> TRIMMED_LANTERN = registerDecoration("trimmed_lantern",
            () -> new TrimmedLanternBlock(BlockBehaviour.Properties.of().strength(0.5f).noOcclusion().lightLevel(createLitActiveLightLevel(15)).sound(SoundType.LANTERN)));
    public static final DeferredBlock<Block> WALL_LAMP = registerDecoration("wall_lamp",
            () -> new WallLampBlock(BlockBehaviour.Properties.ofFullCopy(TRIMMED_LANTERN.get()).lightLevel(createLitActiveLightLevel(15))));
    public static final DeferredBlock<Block> NEON_PILLAR = registerDecoration("neon_pillar",
            () -> new NeonPillarBlock(BlockBehaviour.Properties.of().strength(1.5f).sound(SoundType.COPPER_BULB).lightLevel(createLitActiveLightLevel(15))));
    public static final DeferredBlock<Block> NEON_TUBE = registerDecoration("neon_tube",
            () -> new NeonTubeBlock(BlockBehaviour.Properties.of().strength(1.5f).sound(SoundType.COPPER_BULB).lightLevel(createLitActiveLightLevel(15))));

    public static final DeferredBlock<Block> SMALL_BUTTON = registerDecoration("small_button",
            () -> new SmallButtonBlock(BlockBehaviour.Properties.of().sound(SoundType.CHERRY_WOOD).noOcclusion().noCollission().strength(-1.0f, 3600000.0f)));
    public static final DeferredBlock<Block> ELEVATOR_BUTTON = registerDecoration("elevator_button",
            () -> new ElevatorButtonBlock(BlockBehaviour.Properties.ofFullCopy(SMALL_BUTTON.get())));
    public static final DeferredBlock<Block> STAINLESS_STEEL_SPRINKLER = registerDecoration("stainless_steel_sprinkler",
            () -> new SprinklerBlock(BlockBehaviour.Properties.of().strength(0.5f).noOcclusion().sound(SoundType.LANTERN)));
    public static final DeferredBlock<Block> GOLD_SPRINKLER = registerDecoration("gold_sprinkler",
            () -> new SprinklerBlock(BlockBehaviour.Properties.ofFullCopy(STAINLESS_STEEL_SPRINKLER.get())));
    public static final DeferredBlock<Block> GOLD_ORNAMENT = registerDecoration("gold_ornament",
            () -> new OrnamentBlock(BlockBehaviour.Properties.of().noOcclusion().noCollission().strength(0.25f).sound(SoundType.COPPER)));

    // Wheels
    public static final DeferredBlock<Block> WHEEL = registerDecoration("wheel",
            () -> new WheelBlock(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get()).noOcclusion().sound(SoundType.COPPER)));
    public static final DeferredBlock<Block> RUSTED_WHEEL = registerDecoration("rusted_wheel",
            () -> new WheelBlock(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get()).noOcclusion().sound(SoundType.COPPER)));

    // Platters & Chimney
    public static final DeferredBlock<Block> FOOD_PLATTER = registerDecoration("food_platter",
            () -> new FoodPlatterBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.WHITE_GLAZED_TERRACOTTA)
                    .noOcclusion().sound(SoundType.COPPER).instabreak().noCollission()));
    public static final DeferredBlock<Block> DRINK_TRAY = registerDecoration("drink_tray",
            () -> new DrinkTrayBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.WHITE_GLAZED_TERRACOTTA)
                    .noOcclusion().sound(SoundType.CHERRY_WOOD).instabreak()));
    public static final DeferredBlock<Block> CHIMNEY = registerDecoration("chimney",
            () -> new ChimneyBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BEDROCK).noCollission()));

    public static final DeferredBlock<Block> DOCKING_BLOCK = registerBuilding("docking_block",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(DARK_STEEL.get())));

    // Operator blocks (replaces Fabric BlockSettingsAdditions mixin with native noCollission())
    public static final DeferredBlock<Block> BARRIER_PANEL = registerOperator("barrier_panel",
            () -> new BarrierPanelBlock(BlockBehaviour.Properties.ofFullCopy(ANTHRACITE_STEEL_PANEL.get())
                    .strength(-1.0F, 3600000.8F).noOcclusion().sound(SoundType.STONE)),
            new Item.Properties().rarity(Rarity.EPIC));
    public static final DeferredBlock<Block> LIGHT_BARRIER = registerOperator("light_barrier",
            () -> new LightBarrierBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BARRIER).noCollission()),
            new Item.Properties().rarity(Rarity.EPIC));
    public static final DeferredBlock<HeatSourceBlock> HEAT_SOURCE = registerBlockOnly("heat_source",
            () -> new HeatSourceBlock(BlockBehaviour.Properties.of().noCollission().noOcclusion()
                    .strength(-1.0F, 3600000.0F).noLootTable().pushReaction(PushReaction.BLOCK)));

    static {
        ModItems.OPERATOR_TAB_ITEMS.add(ModItems.register("heat_source",
                () -> new HeatSourceItem(HEAT_SOURCE.get(), new Item.Properties().rarity(Rarity.EPIC))));
        BLOCKS.addAlias(AppleTrainMod.id("small_train_door"), AppleTrainMod.id("navy_steel_door"));
    }

    private ModBlocks() {
    }

    private static ToIntFunction<BlockState> createLitActiveLightLevel(int litLevel) {
        return state -> state.getValue(BlockStateProperties.LIT) && state.getValue(ModProperties.ACTIVE) ? litLevel : 0;
    }

    private static <T extends Block> DeferredBlock<T> registerBlockOnly(String name, Supplier<T> supplier) {
        return BLOCKS.register(name, supplier);
    }

    private static <T extends Block> DeferredBlock<T> registerBuilding(String name, Supplier<T> supplier) {
        return registerWithItem(name, supplier, new Item.Properties(), ModItems.BUILDING_TAB_ITEMS);
    }

    private static <T extends Block> DeferredBlock<T> registerDecoration(String name, Supplier<T> supplier) {
        return registerWithItem(name, supplier, new Item.Properties(), ModItems.DECORATION_TAB_ITEMS);
    }

    private static <T extends Block> DeferredBlock<T> registerOperator(String name, Supplier<T> supplier, Item.Properties itemProperties) {
        return registerWithItem(name, supplier, itemProperties, ModItems.OPERATOR_TAB_ITEMS);
    }

    private static DeferredBlock<Block> registerBranch(String name, Supplier<? extends Block> wood, boolean flammable) {
        return registerDecoration(name, () -> {
            Block base = wood.get();
            return new BranchBlock(BlockBehaviour.Properties.ofFullCopy(base).mapColor(base.defaultMapColor()), flammable);
        });
    }

    private static <T extends Block> DeferredBlock<T> registerWithItem(
            String name,
            Supplier<T> blockSupplier,
            Item.Properties itemProperties,
            List<Supplier<? extends Item>> creativeTabBucket
    ) {
        DeferredBlock<T> block = registerBlockOnly(name, blockSupplier);
        DeferredItem<BlockItem> item = ModItems.register(name, () -> new BlockItem(block.get(), itemProperties));
        creativeTabBucket.add(item);
        return block;
    }

    public static void initStrippedBranches() {
        BranchBlock.STRIPPED_BRANCHES.put(STAINLESS_STEEL_BRANCH.get(), STAINLESS_STEEL);
        BranchBlock.STRIPPED_BRANCHES.put(OAK_BRANCH.get(), STRIPPED_OAK_BRANCH);
        BranchBlock.STRIPPED_BRANCHES.put(SPRUCE_BRANCH.get(), STRIPPED_SPRUCE_BRANCH);
        BranchBlock.STRIPPED_BRANCHES.put(BIRCH_BRANCH.get(), STRIPPED_BIRCH_BRANCH);
        BranchBlock.STRIPPED_BRANCHES.put(JUNGLE_BRANCH.get(), STRIPPED_JUNGLE_BRANCH);
        BranchBlock.STRIPPED_BRANCHES.put(ACACIA_BRANCH.get(), STRIPPED_ACACIA_BRANCH);
        BranchBlock.STRIPPED_BRANCHES.put(DARK_OAK_BRANCH.get(), STRIPPED_DARK_OAK_BRANCH);
        BranchBlock.STRIPPED_BRANCHES.put(MANGROVE_BRANCH.get(), STRIPPED_MANGROVE_BRANCH);
        BranchBlock.STRIPPED_BRANCHES.put(CHERRY_BRANCH.get(), STRIPPED_CHERRY_BRANCH);
        BranchBlock.STRIPPED_BRANCHES.put(BAMBOO_POLE.get(), STRIPPED_BAMBOO_POLE);
        BranchBlock.STRIPPED_BRANCHES.put(CRIMSON_STIPE.get(), STRIPPED_CRIMSON_STIPE);
        BranchBlock.STRIPPED_BRANCHES.put(WARPED_STIPE.get(), STRIPPED_WARPED_STIPE);
    }

    public static void register(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
    }
}
