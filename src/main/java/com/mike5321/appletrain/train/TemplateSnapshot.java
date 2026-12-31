package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.registry.ModBlocks;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read once per distinct template, not per slot. X runs fastest, then Y, then Z. */
final class TemplateSnapshot implements BlockGetter {
    final TrainTemplate template;
    final BlockState[] states;
    final Map<Integer, CompoundTag> entities;
    final Map<Integer, Direction> heaters = new HashMap<>();
    final int baseline;
    final long version;
    List<TemplateTick> ticks = List.of();
    // Discovered ports belong to the assembled car, never to the editable workshop metadata.
    final List<TrainTemplate.Marker> carMarkers = new ArrayList<>();
    final Set<String> locks = new LinkedHashSet<>();
    final Map<Direction, Set<BlockPos>> endWindows = new HashMap<>();
    private final TrainBox box;

    private TemplateSnapshot(TrainTemplate template, BlockState[] states, Map<Integer, CompoundTag> entities,
                             int baseline, long version) {
        this.template = template;
        carMarkers.addAll(template.markers());
        this.box = template.box();
        this.states = states;
        this.entities = entities;
        this.baseline = baseline;
        this.version = version;
    }

    /** Bound main-thread chunk access even when a single author selection is very large. */
    static final class Capture {
        private final ServerLevel workshop;
        private final TrainTemplate template;
        private final BlockState[] states;
        private final Iterator<BlockPos> positions;
        private final Map<Integer, CompoundTag> entities = new HashMap<>();
        private final Set<Block> special = new LinkedHashSet<>();
        private int next;
        private int bottom = Integer.MAX_VALUE;
        private long version;

        Capture(ServerLevel workshop, TrainTemplate template) {
            if (!template.isCar() && !template.scenery().station()) {
                throw new IllegalArgumentException("只允许读取车厢和实体站台");
            }
            this.workshop = workshop;
            this.template = template;
            TrainBox box = template.box();
            box.checkWorld(workshop, template.name());
            states = new BlockState[(int) box.volume()];
            positions = box.positions().iterator();
            version = template.revision();
        }

        int read(ServerLevel workshop, int budget, List<String> warnings) {
            int start = next;
            while (next - start < budget && positions.hasNext()) {
                BlockPos pos = positions.next();
                BlockState state = workshop.getBlockState(pos);
                int index = next++;
                states[index] = state;
                version = 31 * version + Block.getId(state);
                if (state.isAir()) continue;
                bottom = Math.min(bottom, pos.getY() - template.box().min().getY());
                if (!template.isCar() && (state.getRenderShape() != RenderShape.MODEL || !state.getFluidState().isEmpty())
                        && special.add(state.getBlock()) && special.size() <= 8) {
                    warnings.add(template.name() + " " + pos.toShortString() + " 仅显示静态模型，跳过特殊渲染或流体 " + state.getBlock());
                }
                if (state.hasBlockEntity()) {
                    BlockEntity be = workshop.getBlockEntity(pos);
                    // Multi-blocks such as our door deliberately have a BE only on the lower half.
                    if (be != null) entities.put(index, be.saveWithoutMetadata(workshop.registryAccess()));
                }
            }
            return next - start;
        }

        boolean done() { return next == states.length; }

        TemplateSnapshot finish() {
            if (!done()) throw new IllegalStateException("模板尚未读完 " + template.name());
            if (bottom == Integer.MAX_VALUE) throw new IllegalArgumentException(template.name() + " 全为空气 " + template.box());
            int base = template.anchor() != null ? template.anchor().getY() : bottom;
            // The public visual version depends only on metadata revision and visible block states.
            TemplateSnapshot result = new TemplateSnapshot(template, states, entities, base, version);
            if (template.isCar()) {
                TrainBox box = template.box();
                workshop.getData(ModAttachments.HEAT_SOURCES)
                        .copyEmbedded(workshop, box.blocks(), BlockPos.ZERO.subtract(box.min()))
                        .forEach((local, source) -> result.heaters.put(result.index(local), source.face()));
            }
            result.validate();
            result.ticks = TemplateTick.capture(workshop, result);
            return result;
        }
    }

