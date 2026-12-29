package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickContainerAccess;
import net.minecraft.world.ticks.TickPriority;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pending updates belong to the frozen physical copy. A platform can be placed long after dispatch. */
record TemplateTick(int index, boolean fluid, int delay, TickPriority priority) {
    static List<TemplateTick> capture(ServerLevel source, TemplateSnapshot snapshot) {
        return capture(source, snapshot, snapshot.template.box());
    }

    static List<TemplateTick> capture(ServerLevel source, TemplateSnapshot snapshot, TrainBox box) {
        List<ScheduledTick<?>> queued = new ArrayList<>();
        for (int x = box.min().getX() >> 4; x <= box.max().getX() >> 4; x++) {
            for (int z = box.min().getZ() >> 4; z <= box.max().getZ() >> 4; z++) {
                LevelChunk chunk = source.getChunk(x, z);
                collect(chunk.getBlockTicks(), box, queued);
                collect(chunk.getFluidTicks(), box, queued);
            }
        }
        queued.sort(ScheduledTick.DRAIN_ORDER);
        List<TemplateTick> ticks = new ArrayList<>();
        for (ScheduledTick<?> tick : queued) {
            int index = snapshot.index(box.local(tick.pos()));
            BlockState state = snapshot.states[index];
            if (state.isAir()) continue;
            boolean fluid = tick.type() != state.getBlock();
            if (fluid && (state.getFluidState().isEmpty() || state.getFluidState().getType() != tick.type())) continue;
            int delay = Math.clamp(tick.triggerTick() - source.getGameTime(), 1, Integer.MAX_VALUE);
            ticks.add(new TemplateTick(index, fluid, delay, tick.priority()));
        }
        return List.copyOf(ticks);
    }

    private static void collect(TickContainerAccess<?> container, TrainBox box, List<ScheduledTick<?>> result) {
        if (container instanceof LevelChunkTicks<?> pending) {
            pending.getAll().filter(t -> box.contains(t.pos())).forEach(result::add);
        }
    }

    static void apply(ServerLevel target, TemplateSnapshot snapshot, TrainBox destination) {
        for (TemplateTick tick : snapshot.ticks) {
            BlockPos pos = destination.world(snapshot.local(tick.index));
            BlockState state = snapshot.states[tick.index];
            if (tick.fluid) target.scheduleTick(pos, state.getFluidState().getType(), tick.delay, tick.priority);
            else target.scheduleTick(pos, state.getBlock(), tick.delay, tick.priority);
        }
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Index", index);
        tag.putBoolean("Fluid", fluid);
        tag.putInt("Delay", delay);
        tag.putInt("Priority", priority.getValue());
        return tag;
    }

    static TemplateTick load(CompoundTag tag, BlockState[] states) {
        int index = tag.getInt("Index");
        boolean fluid = tag.getBoolean("Fluid");
        if (index < 0 || index >= states.length || states[index].isAir() || fluid && states[index].getFluidState().isEmpty()) {
            throw new IllegalArgumentException("计划刻位置无效 " + index);
        }
        return new TemplateTick(index, fluid, Math.max(1, tag.getInt("Delay")), TickPriority.byValue(tag.getInt("Priority")));
    }

    /** Cancel only ticks of removed block/fluid types. Do not clear rectangular areas of unrelated updates. */
    static final class Removal {
        private final Set<LevelChunk> chunks = new HashSet<>();
        private final Map<BlockPos, BlockState> removed = new HashMap<>();

        void record(ServerLevel level, BlockPos pos, BlockState state) {
            if (level.getBlockTicks().hasScheduledTick(pos, state.getBlock()) || !state.getFluidState().isEmpty()
                    && level.getFluidTicks().hasScheduledTick(pos, state.getFluidState().getType())) {
                removed.put(pos, state);
                chunks.add(level.getChunkAt(pos));
            }
        }

        void finish() {
            for (LevelChunk chunk : chunks) {
                if (chunk.getBlockTicks() instanceof LevelChunkTicks<?> blocks) {
                    blocks.removeIf(tick -> removed.containsKey(tick.pos()) && removed.get(tick.pos()).getBlock() == tick.type());
                }
                if (chunk.getFluidTicks() instanceof LevelChunkTicks<?> fluids) {
                    fluids.removeIf(tick -> removed.containsKey(tick.pos()) && removed.get(tick.pos()).getFluidState().getType() == tick.type());
                }
                chunk.setUnsaved(true);
            }
        }
    }
}
