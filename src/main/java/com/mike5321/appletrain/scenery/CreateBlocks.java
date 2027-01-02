package com.mike5321.appletrain.scenery;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;

/**
 * Typed registry lookup and block-state builders for Create 6.0.10 architectural, geological,
 * railway, and kinetic scenery blocks.
 */
public final class CreateBlocks {
    private CreateBlocks() {
    }

    public static Block get(String path, Block fallback) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("create", path);
        return BuiltInRegistries.BLOCK.getOptional(id).orElse(fallback);
    }

    public static BlockState state(String path, Block fallback) {
        return get(path, fallback).defaultBlockState();
    }

    // Casings & industrial framing
    public static Block andesiteCasing() { return get("andesite_casing", Blocks.POLISHED_ANDESITE); }
    public static Block brassCasing() { return get("brass_casing", Blocks.WAXED_COPPER_BLOCK); }
    public static Block copperCasing() { return get("copper_casing", Blocks.WAXED_EXPOSED_COPPER); }
    public static Block railwayCasing() { return get("railway_casing", Blocks.POLISHED_DEEPSLATE); }
    public static Block industrialIron() { return get("industrial_iron_block", Blocks.NETHERITE_BLOCK); }
    public static Block weatheredIron() { return get("weathered_iron_block", Blocks.TUFF_BRICKS); }
    public static Block metalGirder() { return get("metal_girder", Blocks.POLISHED_DEEPSLATE_WALL); }

    // Windows & glass
    public static Block framedGlass() { return get("framed_glass", Blocks.GLASS); }
    public static Block tiledGlass() { return get("tiled_glass", Blocks.TINTED_GLASS); }
    public static Block industrialIronWindow() { return get("industrial_iron_window", Blocks.GRAY_STAINED_GLASS); }
    public static Block ornateIronWindow() { return get("ornate_iron_window", Blocks.LIGHT_GRAY_STAINED_GLASS); }
    public static Block spruceWindow() { return get("spruce_window", Blocks.BROWN_STAINED_GLASS); }
    public static Block darkOakWindow() { return get("dark_oak_window", Blocks.BROWN_STAINED_GLASS); }

    // Copper roofing
    public static Block copperShingles() { return get("waxed_copper_shingles", Blocks.WAXED_CUT_COPPER); }
    public static Block copperShingleStairs() { return get("waxed_copper_shingle_stairs", Blocks.WAXED_CUT_COPPER_STAIRS); }
    public static Block copperShingleSlab() { return get("waxed_copper_shingle_slab", Blocks.WAXED_CUT_COPPER_SLAB); }
    public static Block weatheredCopperShingles() { return get("waxed_weathered_copper_shingles", Blocks.WAXED_WEATHERED_CUT_COPPER); }
    public static Block weatheredCopperShingleStairs() { return get("waxed_weathered_copper_shingle_stairs", Blocks.WAXED_WEATHERED_CUT_COPPER_STAIRS); }
    public static Block weatheredCopperShingleSlab() { return get("waxed_weathered_copper_shingle_slab", Blocks.WAXED_WEATHERED_CUT_COPPER_SLAB); }
    public static Block oxidizedCopperTiles() { return get("waxed_oxidized_copper_tiles", Blocks.WAXED_OXIDIZED_CUT_COPPER); }

    // Geological stones & cut masonry
    public static Block limestone() { return get("limestone", Blocks.CALCITE); }
    public static Block layeredLimestone() { return get("layered_limestone", Blocks.CALCITE); }
    public static Block polishedLimestone() { return get("polished_cut_limestone", Blocks.SMOOTH_QUARTZ); }
    public static Block smallLimestoneBricks() { return get("small_limestone_bricks", Blocks.STONE_BRICKS); }
    public static Block limestonePillar() { return get("limestone_pillar", Blocks.QUARTZ_PILLAR); }

    public static Block asurine() { return get("asurine", Blocks.PRISMARINE); }
    public static Block layeredAsurine() { return get("layered_asurine", Blocks.DARK_PRISMARINE); }
    public static Block smallAsurineBricks() { return get("small_asurine_bricks", Blocks.PRISMARINE_BRICKS); }

    public static Block ochrum() { return get("ochrum", Blocks.SMOOTH_SANDSTONE); }
    public static Block layeredOchrum() { return get("layered_ochrum", Blocks.SANDSTONE); }
    public static Block smallOchrumBricks() { return get("small_ochrum_bricks", Blocks.MUD_BRICKS); }

    public static Block veridium() { return get("veridium", Blocks.MOSSY_COBBLESTONE); }
    public static Block layeredVeridium() { return get("layered_veridium", Blocks.MOSSY_STONE_BRICKS); }
    public static Block smallVeridiumBricks() { return get("small_veridium_bricks", Blocks.MOSSY_STONE_BRICKS); }

    public static Block crimsite() { return get("crimsite", Blocks.TERRACOTTA); }
    public static Block layeredCrimsite() { return get("layered_crimsite", Blocks.RED_TERRACOTTA); }

    public static Block layeredCalcite() { return get("layered_calcite", Blocks.CALCITE); }
    public static Block layeredTuff() { return get("layered_tuff", Blocks.TUFF); }
    public static Block layeredDeepslate() { return get("layered_deepslate", Blocks.DEEPSLATE); }

    public static Block polishedCutAndesite() { return get("polished_cut_andesite", Blocks.POLISHED_ANDESITE); }
    public static Block smallAndesiteBricks() { return get("small_andesite_bricks", Blocks.STONE_BRICKS); }
    public static Block andesitePillar() { return get("andesite_pillar", Blocks.POLISHED_BASALT); }
    public static Block polishedCutDeepslate() { return get("polished_cut_deepslate", Blocks.POLISHED_DEEPSLATE); }
    public static Block smallDeepslateBricks() { return get("small_deepslate_bricks", Blocks.DEEPSLATE_BRICKS); }
    public static Block deepslatePillar() { return get("deepslate_pillar", Blocks.POLISHED_BASALT); }

    // Machinery, lighting & railway
    public static Block waterWheel() { return get("water_wheel", Blocks.SPRUCE_WOOD); }
    public static Block largeWaterWheel() { return get("large_water_wheel", Blocks.DARK_OAK_WOOD); }
    public static Block windmillBearing() { return get("windmill_bearing", Blocks.PISTON); }
    public static Block whiteSail() { return get("white_sail", Blocks.WHITE_WOOL); }
    public static Block orangeSail() { return get("orange_sail", Blocks.ORANGE_WOOL); }
    public static Block shaft() { return get("shaft", Blocks.LIGHTNING_ROD); }
    public static Block cogwheel() { return get("cogwheel", Blocks.SPRUCE_FENCE); }
    public static Block largeCogwheel() { return get("large_cogwheel", Blocks.DARK_OAK_FENCE); }
    public static Block flywheel() { return get("flywheel", Blocks.WAXED_COPPER_BLOCK); }
    public static Block fluidPipe() { return get("fluid_pipe", Blocks.WAXED_CUT_COPPER); }
    public static Block fluidTank() { return get("fluid_tank", Blocks.WAXED_COPPER_BLOCK); }
    public static Block steamWhistle() { return get("steam_whistle", Blocks.BELL); }
    public static Block roseQuartzLamp() { return get("rose_quartz_lamp", Blocks.REDSTONE_LAMP); }

    /** East-West Create railway track ({@code shape=xo}). */
    public static BlockState eastWestTrack() {
        return track(0, false);
    }

    /**
     * Create single-axis track ({@code xo} straight, {@code pd} (+X,+Z) diagonal, {@code nd} (+X,-Z) diagonal).
     * Turnouts and curves keep their single-axis {@code shape} and set {@code turn=true} ({@code TrackBlock.HAS_BE})
     * so {@code TrackBlockEntity} owns the smooth {@code BezierConnection} without hard-overlapping crossing rails.
     */
    public static BlockState track(int slope, boolean turn) {
        Block track = get("track", Blocks.RAIL);
        BlockState state = track.defaultBlockState();
        String shape = slope == 0 ? "xo" : slope > 0 ? "pd" : "nd";
        state = setStringProperty(state, "shape", shape);
        state = setBooleanProperty(state, "turn", turn);
        if (state.hasProperty(BlockStateProperties.RAIL_SHAPE)) {
            state = state.setValue(BlockStateProperties.RAIL_SHAPE, net.minecraft.world.level.block.state.properties.RailShape.EAST_WEST);
        }
        return state;
    }

    /**
     * Builds one entry for {@code TrackBlockEntity}'s {@code Connections} NBT list in Create 6.0.x format,
     * with positions and curve start points expressed relative to the owning block entity's lower corner.
     */
    public static CompoundTag bezierConnectionTag(
            BlockPos otherRelPos,
            Vec3 localStartSelf,
            Vec3 localStartOther,
            Vec3 normedAxisSelf,
            Vec3 normedAxisOther,
            boolean primary
    ) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("Girder", false);
        tag.putBoolean("Primary", primary);
        tag.putString("Material", "create:andesite");

        ListTag positions = new ListTag();
        CompoundTag pos0 = new CompoundTag();
        pos0.put("Pos", NbtUtils.writeBlockPos(BlockPos.ZERO));
        CompoundTag pos1 = new CompoundTag();
        pos1.put("Pos", NbtUtils.writeBlockPos(otherRelPos));
        positions.add(pos0);
        positions.add(pos1);
        tag.put("Positions", positions);

        ListTag starts = new ListTag();
        starts.add(vecCompound(localStartSelf));
        starts.add(vecCompound(localStartOther));
        tag.put("Starts", starts);

        ListTag axes = new ListTag();
        axes.add(vecCompound(normedAxisSelf));
        axes.add(vecCompound(normedAxisOther));
        tag.put("Axes", axes);

        Vec3 up = new Vec3(0.0, 1.0, 0.0);
        ListTag normals = new ListTag();
        normals.add(vecCompound(up));
        normals.add(vecCompound(up));
        tag.put("Normals", normals);
        return tag;
    }

    private static CompoundTag vecCompound(Vec3 v) {
        ListTag list = new ListTag();
        list.add(DoubleTag.valueOf(v.x));
        list.add(DoubleTag.valueOf(v.y));
        list.add(DoubleTag.valueOf(v.z));
        CompoundTag wrapper = new CompoundTag();
        wrapper.put("V", list);
        return wrapper;
    }

    /** Create metal girder aligned along a specific axis ({@code X}, {@code Y}, or {@code Z}). */
    public static BlockState girderAxis(Direction.Axis axis) {
        BlockState state = metalGirder().defaultBlockState();
        state = setBooleanProperty(state, "x", axis == Direction.Axis.X);
        state = setBooleanProperty(state, "z", axis == Direction.Axis.Z);
        state = setBooleanProperty(state, "top", axis == Direction.Axis.Y);
        state = setBooleanProperty(state, "bottom", axis == Direction.Axis.Y);
        if (state.hasProperty(BlockStateProperties.AXIS)) {
            state = state.setValue(BlockStateProperties.AXIS, axis);
        }
        return state;
    }

    public static BlockState axisState(Block block, Direction.Axis axis) {
        BlockState state = block.defaultBlockState();
        if (state.hasProperty(BlockStateProperties.AXIS)) {
            return state.setValue(BlockStateProperties.AXIS, axis);
        }
        if (state.hasProperty(BlockStateProperties.FACING)) {
            Direction dir = switch (axis) {
                case X -> Direction.EAST;
                case Y -> Direction.UP;
                case Z -> Direction.SOUTH;
            };
            return state.setValue(BlockStateProperties.FACING, dir);
        }
        return state;
    }

    public static BlockState facingState(Block block, Direction facing) {
        BlockState state = block.defaultBlockState();
        if (state.hasProperty(BlockStateProperties.FACING)) {
            return state.setValue(BlockStateProperties.FACING, facing);
        }
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) && facing.getAxis().isHorizontal()) {
            return state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        }
        return state;
    }

    public static BlockState litLamp() {
        BlockState lamp = roseQuartzLamp().defaultBlockState();
        if (lamp.hasProperty(BlockStateProperties.LIT)) {
            return lamp.setValue(BlockStateProperties.LIT, true);
        }
        lamp = setBooleanProperty(lamp, "powering", true);
        return lamp;
    }

    public static BlockState stair(Block stairBlock, Direction facing, boolean upsideDown) {
        BlockState state = stairBlock.defaultBlockState();
        if (state.hasProperty(StairBlock.FACING) && facing.getAxis().isHorizontal()) {
            state = state.setValue(StairBlock.FACING, facing);
        }
        if (state.hasProperty(StairBlock.HALF)) {
            state = state.setValue(StairBlock.HALF, upsideDown ? Half.TOP : Half.BOTTOM);
        }
        return state;
    }

    public static BlockState slab(Block slabBlock, boolean top) {
        BlockState state = slabBlock.defaultBlockState();
        if (state.hasProperty(SlabBlock.TYPE)) {
            state = state.setValue(SlabBlock.TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
        }
        return state;
    }

    private static BlockState setBooleanProperty(BlockState state, String propName, boolean value) {
        for (Property<?> prop : state.getProperties()) {
            if (prop.getName().equals(propName) && prop.getValueClass() == Boolean.class) {
                @SuppressWarnings("unchecked")
                Property<Boolean> boolProp = (Property<Boolean>) prop;
                return state.setValue(boolProp, value);
            }
        }
        return state;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState setStringProperty(BlockState state, String propName, String valueName) {
        for (Property<?> prop : state.getProperties()) {
            if (prop.getName().equals(propName)) {
                var parsed = prop.getValue(valueName);
                if (parsed.isPresent()) {
                    return state.setValue((Property) prop, (Comparable) parsed.get());
                }
            }
        }
        return state;
    }
}