    static TemplateSnapshot read(ServerLevel workshop, TrainTemplate template, List<String> warnings) {
        Capture capture = new Capture(workshop, template);
        capture.read(workshop, Integer.MAX_VALUE, warnings);
        return capture.finish();
    }

    /** Server-built models use local coordinates and contain no inventories or scheduled ticks. */
    static TemplateSnapshot generated(TrainTemplate template, Map<BlockPos, BlockState> blocks) {
        var states = new BlockState[(int) template.box().volume()];
        int index = 0;
        long version = template.revision();
        for (BlockPos pos : template.box().positions()) {
            var state = blocks.getOrDefault(template.box().local(pos), Blocks.AIR.defaultBlockState());
            states[index++] = state;
            version = 31 * version + Block.getId(state);
        }
        int baseline = template.anchor() == null ? 0 : template.anchor().getY();
        var result = new TemplateSnapshot(template, states, Map.of(), baseline, version);
        result.validate();
        return result;
    }

    /** Freeze a player's checked palette. Never publish user-supplied BE contents or scheduled ticks. */
    TemplateSnapshot certified(TrainTemplate publicTemplate) {
        if (!template.box().equals(publicTemplate.box())) throw new IllegalArgumentException("副本尺寸不符");
        var clean = new HashMap<Integer, CompoundTag>();
        entities.keySet().forEach(i -> clean.put(i, new CompoundTag()));
        long fingerprint = publicTemplate.revision();
        for (BlockState state : states) fingerprint = 31 * fingerprint + Block.getId(state);
        var frozen = new TemplateSnapshot(publicTemplate, states.clone(), clean, baseline, fingerprint);
        frozen.heaters.putAll(heaters);
        frozen.validate();
        return frozen;
    }

    private void validate() {
        if (template.anchor() != null && getBlockState(template.anchor()).isAir()) {
            throw error("基准越界或已被拆除", template.anchor());
        }
        for (TrainTemplate.Marker marker : template.markers()) {
            if (!box.contains(box.world(marker.pos()))) throw error("标记越界 " + marker.name(), marker.pos());
            if (marker.purpose() == TrainTemplate.Purpose.END_WINDOW) checkEndWindow(marker);
            if (marker.purpose() == TrainTemplate.Purpose.ROOM
                    && (!(getBlockState(marker.pos()).getBlock() instanceof SmallDoorBlock)
                    || getBlockState(marker.pos()).getBlock() instanceof TrainDoorBlock
                    || getBlockState(marker.pos()).getValue(SmallDoorBlock.HALF) != DoubleBlockHalf.LOWER)) {
                throw error("房门标记必须位于室内门下半部 " + marker.name(), marker.pos());
            }
            if (marker.purpose() == TrainTemplate.Purpose.DEVICE && getBlockState(marker.pos()).isAir()) {
                throw error("设备方块不存在 " + marker.name(), marker.pos());
            }
        }
        for (TrainTemplate.Spawn spawn : template.spawns()) {
            if (!safe(spawn.feet())) throw error("出生点无支撑或站立空间不足", spawn.feet());
        }
        if (template.isCar()) checkDoors();
    }

