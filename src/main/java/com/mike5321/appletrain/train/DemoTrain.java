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
import net.minecraft.world.level.block.LeavesBlock;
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
                "snow+signs", "snow+signs", "snow+signs", "snow+signs", "tunnel_in", "tunnel", "tunnel",
                "tunnel_out", "forest", "forest", "station_track+station");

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
            this.route = new RoutePlan("parallel", RoutePlan.Mode.INFINITE, List.of("double_track"));
            freight = new TrainPlan("freight", 1, origin,
                    List.of(slot("engine"), slot("cargo"), slot("cargo")), "");
            cargo(site);
            parallel(site.offset(0, 0, 12));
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
        landscape(site.offset(0, 0, 16), "snow", 32, false);
        landscape(site.offset(36, 0, 16), "forest", 64, true);
        signs(site.offset(0, 0, 59));
        tunnel(site.offset(0, 0, 64), "tunnel_in", 32, "open", "bore");
        tunnel(site.offset(36, 0, 64), "tunnel", 64, "bore", "bore");
        tunnel(site.offset(104, 0, 64), "tunnel_out", 32, "bore", "open");
        station(site.offset(0, 0, 108));
        landscape(site.offset(0, 0, 118), "station_track", 112, false);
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

    private void parallel(BlockPos base) {
        scene("double_track", base, 64, 19, 49,
                new TrainTemplate.Scenery(TrainTemplate.Layer.TRACK, 4, 24, "open", "open", 0, null));
        for (int x = 0; x < 64; x++) {
            for (int z = 0; z <= 48; z++) {
                int gauge = Math.min(Math.abs(z - 24), Math.abs(z - 12));
                put(base, x, 0, z, gauge > 4 ? Blocks.SNOW_BLOCK : x % 2 == 0 ? Blocks.SPRUCE_PLANKS : Blocks.ANDESITE);
                if (gauge == 3) put(base, x, 1, z, Blocks.POLISHED_ANDESITE);
                int height = Math.max(0, Math.max(5 - z, z - 37));
                for (int y = 1; y <= height; y++) put(base, x, y, z, y == height ? Blocks.SNOW_BLOCK : Blocks.STONE);
            }
            if (x % 9 == 4) {
                tree(base, x, 3, 2, 9 + x % 4);
                tree(base, x, 43, 6, 9 + x % 3); // leave the southern flight path clear
            }
        }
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

    private static final int CENTER = 20;

    private void landscape(BlockPos base, String id, int length, boolean forest) {
        scene(id, base, length, 20, CENTER * 2 + 1,
                new TrainTemplate.Scenery(TrainTemplate.Layer.TRACK, 4, CENTER, "open", "open", 0, null));
        for (int x = 0; x < length; x++) {
            snowbank(base, x);
            if (x < 3 || x >= length - 3) continue;
            if (x % (forest ? 6 : 12) == 3) tree(base, x, CENTER + 10 + x % 5, 9 + x % 4);
            if (x % (forest ? 7 : 11) == 5) tree(base, x, CENTER - 14 - x % 2, 10 + x % 5);
        }
    }

    /** A continuous embankment on both sides, including the open ends of the tunnel. */
    private void snowbank(BlockPos base, int x) {
        for (int z = 0; z <= 2 * CENTER; z++) {
            int lateral = Math.abs(z - CENTER);
            int height = ridge(x, z);
            for (int y = 0; y <= height; y++) {
                Block block = y == height ? Blocks.SNOW_BLOCK : y == height - 1 ? Blocks.ANDESITE : Blocks.STONE;
                if (lateral <= 4) block = x % 2 == 0 ? Blocks.SPRUCE_PLANKS : Blocks.ANDESITE;
                put(base, x, y, z, block);
            }
            if (lateral == 3) put(base, x, 1, z, Blocks.POLISHED_ANDESITE);
        }
    }

    private static int ridge(int x, int z) {
        int lateral = Math.abs(z - CENTER);
        if (lateral < 8) return 0;
        if (lateral <= 12) return Math.min(2, lateral - 8);
        double angle = x * Math.PI / 16 + (z < CENTER ? 1.25 : 0);
        return 2 + (int) ((lateral - 12) * (1.12 + 0.37 * Math.sin(angle) + 0.23 * Math.cos(3 * angle)));
    }

    private void tree(BlockPos base, int x, int z, int height) {
        tree(base, x, z, ridge(x, z), height);
    }

    private void tree(BlockPos base, int x, int z, int ground, int height) {
        int tip = Math.min(18, ground + height);
        for (int y = ground + 1; y <= tip; y++) {
            put(base, x, y, z, Blocks.SPRUCE_LOG);
            if (y < ground + 3) continue;
            int radius = y >= tip - 1 ? 1 : y % 3 == 0 && y < tip - 4 ? 3 : 2;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) > radius || dx == 0 && dz == 0) continue;
                    blocks.putIfAbsent(base.offset(x + dx, y, z + dz),
                            Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
                }
            }
        }
        blocks.put(base.offset(x, tip, z), Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
        put(base, x, tip + 1, z, Blocks.SNOW_BLOCK);
    }

    private void signs(BlockPos base) {
        scene("signs", base, 32, 8, 2, new TrainTemplate.Scenery(TrainTemplate.Layer.RIGHT, 4, 10, "open", "open", 0, null));
        for (int y = 2; y <= 6; y++) put(base, 12, y, 1, y == 6 ? Blocks.SEA_LANTERN : Blocks.DARK_OAK_FENCE);
        for (int x = 11; x <= 13; x++) put(base, x, 5, 1, x == 12 ? Blocks.WHITE_CONCRETE : Blocks.RED_CONCRETE);
    }

    private void tunnel(BlockPos base, String id, int length, String entry, String exit) {
        boolean covered = id.equals("tunnel");
        int center = covered ? 7 : CENTER;
        scene(id, base, length, covered ? 12 : 20, center * 2 + 1,
                new TrainTemplate.Scenery(TrainTemplate.Layer.SLICE, 4, center, entry, exit, 0, null));
        for (int x = 0; x < length; x++) {
            int depth = id.equals("tunnel_in") ? 21 - x : x - 10;
            if (!covered) {
                snowbank(base, x);
                mountain(base, x, depth);
                if (depth < 0) continue;
            }
            boolean portal = !covered && depth <= 1;
            for (int z = center - 7; z <= center + 7; z++) {
                int lateral = Math.abs(z - center);
                put(base, x, 0, z, x % 2 == 0 && lateral <= 4 ? Blocks.SPRUCE_PLANKS : Blocks.ANDESITE);
                if (lateral == 3) put(base, x, 1, z, Blocks.POLISHED_ANDESITE);
                put(base, x, 11, z, Blocks.DEEPSLATE_BRICKS);
                if (lateral == 6) put(base, x, 10, z, Blocks.POLISHED_DEEPSLATE);
                if (portal) {
                    put(base, x, 11, z, lateral == 0 ? Blocks.CHISELED_STONE_BRICKS : Blocks.STONE_BRICKS);
                    if (lateral >= 5) put(base, x, 10, z, Blocks.STONE_BRICKS);
                    if (lateral == 6) {
                        for (int y = 1; y <= 9; y++) {
                            put(base, x, y, z, y == 7 ? Blocks.OCHRE_FROGLIGHT : y < 4 ? Blocks.DEEPSLATE_BRICKS : Blocks.STONE_BRICKS);
                        }
                    }
                }
                if (lateral == 7) for (int y = 1; y < 11; y++) {
                    put(base, x, y, z, x % 8 == 0 && y == 6 ? Blocks.OCHRE_FROGLIGHT
                            : x % 8 == 0 || y < 4 ? Blocks.DEEPSLATE_TILES : Blocks.STONE_BRICKS);
                }
            }
        }
    }

    /** Snow-covered rock connects the portal to both embankments, leaving the train and its roof clear. */
    private void mountain(BlockPos base, int x, int depth) {
        for (int z = 0; z <= 2 * CENTER; z++) {
            int lateral = Math.abs(z - CENTER);
            int floor = lateral > 7 ? ridge(x, z) + 1 : 12;
            if (lateral <= 7 && depth < 0) continue;
            int slope = depth + Math.max(0, lateral - 7) / 3;
            int peak = 16 + (int) Math.round(Math.sin(x * 0.53 + z * 0.3) + 1.5 * Math.cos(z * 0.59 - x * 0.2));
            int height = Math.min(peak, slope < 0 ? 12 + 2 * slope : 12 + slope * 2);
            for (int y = floor; y <= height; y++) {
                Block rock = (x + y / 3 + z * 5) % 4 == 0 ? Blocks.ANDESITE : Blocks.STONE;
                put(base, x, y, z, y == height ? Blocks.SNOW_BLOCK : rock);
            }
        }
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
