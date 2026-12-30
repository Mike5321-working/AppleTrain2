package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.WheelBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One-click starter skeletons for the admin workshop.
 * Builds a minimal, validation-passing frame on empty space and optionally registers it as a ready template.
 */
final class WorkshopGuide {
    private WorkshopGuide() {}

    record Result(TrainBox box, @Nullable TrainTemplate template, String summary) {}

    /**
     * @param kind     "car" | "straight" | "transition_in" | "transition_out" | "station"
     * @param name     template ID (required when register == true)
     * @param length   car length 12..32 (used for "car", ignored for fixed-size scenery presets)
     * @param register if true, immediately registers the skeleton as a template with valid metadata
     */
    static Result build(ServerPlayer player, TrainData data, String kind, String name, int length, boolean register) {
        if (!Workshop.is(player.level()) || !Workshop.allowed(player)) {
            throw new IllegalStateException("请先进入建造区（OP 2 权限）");
        }
        Result result = buildInLevel(player.serverLevel(), data, player.blockPosition(), kind, name, length, register);
        if (result.template != null) {
            Workshop.mark(player, result.template, Workshop.ToolMode.SELECT, null);
        } else {
            Workshop.select(player, new Workshop.Selection(result.box.min(), result.box.max(), Workshop.ToolMode.SELECT, "", 0, null));
        }
        return result;
    }

    static Result buildInLevel(ServerLevel workshop, TrainData data, BlockPos around, String kind, String name, int length, boolean register) {
        if (register) {
            TrainTemplate.id(name);
            data.yard.editable(name);
            if (data.templates.containsKey(name)) throw new IllegalArgumentException("已有模板 " + name);
        }
        int len, h, w;
        switch (kind) {
            case "car" -> {
                if (length < 12 || length > 32) throw new IllegalArgumentException("车厢骨架长度应为 12–32 格");
                len = length;
                h = 7;
                w = 9;
            }
            case "straight", "transition_in", "transition_out" -> {
                len = 32;
                h = 14;
                w = 25;
            }
            case "station" -> {
                len = 96;
                h = 6;
                w = 6;
            }
            default -> throw new IllegalArgumentException("未知骨架类型 " + kind);
        }

        BlockPos start = findEmptyOrigin(workshop, data, around, len, h, w);
        TrainBox box = new TrainBox(start, start.offset(len - 1, h - 1, w - 1));
        box.checkWorld(workshop, kind);
        box.checkSize();

        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        BlockPos doorPos = null;
        BlockPos barrelPos = null;
        TrainTemplate template = null;

        switch (kind) {
            case "car" -> {
                buildCar(blocks, start, len);
                doorPos = start.offset(5, 3, 0);
                if (register) {
                    template = new TrainTemplate(name, 1, box, new BlockPos(1, 2, 4),
                            List.of(new TrainTemplate.Spawn(new BlockPos(3, 3, 4), -90),
                                    new TrainTemplate.Spawn(new BlockPos(len - 4, 3, 4), 90)),
                            List.of(
                                    new TrainTemplate.Marker("right", TrainTemplate.Purpose.SIDE, new BlockPos(5, 3, 0), Direction.NORTH, 1, 2, 3),
                                    new TrainTemplate.Marker("front_glass", TrainTemplate.Purpose.END_WINDOW, new BlockPos(0, 2, 4), Direction.WEST, 1, 3, 0),
                                    new TrainTemplate.Marker("rear_glass", TrainTemplate.Purpose.END_WINDOW, new BlockPos(len - 1, 2, 4), Direction.EAST, 1, 3, 0),
                                    new TrainTemplate.Marker("lamp", TrainTemplate.Purpose.DEVICE, new BlockPos(2, 6, 4), Direction.DOWN, 1, 1, 0)
                            ), null);
                }
            }
            case "straight" -> {
                buildStraight(blocks, start, len);
                // Give the first test run a visible reference at window height on either side.
                for (int z : new int[]{4, 20}) {
                    int x = z == 4 ? 8 : 24;
                    for (int y = 2; y < 6; y++) put(blocks, start, x, y, z, Blocks.POLISHED_DEEPSLATE);
                    put(blocks, start, x, 6, z, Blocks.OCHRE_FROGLIGHT);
                    put(blocks, start, x, 7, z, Blocks.DEEPSLATE_TILES);
                }
                if (register) {
                    template = new TrainTemplate(name, 1, box, null, List.of(), List.of(),
                            new TrainTemplate.Scenery(TrainTemplate.Layer.TRACK, 4, 12, "open", "open", 0, null));
                }
            }
            case "transition_in", "transition_out" -> {
                boolean entering = kind.equals("transition_in");
                buildTransition(blocks, start, len, entering);
                if (register) {
                    template = new TrainTemplate(name, 1, box, null, List.of(), List.of(),
                            new TrainTemplate.Scenery(TrainTemplate.Layer.SLICE, 4, 12,
                                    entering ? "open" : "bore", entering ? "bore" : "open", 0, null));
                }
            }
            case "station" -> {
                buildStation(blocks, start, len);
                barrelPos = start.offset(17, 1, 2);
                if (register) {
                    template = new TrainTemplate(name, 1, box, null, List.of(), List.of(),
                            new TrainTemplate.Scenery(TrainTemplate.Layer.SLICE, 0, 10, "open", "open", 12, Direction.NORTH));
                }
            }
        }

        blocks.forEach((pos, state) -> workshop.setBlock(pos, state, BlockJournal.FLAGS));
        if (doorPos != null && workshop.getBlockEntity(doorPos) instanceof SmallDoorBlockEntity door) {
            door.setKeyName("");
            door.setChanged();
        }
        if (barrelPos != null && workshop.getBlockEntity(barrelPos) instanceof BarrelBlockEntity barrel) {
            barrel.setItem(0, new ItemStack(Items.APPLE));
            barrel.setChanged();
        }

        if (template != null) {
            data.templates.put(template.name(), template);
            data.setDirty();
        }
        String label = switch (kind) {
            case "car" -> "车厢骨架 " + len + "×7×9";
            case "straight" -> "直道窗景骨架 (open → open)";
            case "transition_in" -> "隧道入口过渡骨架 (open → bore)";
            case "transition_out" -> "隧道出口过渡骨架 (bore → open)";
            default -> "北侧站台骨架 (停车线 X=12)";
        };
        String summary = template != null
                ? "已生成" + label + "并自动登记为模板 " + template.name() + " @" + start.toShortString()
                : "已生成" + label + "并框选好范围 @" + start.toShortString() + "（未登记，可直接装修后保存）";
        return new Result(box, template, summary);
    }