    /** The author marks the floor under an aperture. Only unpaired outer ends receive glass. */
    private void checkEndWindow(TrainTemplate.Marker marker) {
        int edge = marker.facing() == Direction.WEST ? 0 : box.length() - 1;
        if (!template.isCar() || box.length() < 2 || marker.pos().getX() != edge) {
            throw error("端窗必须位于车厢对应端面的地板", marker.pos());
        }
        Set<BlockPos> panes = endWindows.computeIfAbsent(marker.facing(), ignored -> new LinkedHashSet<>());
        for (int z = 0; z < marker.width(); z++) {
            BlockPos floor = marker.pos().south(z);
            if (!getBlockState(floor).isFaceSturdy(this, floor, Direction.UP)) throw error("端窗缺少支撑", floor);
            for (int y = 1; y <= marker.height(); y++) {
                BlockPos p = floor.above(y);
                if (!box.contains(box.world(p)) || !getBlockState(p).isAir()) throw error("端窗越界或受阻", p);
                if (!panes.add(p)) throw error("端窗重叠", p);
            }
        }
        for (TrainTemplate.Spawn spawn : template.spawns()) {
            if (panes.contains(spawn.feet()) || panes.contains(spawn.feet().above())) throw error("端窗阻挡出生点", spawn.feet());
        }
    }

    private void checkDoors() {
        for (int i = 0; i < states.length; i++) {
            BlockState state = states[i];
            if (!(state.getBlock() instanceof SmallDoorBlock)) continue;
            BlockPos pos = local(i);
            DoubleBlockHalf half = state.getValue(SmallDoorBlock.HALF);
            BlockState other = getBlockState(pos.relative(half.getDirectionToOther()));
            if (!other.is(state.getBlock()) || other.getValue(SmallDoorBlock.HALF) == half
                    || state.getValue(SmallDoorBlock.FACING) != other.getValue(SmallDoorBlock.FACING)) {
                throw error("门被选框截断或上下不符", pos);
            }
            if (half != DoubleBlockHalf.LOWER) continue;
            CompoundTag door = entities.get(i);
            if (door == null) throw error("缺少门方块实体", pos);
            if (state.getBlock() instanceof TrainDoorBlock) {
                Direction face = state.getValue(SmallDoorBlock.FACING);
                if (face.getAxis() == Direction.Axis.Z && !box.contains(box.world(pos.relative(face)))
                        && getBlockState(pos.below()).is(ModBlocks.DOCKING_BLOCK.get())
                        && carMarkers.stream().noneMatch(m -> m.purpose() == TrainTemplate.Purpose.SIDE && m.pos().equals(pos))) {
                    String name = "dock_" + i;
                    if (carMarkers.stream().anyMatch(m -> m.name().equals(name))) throw error("对接点名称重复 " + name, pos);
                    carMarkers.add(new TrainTemplate.Marker(name, TrainTemplate.Purpose.SIDE, pos, face, 1, 2, SideRun.GAP));
                }
                if (door.getBoolean("blasted")) throw error("外门已损坏", pos);
            } else if (!door.getString("keyName").isBlank()) {
                locks.add(door.getString("keyName"));
            }
        }
    }

    /** Keep the construction target separate from the translated message and the order of the catalogue. */
    static final class Fault extends IllegalArgumentException {
        final TrainTemplate source;
        final BlockPos position;

        Fault(TrainTemplate source, BlockPos position, String message) {
            super(message);
            this.source = source;
            this.position = position.immutable();
        }
    }

    Fault error(String problem, BlockPos local) {
        BlockPos pos = box.world(local);
        return new Fault(template, pos, template.name() + " " + problem + " @" + pos.toShortString());
    }

    BlockPos openingFloor(boolean rear, BlockPos offset) {
        return box.min().offset(rear ? box.length() - 1 : 0, baseline + offset.getY() - 1,
                box.width() / 2 + offset.getZ());
    }

    boolean safe(BlockPos feet) {
        return box.contains(box.world(feet.below())) && box.contains(box.world(feet.above()))
                && safe(this, feet);
    }

    static boolean safe(BlockGetter world, BlockPos feet) {
        BlockState floor = world.getBlockState(feet.below());
        return floor.isFaceSturdy(world, feet.below(), Direction.UP)
                && clear(world, feet) && clear(world, feet.above());
    }

