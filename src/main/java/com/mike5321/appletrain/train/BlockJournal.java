package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.blockentity.BeveragePlateBlockEntity;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.LinkedHashMap;
import java.util.Map;

/** Only writes to air are permitted. Never erase a bounding box or clear a whole dimension. */
final class BlockJournal {
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private final LinkedHashMap<BlockPos, BlockState> written = new LinkedHashMap<>();

    int size() { return written.size(); }
    void forEach(java.util.function.Consumer<BlockPos> action) { written.keySet().forEach(action); }
    boolean owns(BlockPos pos) { return written.containsKey(pos); }
    boolean matches(ServerLevel level, BlockPos pos) {
        BlockState expected = written.get(pos);
        return expected != null && sameBlock(expected, level.getBlockState(pos));
    }

    // Random ticks turn unwaxed copper into a different block ID. Only forward steps of the
    // same oxidation chain count, and a player replacement has already released ownership.
    static boolean sameBlock(BlockState expected, BlockState actual) {
        if (actual.is(expected.getBlock())) return true;
        if (!(expected.getBlock() instanceof WeatheringCopper) || !(actual.getBlock() instanceof WeatheringCopper)) return false;
        Block next = expected.getBlock();
        for (int step = 0; step < 3; step++) {
            next = WeatheringCopper.getNext(next).orElse(null);
            if (next == null) return false;
            if (actual.is(next)) return true;
        }
        return false;
    }
    /** Adopt only glass that our blueprint placed before Sable relocated it into this plot. */
    void window(ServerLevel level, BlockPos position) {
        var state = level.getBlockState(position);
        if (state.is(Blocks.GLASS)) written.put(position, state);
    }

    boolean release(BlockPos pos) { return written.remove(pos) != null; }

    TrainBox extent() {
        BoundingBox box = BoundingBox.encapsulatingPositions(written.keySet()).orElseThrow();
        return new TrainBox(new BlockPos(box.minX(), box.minY(), box.minZ()), new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
    }

    void write(ServerLevel level, BlockPos pos, BlockState state, CompoundTag data, int slot) {
        if (state.isAir()) return;
        if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null) {
            throw new IllegalArgumentException("目标被占用 " + pos.toShortString());
        }
        if (state.getBlock() instanceof TrainDoorBlock) state = state.setValue(BlockStateProperties.OPEN, false);
        pos = pos.immutable();
        written.put(pos, state);
        if (!level.setBlock(pos, state, FLAGS) || !level.getBlockState(pos).is(state.getBlock())) {
            throw new IllegalStateException("无法放置 " + state + " @" + pos.toShortString());
        }
        if (data == null) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) throw new IllegalStateException("缺少目标方块实体 " + pos.toShortString());
        be.loadWithComponents(data.copy(), level.registryAccess());
        if (be instanceof SmallDoorBlockEntity door && slot > 0) {
            if (state.getBlock() instanceof TrainDoorBlock) {
                door.setKeyName("");
                door.setOpen(false);
                door.setJammed(0);
            } else if (!door.getKeyName().isBlank()) {
                door.setKeyName(CarInstance.room(slot, door.getKeyName()));
            }
        }
        be.setChanged();
        level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
    }

    /** Open/closed, lit/unlit etc. are legitimate runtime changes. A foreign replacement is not ours. */
    void verify(ServerLevel level, boolean allowMissing) {
        for (var entry : written.entrySet()) {
            BlockState actual = level.getBlockState(entry.getKey());
            if (allowMissing && actual.isAir()) continue;
            if (!sameBlock(entry.getValue(), actual)) {
                throw new IllegalStateException("归属不明，保留现场 @" + entry.getKey().toShortString()
                        + " 预期 " + entry.getValue().getBlock() + " 实际 " + actual.getBlock());
            }
        }
    }

    /** Process in reverse placement order. Keep the entry until the block is actually gone. */
    boolean remove(ServerLevel level, int limit) {
        TemplateTick.Removal removed = new TemplateTick.Removal();
        try {
            while (!written.isEmpty() && limit-- > 0) {
                Map.Entry<BlockPos, BlockState> entry = written.lastEntry();
                BlockPos pos = entry.getKey();
                BlockState actual = level.getBlockState(pos);
                if (!actual.isAir()) {
                    if (!sameBlock(entry.getValue(), actual)) throw new IllegalStateException("回收中断，方块已替换 @" + pos.toShortString());
                    BlockEntity be = level.getBlockEntity(pos);
                    Clearable.tryClear(be);
                    if (be instanceof BeveragePlateBlockEntity plate) plate.getStoredItems().clear();
                    if (be != null) level.removeBlockEntity(pos);
                    if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS)) {
                        throw new IllegalStateException("回收失败 @" + pos.toShortString());
                    }
                }
                removed.record(level, pos, actual.isAir() ? entry.getValue() : actual);
                written.pollLastEntry();
            }
        } finally {
            removed.finish();
        }
        return written.isEmpty();
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLongArray("Positions", written.keySet().stream().mapToLong(BlockPos::asLong).toArray());
        TemplateSnapshot.saveStates(tag, written.values().toArray(BlockState[]::new));
        return tag;
    }

    static BlockJournal load(CompoundTag tag) {
        BlockJournal result = new BlockJournal();
        long[] positions = tag.getLongArray("Positions");
        BlockState[] states = TemplateSnapshot.loadStates(tag);
        if (positions.length != states.length) throw new IllegalArgumentException("回收记录损坏");
        for (int i = 0; i < positions.length; i++) result.written.put(BlockPos.of(positions[i]), states[i]);
        return result;
    }
}
