package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.WheelBlock;
import com.mike5321.appletrain.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.List;

import static com.mike5321.appletrain.train.TrainTemplate.Purpose;

/** A personal work bay. Only geometry and markers are editable. The palette is enforced again on capture. */
final class YardCar {
    static final int SLOTS = 3;
    static final int MAX_LENGTH = 24;
    static final int MIN_LENGTH = 12;
    static final BlockPos DOOR = new BlockPos(5, 3, 0);
    static final BlockPos LAMP = new BlockPos(2, 6, 4);
    final int slot;
    final TrainBox envelope;
    TrainTemplate draft;
    int lastEdition;

    enum Material {
        GLASS("玻璃", Blocks.GLASS), AQUA("青玻璃", Blocks.CYAN_STAINED_GLASS),
        AMBER("琥珀窗", Blocks.ORANGE_STAINED_GLASS), OAK("深橡木", Blocks.DARK_OAK_PLANKS),
        SPRUCE("云杉", Blocks.SPRUCE_PLANKS), BIRCH("白桦", Blocks.BIRCH_PLANKS),
        BLUE("深蓝", Blocks.BLUE_TERRACOTTA), TEAL("松绿", Blocks.CYAN_CONCRETE),
        IVORY("象牙白", Blocks.SMOOTH_QUARTZ), RED("砖红", Blocks.RED_TERRACOTTA),
        BRASS("铜板", Blocks.WAXED_CUT_COPPER), STONE("底架", Blocks.POLISHED_DEEPSLATE),
        ROOF("顶瓦", Blocks.DEEPSLATE_TILES), LIGHT("顶灯", ModBlocks.NEON_PILLAR.get()),
        WHEEL("车轮", ModBlocks.WHEEL.get()), GATE("外门", ModBlocks.NAVY_STEEL_DOOR.get());

        final String label;
        final Block block;
        Material(String label, Block block) { this.label = label; this.block = block; }

        BlockState state(BlockPos local) {
            var s = block.defaultBlockState();
            return switch (this) {
                case LIGHT -> s.setValue(BlockStateProperties.LIT, true);
                case GATE -> s.setValue(SmallDoorBlock.FACING, Direction.NORTH);
                case WHEEL -> s.setValue(WheelBlock.FACING, local.getZ() == 1 ? Direction.NORTH : Direction.SOUTH);
                default -> s;
            };
        }
    }

    static BlockPos base(int number, int slot) {
        if (number < 1 || number > 1024 || slot < 1 || slot > SLOTS) throw new IllegalArgumentException("无效工位");
        return new BlockPos((number - 1) % 32 * 2048, 80, (number - 1) / 32 * 2048 + (slot - 1) * 64);
    }

    YardCar(int number, int slot, int length) {
        this.slot = slot;
        var origin = base(number, slot);
        envelope = new TrainBox(origin, origin.offset(MAX_LENGTH - 1, 6, 8));
        if (length < MIN_LENGTH || length > MAX_LENGTH) throw new IllegalArgumentException("车长应为 12–24 格");
        var box = new TrainBox(origin, origin.offset(length - 1, 6, 8));
        draft = new TrainTemplate("sketch_" + number + "_" + slot, 1, box, new BlockPos(1, 2, 4),
                List.of(new TrainTemplate.Spawn(new BlockPos(3, 3, 4), -90)), ports(length), null);
    }

    private static List<TrainTemplate.Marker> ports(int length) {
        return List.of(new TrainTemplate.Marker("right", Purpose.SIDE, DOOR, Direction.NORTH, 1, 2, 3),
                new TrainTemplate.Marker("front_glass", Purpose.END_WINDOW, new BlockPos(0, 2, 4), Direction.WEST, 1, 3, 0),
                new TrainTemplate.Marker("rear_glass", Purpose.END_WINDOW, new BlockPos(length - 1, 2, 4), Direction.EAST, 1, 3, 0),
                new TrainTemplate.Marker("lamp", Purpose.DEVICE, LAMP, Direction.DOWN, 1, 1, 0));
    }

