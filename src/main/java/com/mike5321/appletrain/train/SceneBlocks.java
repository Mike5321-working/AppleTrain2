package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

/** A bounded slice of public block-state IDs. Long runs of air, snow and stone are sent as count/id pairs. */
public final class SceneBlocks {
    public static final int SLICE = 8192;
    private SceneBlocks() {}

    static int encode(CompoundTag packet, BlockState[] states, int offset) {
        int count = Math.min(SLICE, states.length - offset);
        int[] values = new int[count];
        int used = 0;
        for (int i = offset; i < offset + count;) {
            if (used + 2 >= count) {
                // For a highly varied slice the uncompressed array is the smaller wire representation.
                for (int j = 0; j < count; j++) values[j] = Block.getId(states[offset + j]);
                packet.putIntArray("States", values);
                return count;
            }
            BlockState state = states[i];
            int start = i++;
            while (i < offset + count && states[i] == state) i++;
            values[used++] = i - start;
            values[used++] = Block.getId(state);
        }
        packet.putIntArray("Runs", Arrays.copyOf(values, used));
        return used;
    }

    /** Returns the number of encoded ints consumed. Invalid or incomplete slices never become renderable. */
    public static int decode(CompoundTag packet, int[] states, int offset) {
        if (offset < 0 || offset >= states.length || offset % SLICE != 0) return 0;
        int count = Math.min(SLICE, states.length - offset);
        if (packet.contains("States")) {
            int[] data = packet.getIntArray("States");
            if (data.length != count) return 0;
            System.arraycopy(data, 0, states, offset, count);
            return count;
        }
        int[] runs = packet.getIntArray("Runs");
        if (runs.length == 0 || runs.length >= count || runs.length % 2 != 0) return 0;
        int pos = offset;
        for (int i = 0; i < runs.length; i += 2) {
            int n = runs[i];
            if (n <= 0 || n > offset + count - pos) return 0;
            Arrays.fill(states, pos, pos + n, runs[i + 1]);
            pos += n;
        }
        return pos == offset + count ? runs.length : 0;
    }
}
