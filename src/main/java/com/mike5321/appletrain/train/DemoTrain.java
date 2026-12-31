package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.WheelBlock;
import com.mike5321.appletrain.blockentity.BeveragePlateBlockEntity;
import com.mike5321.appletrain.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A reproducible workshop fixture. Nothing is registered until every original has been written. */
final class DemoTrain implements AutoCloseable {
    private static final String NAME = "demo";
    private static final String LINE = "snow_line";
    private static final List<String> SNOW_STEPS = List.of(
            "#32", "#32", "#32", "#32", "#32", "#64", "#64", "#32", "#64", "#64", "station");

    /** A private example for new and existing demo worlds. Never rewrite the fixed line. */
    static PlanDraft tour(TrainData data, String name) {
        if (data.routes.containsKey(name)) throw new IllegalArgumentException("已有同名线路");
        TrainPlan demo = data.plan(NAME);
        RoutePlan route = new RoutePlan(name, RoutePlan.Mode.EVENT, SNOW_STEPS, List.of(
                new RoutePlan.Zone("snow", 0, 0), new RoutePlan.Zone("forest", 4, 8),
                new RoutePlan.Zone("station", 10, -1)));
        route.resolve(data.templates, 42);
        PlanDraft draft = new PlanDraft(null, new TrainPlan(name, 1, demo.origin(), demo.slots(), name), route);
        draft.baseLine = null;
        draft.watch(data);
        return draft;
    }
    private final Map<String, TrainTemplate> templates = new LinkedHashMap<>();
    private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    private final Map<BlockPos, CompoundTag> entities = new LinkedHashMap<>();
    private final ServerLevel workshop;
    private final TrainData data;
    private TrainPlan plan;
    private RoutePlan route;
    private TrainPlan freight;
    private final ChunkLease lease;
    private final Placement placement = new Placement();
    private final BlockJournal journal = new BlockJournal();
    private final SiteCheck siteCheck = new SiteCheck();
    private boolean checked;

    DemoTrain(ServerLevel workshop, TrainData data, BlockPos site, BlockPos origin) {
        this(workshop, data, site, origin, false);
    }

    DemoTrain(ServerLevel workshop, TrainData data, BlockPos site, BlockPos origin, boolean expand) {
        this.workshop = workshop;
        this.data = data;
        if (expand) {
            for (String name : List.of("engine", "coach", "dining")) data.template(name, true);
            this.plan = new TrainPlan("express", 1, origin,
                    List.of(slot("engine"), slot("coach"), slot("dining"), slot("coach")), "parallel");
            this.route = new RoutePlan("parallel", RoutePlan.Mode.INFINITE, RoutePlan.AUTOMATIC.steps());
            freight = new TrainPlan("freight", 1, origin,
                    List.of(slot("engine"), slot("cargo"), slot("cargo")), "");
            cargo(site);
        } else {
            original(site, origin);
        }
        checkNames();
        route.resolve(templates, 0);
        lease = new ChunkLease(workshop);
        try {
            for (TrainTemplate t : templates.values()) siteCheck.add(t.box(), t.name(), lease);
        } catch (RuntimeException ex) {
            close();
            throw ex;
        }
        blocks.forEach((p, state) -> placement.add(p, state, entities.get(p)));
    }

    private void original(BlockPos site, BlockPos origin) {
        this.plan = new TrainPlan(NAME, 1, origin, List.of(slot("engine"), slot("coach"), slot("dining"), slot("coach")), LINE);
        this.route = new RoutePlan(LINE, RoutePlan.Mode.FIXED, SNOW_STEPS);
        car(site, "engine", 16, Blocks.DARK_PRISMARINE);
        car(site.offset(20, 0, 0), "coach", 24, Blocks.RED_TERRACOTTA);
        car(site.offset(48, 0, 0), "dining", 20, Blocks.BLUE_TERRACOTTA);
        station(site.offset(0, 0, 108));
    }

    private static TrainPlan.Slot slot(String name) { return new TrainPlan.Slot(List.of(name)); }

    private void checkNames() {
        if (data.plans.containsKey(plan.name()) || data.routes.containsKey(route.name())
                || freight != null && data.plans.containsKey(freight.name())) {
            throw new IllegalArgumentException(plan.name() + " 或关联方案、线路已存在");
        }
        for (TrainTemplate t : templates.values()) {
            if (data.templates.containsKey(t.name())) throw new IllegalArgumentException("模板已存在 " + t.name());
            for (TrainTemplate other : data.templates.values()) {
                if (!data.yard.reserved(other.name()) && t.box().bounds().intersects(other.box().bounds())) throw new IllegalArgumentException("与原建筑选区重叠 " + other.name());
            }
        }
    }