    private static boolean clear(BlockGetter world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.getFluidState().isEmpty() && state.getCollisionShape(world, pos).isEmpty();
    }

    /** End openings as offsets from the common floor/track center, so widths and anchors can differ. */
    Set<BlockPos> openings(boolean rear) {
        Set<BlockPos> points = new LinkedHashSet<>();
        int x = rear ? box.length() - 1 : 0;
        for (int z = 0; z < box.width(); z++) {
            for (int y = 1; y < box.height() - 1; y++) {
                if (safe(new BlockPos(x, y, z))) points.add(new BlockPos(0, y - baseline, z - box.width() / 2));
            }
        }
        return points;
    }

    BlockPos local(int index) {
        return new BlockPos(index % box.length(), index / box.length() % box.height(), index / box.length() / box.height());
    }

    int index(BlockPos local) {
        return (local.getZ() * box.height() + local.getY()) * box.length() + local.getX();
    }

    @Override public BlockState getBlockState(BlockPos local) {
        return box.contains(box.world(local)) ? states[index(local)] : Blocks.AIR.defaultBlockState();
    }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
    @Override public int getHeight() { return box.height(); }
    @Override public int getMinBuildHeight() { return 0; }

    /** A registry-name palette on disk survives registry renumbering. Never send this tag to passengers. */
    static void saveStates(CompoundTag tag, BlockState[] states) {
        Map<BlockState, Integer> palette = new LinkedHashMap<>();
        int[] data = new int[states.length];
        for (int i = 0; i < states.length; i++) data[i] = palette.computeIfAbsent(states[i], s -> palette.size());
        tag.put("Palette", TrainTags.write(palette.keySet(), state -> BlockState.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow()));
        tag.putIntArray("States", data);
    }

    static BlockState[] loadStates(CompoundTag tag) {
        List<BlockState> palette = TrainTags.read(tag, "Palette", t -> BlockState.CODEC.parse(NbtOps.INSTANCE, t).getOrThrow());
        return Arrays.stream(tag.getIntArray("States")).mapToObj(palette::get).toArray(BlockState[]::new);
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.put("Template", template.save());
        tag.putLong("Version", version);
        tag.putInt("Base", baseline);
        saveStates(tag, states);
        if (!ticks.isEmpty()) tag.put("Ticks", TrainTags.write(ticks, TemplateTick::save));
        if (!heaters.isEmpty()) tag.put("Heaters", TrainTags.write(heaters.entrySet(), e -> {
            CompoundTag entry = new CompoundTag();
            entry.putInt("Index", e.getKey());
            entry.putString("Face", e.getValue().getName());
            return entry;
        }));
        tag.put("Entities", TrainTags.write(entities.entrySet(), e -> {
            CompoundTag entry = new CompoundTag();
            entry.putInt("Index", e.getKey());
            entry.put("Data", e.getValue());
            return entry;
        }));
        return tag;
    }

    static TemplateSnapshot load(CompoundTag tag) {
        Map<Integer, CompoundTag> entities = new HashMap<>();
        for (CompoundTag e : TrainTags.read(tag, "Entities", t -> t)) entities.put(e.getInt("Index"), e.getCompound("Data"));
        TrainTemplate template = TrainTemplate.load(tag.getCompound("Template"));
        BlockState[] states = loadStates(tag);
        if (states.length != template.box().volume()) throw new IllegalArgumentException("损坏的模板 " + template.name());
        TemplateSnapshot result = new TemplateSnapshot(template, states, entities, tag.getInt("Base"), tag.getLong("Version"));
        result.ticks = TrainTags.read(tag, "Ticks", t -> TemplateTick.load(t, states));
        for (CompoundTag entry : TrainTags.read(tag, "Heaters", t -> t)) {
            Direction face = Direction.byName(entry.getString("Face"));
            int index = entry.getInt("Index");
            if (face != null && index >= 0 && index < states.length) result.heaters.put(index, face);
        }
        return result;
    }
}
