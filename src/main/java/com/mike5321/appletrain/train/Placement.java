package com.mike5321.appletrain.train;

import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.List;

/** Three ordered passes and a per-tick write budget, shared by cars, platforms and the sample buildings. */
final class Placement {
    static final int BUDGET = 1024;
    private record Entry(BlockPos pos, BlockState state, CompoundTag data, int slot, Direction heater) {}
    private final List<List<Entry>> passes = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    private final java.util.Set<BlockPos> skipped = new java.util.HashSet<>();
    private int pass;
    private int index;

    void add(TemplateSnapshot snapshot, TrainBox destination, int slot) {
        for (int i = 0; i < snapshot.states.length; i++) {
            BlockState state = snapshot.states[i];
            if (state.isAir()) continue;
            BlockPos local = snapshot.local(i);
            int phase = snapshot.entities.containsKey(i) ? 1 : state.isCollisionShapeFullBlock(snapshot, local) ? 0 : 2;
            passes.get(phase).add(new Entry(destination.world(local), state, snapshot.entities.get(i), slot, snapshot.heaters.get(i)));
        }
    }

    void add(BlockPos pos, BlockState state, CompoundTag data) {
        int phase = data != null ? 1 : state.hasBlockEntity() ? 2 : 0;
        passes.get(phase).add(new Entry(pos, state, data, 0, null));
    }

    /** Measure the queued non-air copy before the first write, including sealed end windows. */
    TrainBox occupiedBounds() {
        BoundingBox bounds = BoundingBox.encapsulatingPositions(() -> passes.stream()
                .flatMap(List::stream).filter(e -> !e.state.isAir() && !skipped.contains(e.pos))
                .map(Entry::pos).iterator()).orElseThrow();
        return new TrainBox(new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ()),
                new BlockPos(bounds.maxX(), bounds.maxY(), bounds.maxZ()));
    }

    void skip(BlockPos pos) { skipped.add(pos.immutable()); }

    boolean tick(ServerLevel target, BlockJournal journal) {
        int budget = BUDGET;
        while (pass < passes.size()) {
            List<Entry> entries = passes.get(pass);
            while (index < entries.size()) {
                if (budget-- == 0) return false;
                Entry e = entries.get(index++);
                if (skipped.contains(e.pos)) continue;
                journal.write(target, e.pos, e.state, e.data, e.slot);
                if (e.heater != null) target.getData(ModAttachments.HEAT_SOURCES).embed(e.pos, e.state, e.heater);
            }
            pass++;
            index = 0;
        }
        return true;
    }
}