    boolean tick() {
        if (!lease.ready()) return false;
        if (!checked) {
            checkNames();
            if (!siteCheck.tick(workshop)) return false;
            checked = true;
            data.unfinishedDemo = journal;
        }
        siteCheck.checkPlayers(workshop);
        data.setDirty();
        if (!placement.tick(workshop, journal)) return false;
        checkNames();
        journal.verify(workshop, false);
        data.templates.putAll(templates);
        data.plans.put(plan.name(), plan);
        if (freight != null) data.plans.put(freight.name(), freight);
        data.routes.put(route.name(), route);
        data.unfinishedDemo = null;
        data.setDirty();
        return true;
    }

    private void put(BlockPos base, int x, int y, int z, Block block) {
        blocks.put(base.offset(x, y, z), block.defaultBlockState());
    }

    private void car(BlockPos base, String id, int length, Block trim) {
        TrainBox box = new TrainBox(base, base.offset(length - 1, 6, 8));
        boolean coach = id.equals("coach");
        boolean engine = id.equals("engine");
        for (int x = 0; x < length; x++) {
            for (int z = 0; z < 9; z++) {
                put(base, x, 2, z, z == 4 ? Blocks.STRIPPED_SPRUCE_LOG : Blocks.DARK_OAK_PLANKS);
                if (z == 4 && x % 5 == 2) {
                    blocks.put(base.offset(x, 6, z), ModBlocks.NEON_PILLAR.get().defaultBlockState().setValue(BlockStateProperties.LIT, true));
                } else put(base, x, 6, z, Blocks.DEEPSLATE_TILES);
                if (z >= 2 && z <= 6) put(base, x, 1, z, Blocks.POLISHED_DEEPSLATE);
                if (z == 0 || z == 8) {
                    put(base, x, 3, z, trim);
                    put(base, x, 4, z, x % 5 == 0 || x == length - 1 ? trim : Blocks.GLASS);
                    put(base, x, 5, z, Blocks.STRIPPED_DARK_OAK_LOG);
                }
                if ((x == 0 || x == length - 1) && (z != 4 || engine && x == 0)) {
                    for (int y = 3; y <= 5; y++) put(base, x, y, z, y == 4 ? Blocks.GLASS : trim);
                }
            }
            if (x == 2 || x == 4 || x == length - 3 || x == length - 5) {
                for (int z : new int[] {1, 7}) {
                    blocks.put(base.offset(x, 0, z), ModBlocks.WHEEL.get().defaultBlockState()
                            .setValue(WheelBlock.FACING, z == 1 ? Direction.NORTH : Direction.SOUTH));
                }
            }
        }
        door(base.offset(5, 3, 0), ModBlocks.NAVY_STEEL_DOOR.get(), "");
        if (engine) {
            put(base, 2, 3, 3, ModBlocks.HORN.get());
            put(base, 1, 3, 6, Blocks.CARTOGRAPHY_TABLE);
            put(base, 3, 3, 6, ModBlocks.BAR_STOOL.get());
        } else if (coach) {
            for (int x = 1; x < 11; x++) {
                for (int y = 3; y <= 5; y++) put(base, x, y, 5, Blocks.SPRUCE_PLANKS);
            }
            for (int z = 6; z < 8; z++) for (int y = 3; y <= 5; y++) put(base, 10, y, z, Blocks.SPRUCE_PLANKS);
            door(base.offset(4, 3, 5), ModBlocks.SMALL_WOOD_DOOR.get(), "A");
            put(base, 7, 3, 7, ModBlocks.BLUE_LOUNGE_COUCH.get());
            put(base, 7, 3, 2, ModBlocks.BAR_STOOL.get());
            table(base.offset(14, 3, 2));
        } else {
            for (int x : new int[]{4, 10, 16}) {
                table(base.offset(x, 3, 6));
                table(base.offset(x, 3, 2));
                if (x == 4) blocks.remove(base.offset(5, 3, 2)); // straight approach to the side door
            }
        }
        List<TrainTemplate.Marker> markers = new ArrayList<>();
        if (!engine) device(markers, "lamp", 2, 6, 4);
        if (engine) {
            put(base, 2, 3, 6, Blocks.GOLD_BLOCK);
            put(base, 2, 3, 7, Blocks.WAXED_COPPER_BLOCK);
            put(base, 2, 5, 0, Blocks.WAXED_COPPER_BULB);
            device(markers, "alternator_a", 1, 3, 6);
            device(markers, "alternator_b", 2, 3, 6);
            device(markers, "battery", 2, 3, 7);
            device(markers, "drive", 2, 3, 3);
            device(markers, "camera", 2, 5, 0);
        } else if (coach) {
            BlockPos input = base.offset(19, 3, 2);
            barrel(input, new ItemStack(Items.IRON_INGOT, 32));
            barrel(input.east(), ItemStack.EMPTY);
            put(base, 19, 4, 2, Blocks.WAXED_COPPER_BULB);
            device(markers, "tail_crane", 19, 3, 2);
        } else if (id.equals("dining")) {
            put(base, 5, 2, 0, ModBlocks.DOCKING_BLOCK.get());
            put(base, 8, 5, 0, Blocks.WAXED_COPPER_BULB);
            put(base, 9, 5, 0, Blocks.WAXED_COPPER_BULB);
            device(markers, "medical", 8, 5, 0);
            device(markers, "heat", 9, 5, 0);
            // The hatch is beside the landing, so a passenger walking off the gangway has a solid floor.
            for (int y = 3; y <= 6; y++) {
                blocks.put(base.offset(7, y, 7), Blocks.LADDER.defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
            }
            markers.add(new TrainTemplate.Marker("rescue", TrainTemplate.Purpose.ROOF,
                    new BlockPos(8, 6, 8), Direction.UP, 1, 2, 3));
        }
        markers.add(new TrainTemplate.Marker("right", TrainTemplate.Purpose.SIDE, new BlockPos(5, 3, 0), Direction.NORTH, 1, 2, 3));
        if (!engine) markers.add(new TrainTemplate.Marker("front_glass", TrainTemplate.Purpose.END_WINDOW,
                new BlockPos(0, 2, 4), Direction.WEST, 1, 3, 0));
        markers.add(new TrainTemplate.Marker("rear_glass", TrainTemplate.Purpose.END_WINDOW,
                new BlockPos(length - 1, 2, 4), Direction.EAST, 1, 3, 0));
        templates.put(id, new TrainTemplate(id, 1, box, new BlockPos(1, 2, 4),
                List.of(new TrainTemplate.Spawn(new BlockPos(3, 3, 4), 90),
                        new TrainTemplate.Spawn(new BlockPos(length - 4, 3, 4), -90)),
                markers, null));
    }

    String completion() {
        return freight == null ? "已创建 demo、engine、coach、dining 与 snow_line，请执行 /appletrain:train check demo"
                : "已创建双线 parallel、主车 express 与副车 freight，请执行 /appletrain:train run express 42";
    }

    private static void device(List<TrainTemplate.Marker> markers, String name, int x, int y, int z) {
        markers.add(new TrainTemplate.Marker(name, TrainTemplate.Purpose.DEVICE, new BlockPos(x, y, z), Direction.DOWN, 1, 1, 0));
    }

    private void barrel(BlockPos pos, ItemStack goods) {
        BlockState state = Blocks.BARREL.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH);
        blocks.put(pos, state);
        BarrelBlockEntity barrel = new BarrelBlockEntity(pos, state);
        if (!goods.isEmpty()) barrel.setItem(0, goods);
        entities.put(pos, barrel.saveWithoutMetadata(workshop.registryAccess()));
    }

