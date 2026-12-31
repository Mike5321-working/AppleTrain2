package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.WheelBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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
     * @param kind     "car" or "npc"
     * @param name     template ID (required when register == true)
     * @param length   car length 12..32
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
        boolean npc = "npc".equals(kind);
        if (!npc && !"car".equals(kind)) throw new IllegalArgumentException("仅支持车厢骨架");
        if (length < 12 || length > 32) throw new IllegalArgumentException("车厢骨架长度应为 12–32 格");
        int len = length, h = 7, w = 9;
        BlockPos start = findEmptyOrigin(workshop, data, around, len, h, w);
        TrainBox box = new TrainBox(start, start.offset(len - 1, h - 1, w - 1));
        box.checkWorld(workshop, kind);
        box.checkSize();

        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        TrainTemplate template = null;
        buildCar(blocks, start, len);
        Direction facing = npc ? Direction.SOUTH : Direction.NORTH;
        BlockPos localDoor = new BlockPos(5, 3, npc ? 8 : 0);
        BlockPos doorPos = box.world(localDoor);
        BlockState doorState = ModBlocks.NAVY_STEEL_DOOR.get().defaultBlockState().setValue(SmallDoorBlock.FACING, facing);
        blocks.put(doorPos.below(), ModBlocks.DOCKING_BLOCK.get().defaultBlockState());
        blocks.put(doorPos, doorState);
        blocks.put(doorPos.above(), doorState.setValue(SmallDoorBlock.HALF, DoubleBlockHalf.UPPER));
        if (register) {
            template = new TrainTemplate(name, 1, box, new BlockPos(1, 2, 4),
                    List.of(new TrainTemplate.Spawn(new BlockPos(3, 3, 4), -90),
                            new TrainTemplate.Spawn(new BlockPos(len - 4, 3, 4), 90)),
                    List.of(
                            new TrainTemplate.Marker(npc ? "left" : "right", TrainTemplate.Purpose.SIDE, localDoor, facing, 1, 2, 3),
                            new TrainTemplate.Marker("front_glass", TrainTemplate.Purpose.END_WINDOW, new BlockPos(0, 2, 4), Direction.WEST, 1, 3, 0),
                            new TrainTemplate.Marker("rear_glass", TrainTemplate.Purpose.END_WINDOW, new BlockPos(len - 1, 2, 4), Direction.EAST, 1, 3, 0),
                            new TrainTemplate.Marker("lamp", TrainTemplate.Purpose.DEVICE, new BlockPos(2, 6, 4), Direction.DOWN, 1, 1, 0)
                    ), null);
        }


        blocks.forEach((pos, state) -> workshop.setBlock(pos, state, BlockJournal.FLAGS));
        if (workshop.getBlockEntity(doorPos) instanceof SmallDoorBlockEntity door) {
            door.setKeyName("");
            door.setChanged();
        }
        if (template != null) {
            data.templates.put(template.name(), template);
            data.setDirty();
        }
        String label = (npc ? "NPC 接驳车厢 " : "主车车厢 ") + len + "×7×9";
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
    }
}