    CompoundTag save() {
        var t = new CompoundTag();
        t.putInt("Slot", slot);
        t.putInt("Last", lastEdition);
        t.put("Draft", draft.save());
        return t;
    }

    static YardCar load(int number, CompoundTag t) {
        var draft = TrainTemplate.load(t.getCompound("Draft"));
        var car = new YardCar(number, t.getInt("Slot"), draft.box().length());
        car.checkBounds(draft.box());
        if (!draft.name().equals(car.draft.name()) || !draft.isCar()) throw new IllegalArgumentException("工位与作品不符");
        car.draft = draft;
        car.lastEdition = t.getInt("Last");
        return car;
    }

    private void checkBounds(TrainBox box) {
        if (!box.min().equals(envelope.min()) || !envelope.contains(box.max()) || box.length() < MIN_LENGTH
                || box.width() != 9 || box.height() != 7) {
            throw new IllegalArgumentException("从工位原点 " + envelope.min().toShortString() + " 选起，长 12–24，高 7，宽 9");
        }
    }

    void select(Workshop.Selection selection) {
        TrainBox box = selection.box();
        checkBounds(box);
        draft = new TrainTemplate(draft.name(), draft.revision() + 1, box, draft.anchor(), draft.spawns(), ports(box.length()), null);
    }

    void point(ServerLevel level, BlockPos pos, Workshop.ToolMode mode, float yaw) {
        if (!draft.box().contains(pos) || level.isEmptyBlock(pos)) throw new IllegalArgumentException("请点选框内的地板");
        BlockPos floor = draft.box().local(pos);
        if (floor.getY() != 2) throw new IllegalArgumentException("地板高度为本地 Y=2");
        if (mode == Workshop.ToolMode.ANCHOR) {
            draft = draft.edit(floor, draft.spawns(), draft.markers());
        } else if (mode == Workshop.ToolMode.SPAWN) {
            if (!TemplateSnapshot.safe(level, pos.above())) throw new IllegalArgumentException("出生点需要两格净空");
            draft = draft.edit(draft.anchor(), List.of(new TrainTemplate.Spawn(floor.above(), yaw)), draft.markers());
        } else throw new IllegalArgumentException("请先选择标记类型");
    }

    /** Only seed an unused bay. Once created, the original is never reset by a review or rollback. */
    void construct(ServerLevel level, boolean shell) {
        var base = envelope.min();
        var pad = new TrainBox(base.offset(-4, -1, -8), envelope.max().offset(4, -7, 5));
        pad.checkWorld(level, "工位");
        envelope.checkWorld(level, "工位");
        for (var p : envelope.positions()) {
            if (!level.isEmptyBlock(p)) throw new IllegalStateException("新工位被占用 @" + p.toShortString());
        }
        for (var p : pad.positions()) {
            if (level.isEmptyBlock(p)) level.setBlock(p, Blocks.SMOOTH_STONE.defaultBlockState(), BlockJournal.FLAGS);
        }
        for (var p : draft.box().positions()) {
            BlockPos local = draft.box().local(p);
            var state = starter(local, shell);
            if (!state.isAir()) level.setBlock(p, state, BlockJournal.FLAGS);
        }
    }