    static BlockPos findEmptyOrigin(ServerLevel workshop, TrainData data, BlockPos around, int len, int h, int w) {
        int baseY = Math.clamp(around.getY() < 75 ? 80 : around.getY(), workshop.getMinBuildHeight() + 8, workshop.getMaxBuildHeight() - h - 8);
        int baseX = around.getX() + 4;
        int baseZ = around.getZ() + 4;
        for (int row = 0; row < 12; row++) {
            for (int col = 0; col < 6; col++) {
                BlockPos candidate = new BlockPos(baseX + col * (len + 8), baseY, baseZ + row * (w + 8));
                TrainBox box = new TrainBox(candidate, candidate.offset(len - 1, h - 1, w - 1));
                if (!workshop.isInWorldBounds(box.min()) || !workshop.isInWorldBounds(box.max())
                        || !workshop.getWorldBorder().isWithinBounds(box.min())
                        || !workshop.getWorldBorder().isWithinBounds(box.max())) {
                    continue;
                }
                if (overlapsAny(data, box)) continue;
                if (isAllAir(workshop, box)) return candidate;
            }
        }
        throw new IllegalStateException("附近未找到足够空地放置骨架，请飞往空旷处重试");
    }

    private static boolean overlapsAny(TrainData data, TrainBox box) {
        for (WorkshopFrame frame : data.frames.values()) {
            if (frame.interior().bounds().intersects(box.bounds())) return true;
        }
        for (TrainTemplate other : data.templates.values()) {
            if (!data.yard.reserved(other.name()) && box.bounds().intersects(other.box().bounds())) return true;
        }
        return false;
    }

    private static boolean isAllAir(ServerLevel level, TrainBox box) {
        for (BlockPos pos : box.positions()) {
            if (!level.isEmptyBlock(pos)) return false;
        }
        return true;
    }

    private static void put(Map<BlockPos, BlockState> blocks, BlockPos base, int x, int y, int z, Block block) {
        blocks.put(base.offset(x, y, z), block.defaultBlockState());
    }