    private void cargo(BlockPos base) {
        car(base, "cargo", 24, Blocks.ORANGE_TERRACOTTA);
        TrainTemplate t = templates.get("cargo");
        // The aisle and the south-facing hatch have a clear landing on both sides.
        for (int x = 1; x <= 22; x++) {
            for (int z : new int[]{2, 6}) {
                for (int y = 3; y <= 4; y++) {
                    BlockPos pos = base.offset(x, y, z);
                    blocks.remove(pos);
                    entities.remove(pos);
                }
            }
            if (x % 6 <= 1 && x > 7) put(base, x, 3, 1, Blocks.SPRUCE_PLANKS);
        }
        BlockPos hatch = base.offset(5, 3, 8);
        put(base, 5, 2, 8, ModBlocks.DOCKING_BLOCK.get());
        door(hatch, ModBlocks.NAVY_STEEL_DOOR.get(), "");
        for (BlockPos p : List.of(hatch, hatch.above())) blocks.put(p, blocks.get(p).setValue(SmallDoorBlock.FACING, Direction.SOUTH));
        BlockPos barrelPos = base.offset(8, 3, 7);
        BlockState barrel = Blocks.BARREL.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH);
        blocks.put(barrelPos, barrel);
        BarrelBlockEntity container = new BarrelBlockEntity(barrelPos, barrel);
        container.setItem(0, new ItemStack(Items.COPPER_INGOT, 3));
        entities.put(barrelPos, container.saveWithoutMetadata(workshop.registryAccess()));
        List<TrainTemplate.Marker> markers = new ArrayList<>(t.markers());
        markers.add(new TrainTemplate.Marker("lintel", TrainTemplate.Purpose.FRAGILE, new BlockPos(5, 5, 8), Direction.SOUTH, 1, 1, 0));
        markers.add(new TrainTemplate.Marker("left", TrainTemplate.Purpose.SIDE, new BlockPos(5, 3, 8), Direction.SOUTH, 1, 2, 3));
        markers.add(new TrainTemplate.Marker("manifest", TrainTemplate.Purpose.DEVICE, new BlockPos(8, 3, 7), Direction.NORTH, 1, 1, 0));
        markers.add(new TrainTemplate.Marker("porthole", TrainTemplate.Purpose.WINDOW, new BlockPos(12, 4, 8), Direction.SOUTH, 1, 1, 0));
        templates.put("cargo", t.edit(t.anchor(), t.spawns(), markers));
    }

    private void door(BlockPos pos, Block block, String key) {
        BlockState state = block.defaultBlockState().setValue(SmallDoorBlock.FACING, Direction.NORTH);
        blocks.put(pos, state);
        blocks.put(pos.above(), state.setValue(SmallDoorBlock.HALF, DoubleBlockHalf.UPPER));
        CompoundTag data = new CompoundTag();
        data.putString("keyName", key);
        entities.put(pos, data);
    }

    private void table(BlockPos pos) {
        blocks.put(pos, Blocks.SPRUCE_PLANKS.defaultBlockState());
        blocks.put(pos.west(), ModBlocks.BAR_STOOL.get().defaultBlockState());
        blocks.put(pos.east(), ModBlocks.BAR_STOOL.get().defaultBlockState());
        BlockState plate = ModBlocks.FOOD_PLATTER.get().defaultBlockState();
        blocks.put(pos.above(), plate);
        BeveragePlateBlockEntity be = new BeveragePlateBlockEntity(pos.above(), plate);
        be.setDrink(false);
        be.addItem(new ItemStack(Items.APPLE));
        entities.put(pos.above(), be.saveWithoutMetadata(workshop.registryAccess()));
    }

    private void scene(String id, BlockPos base, int length, int height, int width, TrainTemplate.Scenery scene) {
        TrainBox box = new TrainBox(base, base.offset(length - 1, height - 1, width - 1));
        templates.put(id, new TrainTemplate(id, 1, box, null, List.of(), List.of(), scene));
    }

    private void station(BlockPos base) {
        scene("station", base, 112, 6, 6, new TrainTemplate.Scenery(TrainTemplate.Layer.SLICE, 0, 10, "open", "open", 12, Direction.NORTH));
        for (int x = 0; x < 112; x++) {
            for (int z = 0; z < 6; z++) {
                put(base, x, 0, z, z == 5 ? Blocks.YELLOW_CONCRETE : Blocks.SMOOTH_STONE);
                put(base, x, 5, z, z == 3 && x % 7 == 0 ? Blocks.SEA_LANTERN : Blocks.CUT_COPPER);
            }
            if (x % 8 == 0) for (int y = 1; y < 5; y++) put(base, x, y, 0, Blocks.POLISHED_ANDESITE);
            else blocks.put(base.offset(x, 1, 0), Blocks.SPRUCE_FENCE.defaultBlockState()
                    .setValue(BlockStateProperties.WEST, true).setValue(BlockStateProperties.EAST, x < 111));
        }
        BlockPos pos = base.offset(17, 1, 2);
        BlockState barrel = Blocks.BARREL.defaultBlockState();
        blocks.put(pos, barrel);
        BarrelBlockEntity container = new BarrelBlockEntity(pos, barrel);
        container.setItem(0, new ItemStack(Items.APPLE));
        entities.put(pos, container.saveWithoutMetadata(workshop.registryAccess()));
    }

    @Override public void close() { lease.close(); }
}