    private BlockState starter(BlockPos p, boolean shell) {
        int x = p.getX(), z = p.getZ(), y = p.getY(), last = draft.box().length() - 1;
        if (wheel(p, last)) return Material.WHEEL.state(p);
        if (y == 1 && z >= 1 && z <= 7) return Material.STONE.state(p);
        if (y == 2) return (z == 4 ? Material.BIRCH : Material.SPRUCE).state(p);
        if (p.equals(DOOR)) return Material.GATE.state(p);
        if (p.equals(DOOR.above())) return top();
        if (y == 6 && z == 4 && x % 5 == 2) return Material.LIGHT.state(p);
        if (shell && y >= 3) {
            if (y == 6) return (z == 2 || z == 6 ? Material.AQUA : Material.ROOF).state(p);
            if ((x == 0 || x == last) && z != 4) return (y == 4 ? Material.GLASS : Material.TEAL).state(p);
            if (z == 0 || z == 8) {
                if (y == 3) return Material.TEAL.state(p);
                if (x % 4 == 0 || x == last - 1) return Material.IVORY.state(p);
                return Material.GLASS.state(p);
            }
            if (y == 3 && (z == 1 || z == 7) && x % 4 == 2 && x < last - 1) return Material.BLUE.state(p);
            if (y == 3 && (z == 1 || z == 7) && x % 4 == 3 && x < last - 1) return Material.BRASS.state(p);
        }
        return Blocks.AIR.defaultBlockState();
    }

    private static BlockState top() {
        return Material.GATE.state(DOOR).setValue(SmallDoorBlock.HALF, DoubleBlockHalf.UPPER);
    }

    private static boolean wheel(BlockPos p, int last) {
        return p.getY() == 0 && (p.getZ() == 1 || p.getZ() == 7) && (p.getX() == 2 || p.getX() == last - 2);
    }

    void change(ServerLevel level, BlockPos pos, Material material, boolean remove, boolean replace) {
        if (!envelope.contains(pos)) throw new IllegalArgumentException("工位外不能建造 @" + pos.toShortString());
        var local = envelope.local(pos);
        BlockState old = level.getBlockState(pos);
        if (old.is(Material.GATE.block)) {
            if (!remove) throw new IllegalArgumentException("请先拆下整扇门");
            BlockPos bottom = old.getValue(SmallDoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos : pos.below();
            if (envelope.contains(bottom) && envelope.contains(bottom.above()) && envelope.local(bottom).equals(DOOR)) {
                for (var p : List.of(bottom.above(), bottom)) {
                    if (level.getBlockState(p).is(Material.GATE.block)) level.setBlock(p, Blocks.AIR.defaultBlockState(), BlockJournal.FLAGS);
                }
                return;
            }
        }
        if (!remove) {
            if (!replace && !old.isAir()) throw new IllegalArgumentException("目标已占用，潜行右键可替换");
            restrict(local, material);
            var end = material == Material.GATE ? pos.above() : pos;
            if (!level.getEntities((net.minecraft.world.entity.Entity) null, new TrainBox(pos, end).bounds()).isEmpty()) {
                throw new IllegalArgumentException("请离开落块位置");
            }
            if (material == Material.GATE && (!level.isEmptyBlock(end) || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP))) {
                throw new IllegalArgumentException("外门需要支撑与两格净空");
            }
        }
        level.setBlock(pos, remove ? Blocks.AIR.defaultBlockState() : material.state(local), BlockJournal.FLAGS);
        if (!remove && material == Material.GATE) level.setBlock(pos.above(), top(), BlockJournal.FLAGS);
    }

    private static void restrict(BlockPos p, Material material) {
        if (material == Material.WHEEL && (p.getY() != 0 || p.getZ() != 1 && p.getZ() != 7)) {
            throw new IllegalArgumentException("车轮须在 Y=0 的 Z=1 或 7");
        }
        if (material == Material.GATE && !p.equals(DOOR)) throw new IllegalArgumentException("外门下半部应为 (5, 3, 0)");
        if (material == Material.LIGHT && (p.getY() != 6 || p.getZ() != 4)) throw new IllegalArgumentException("灯带应为 Y=6，Z=4");
    }

    static final class Fault extends IllegalArgumentException {
        final BlockPos position;
        Fault(String reason, BlockPos position) {
            super(reason + " @" + position.toShortString());
            this.position = position.immutable();
        }
    }

    private void require(BlockPos local, boolean condition, String message) {
        if (!condition) throw new Fault(message, draft.box().world(local));
    }