    private static void buildCar(Map<BlockPos, BlockState> blocks, BlockPos base, int length) {
        for (int x = 0; x < length; x++) {
            for (int z = 0; z < 9; z++) {
                if (z >= 2 && z <= 6) put(blocks, base, x, 1, z, Blocks.POLISHED_DEEPSLATE);
                put(blocks, base, x, 2, z, z == 4 ? Blocks.STRIPPED_SPRUCE_LOG : Blocks.DARK_OAK_PLANKS);
                if (z == 4 && x % 5 == 2) {
                    blocks.put(base.offset(x, 6, z), ModBlocks.NEON_PILLAR.get().defaultBlockState()
                            .setValue(BlockStateProperties.LIT, true));
                } else {
                    put(blocks, base, x, 6, z, Blocks.DEEPSLATE_TILES);
                }
                if (z == 0 || z == 8) {
                    put(blocks, base, x, 3, z, Blocks.CYAN_TERRACOTTA);
                    put(blocks, base, x, 4, z, (x == 0 || x == length - 1 || x % 5 == 0) ? Blocks.CYAN_TERRACOTTA : Blocks.GLASS);
                    put(blocks, base, x, 5, z, Blocks.STRIPPED_DARK_OAK_LOG);
                }
                if ((x == 0 || x == length - 1) && z != 4) {
                    put(blocks, base, x, 3, z, Blocks.CYAN_TERRACOTTA);
                    put(blocks, base, x, 4, z, Blocks.GLASS);
                    put(blocks, base, x, 5, z, Blocks.CYAN_TERRACOTTA);
                }
            }
            if (x == 2 || x == 4 || x == length - 3 || x == length - 5) {
                for (int z : new int[]{1, 7}) {
                    blocks.put(base.offset(x, 0, z), ModBlocks.WHEEL.get().defaultBlockState()
                            .setValue(WheelBlock.FACING, z == 1 ? Direction.NORTH : Direction.SOUTH));
                }
            }
        }
        BlockState door = ModBlocks.NAVY_STEEL_DOOR.get().defaultBlockState().setValue(SmallDoorBlock.FACING, Direction.NORTH);
        blocks.put(base.offset(5, 3, 0), door);
        blocks.put(base.offset(5, 4, 0), door.setValue(SmallDoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    private static void buildStraight(Map<BlockPos, BlockState> blocks, BlockPos base, int length) {
        // Grass buried under the embankment decays between validation and publication.
        int center = 12;
        for (int x = 0; x < length; x++) {
            for (int z = 0; z < 25; z++) {
                int lateral = Math.abs(z - center);
                Block surface = lateral <= 4
                        ? (x % 2 == 0 ? Blocks.SPRUCE_PLANKS : Blocks.ANDESITE)
                        : Blocks.MOSS_BLOCK;
                put(blocks, base, x, 0, z, surface);
                if (lateral == 3) put(blocks, base, x, 1, z, Blocks.POLISHED_ANDESITE);
                if (lateral >= 7) put(blocks, base, x, 1, z, lateral >= 10 ? Blocks.STONE : Blocks.MOSS_BLOCK);
                if (lateral >= 10) put(blocks, base, x, 2, z, Blocks.MOSS_BLOCK);
            }
        }
        // Subtle corner posts outside clearance (|z-12|=6): yellow on +X entry, lime on -X exit.
        for (int z : new int[]{6, 18}) {
            put(blocks, base, length - 1, 1, z, Blocks.YELLOW_CONCRETE);
            put(blocks, base, 0, 1, z, Blocks.LIME_CONCRETE);
        }
    }

    private static void buildTransition(Map<BlockPos, BlockState> blocks, BlockPos base, int length, boolean openToBore) {
        int center = 12;
        buildStraight(blocks, base, length);
        for (int x = 0; x < length; x++) {
            boolean covered = openToBore ? x < length / 2 : x >= length / 2;
            if (!covered) continue;
            boolean portal = openToBore ? x == length / 2 - 1 : x == length / 2;
            for (int z = center - 6; z <= center + 6; z++) {
                int lateral = Math.abs(z - center);
                put(blocks, base, x, 11, z, portal ? Blocks.CHISELED_STONE_BRICKS : Blocks.DEEPSLATE_BRICKS);
                if (lateral == 6) {
                    for (int y = 1; y <= 10; y++) {
                        Block wall = (y == 7 && (portal || x % 8 == 0)) ? Blocks.OCHRE_FROGLIGHT
                                : portal ? Blocks.STONE_BRICKS
                                : y < 4 ? Blocks.DEEPSLATE_TILES : Blocks.STONE_BRICKS;
                        put(blocks, base, x, y, z, wall);
                    }
                }
            }
        }
    }

    private static void buildStation(Map<BlockPos, BlockState> blocks, BlockPos base, int length) {
        for (int x = 0; x < length; x++) {
            for (int z = 0; z < 6; z++) {
                Block floor = z == 5 ? (x == 12 ? Blocks.LIME_CONCRETE : Blocks.YELLOW_CONCRETE) : Blocks.SMOOTH_STONE;
                put(blocks, base, x, 0, z, floor);
                put(blocks, base, x, 5, z, z == 3 && x % 8 == 0 ? Blocks.SEA_LANTERN : Blocks.WAXED_CUT_COPPER);
            }
            if (x % 8 == 0) {
                for (int y = 1; y < 5; y++) put(blocks, base, x, y, 0, Blocks.POLISHED_ANDESITE);
            } else {
                blocks.put(base.offset(x, 1, 0), Blocks.SPRUCE_FENCE.defaultBlockState()
                        .setValue(BlockStateProperties.WEST, true)
                        .setValue(BlockStateProperties.EAST, x < length - 1));
            }
        }
        put(blocks, base, 17, 1, 2, Blocks.BARREL);
    }
}