    TemplateSnapshot check(ServerLevel level, String id, int edition) {
        checkBounds(draft.box());
        var box = draft.box();
        int last = box.length() - 1;
        for (var pos : envelope.positions()) {
            var state = level.getBlockState(pos);
            if (state.isAir()) continue;
            if (!box.contains(pos)) throw new Fault("装饰超出选框", pos);
            var local = box.local(pos);
            if (local.equals(DOOR.above()) && state == top()) continue;
            Material match = null;
            for (var m : Material.values()) if (state.is(m.block)) { match = m; break; }
            if (match == null) throw new Fault("不允许的方块 " + state.getBlock(), pos);
            try { restrict(local, match); } catch (IllegalArgumentException e) { throw new Fault(e.getMessage(), pos); }
            // Neon pillars can switch with the world's power state. No other state is user configurable.
            if (match == Material.LIGHT) state = state.setValue(BlockStateProperties.LIT, true);
            if (state != match.state(local)) throw new Fault("方块状态或方向不符", pos);
        }
        if (draft.anchor() == null || !box.contains(box.world(draft.anchor())) || draft.anchor().getY() != 2
                || level.isEmptyBlock(box.world(draft.anchor()))) throw new Fault("请重新标记地板基准", box.min().above(2));
        if (draft.spawns().size() != 1) throw new Fault("请标记出生点", box.min().above(2));
        for (int x = 0; x <= last; x++) {
            var feet = new BlockPos(x, 3, 4);
            clear(level, feet, "中央通道不通");
            if (x == 0 || x == last) {
                require(feet.above(2), level.isEmptyBlock(box.world(feet.above(2))), "端面通道第三格被挡");
            }
        }
        require(DOOR, level.getBlockState(box.world(DOOR)).is(Material.GATE.block)
                && level.getBlockState(box.world(DOOR.above())) == top() && !level.isEmptyBlock(box.world(DOOR.below())),
                "外门缺失或门洞被堵");
        for (int z = 1; z < 4; z++) clear(level, DOOR.south(z), "侧门通道不通");
        var spawn = draft.spawns().getFirst().feet();
        require(spawn, box.contains(box.world(spawn)) && spawn.getY() == 3 && spawn.getX() > 0 && spawn.getX() < last,
                "出生点须在车内地板上");
        for (int z = Math.min(4, spawn.getZ()); z <= Math.max(4, spawn.getZ()); z++) {
            clear(level, new BlockPos(spawn.getX(), 3, z), "出生点至走廊不通");
        }
        require(LAMP, level.getBlockState(box.world(LAMP)).is(Material.LIGHT.block), "缺少顶灯设备");
        for (var pos : box.positions()) {
            var p = box.local(pos);
            if (wheel(p, last)) require(p, level.getBlockState(pos).is(Material.WHEEL.block), "缺少车轮");
            if (p.getY() == 2 || p.getY() == 6) require(p, !level.isEmptyBlock(pos), "地板或车顶有缺口");
            if (p.getY() >= 3 && p.getY() <= 4 && (p.getZ() == 0 || p.getZ() == 8
                    || (p.getX() == 0 || p.getX() == last) && p.getZ() != 4)) {
                require(p, !level.isEmptyBlock(pos), "外壁有缺口");
            }
        }
        var definition = new TrainTemplate(id, edition, box, draft.anchor(), draft.spawns(), ports(box.length()), null);
        return TemplateSnapshot.read(level, definition, new ArrayList<>()).certified(definition);
    }

    private void clear(ServerLevel level, BlockPos feet, String problem) {
        var p = draft.box().world(feet);
        if (!TemplateSnapshot.safe(level, p)) {
            throw new Fault(problem + "，需要地板和两格净空", level.isEmptyBlock(p.below()) ? p.below() : level.isEmptyBlock(p) ? p.above() : p);
        }
    }
}
