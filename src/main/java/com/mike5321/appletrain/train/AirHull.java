package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/** A passenger gondola with a sealed, striped Aeronautics envelope. Coordinates here are relative to the keel. */
final class AirHull {
    private AirHull() {}

    static final BlockPos HATCH = new BlockPos(0, 1, -3);
    static final BlockPos CARGO = new BlockPos(0, 1, 2);
    static final BlockPos MIN = new BlockPos(-6, 0, -3);
    static final BlockPos MAX = new BlockPos(6, 12, 3);
    static final Block GATE = Blocks.WAXED_COPPER_GRATE;

    static TrainBox bounds(BlockPos keel) {
        return new TrainBox(keel.offset(MIN), keel.offset(MAX));
    }

    static Map<BlockPos, BlockState> build() {
        Map<BlockPos, BlockState> parts = new LinkedHashMap<>();
        for (int x = -4; x <= 4; x++) {
            int span = Math.abs(x) == 4 ? 2 : 3;
            for (int z = -span; z <= span; z++) {
                boolean edge = Math.abs(z) == span || Math.abs(x) == 4;
                parts.put(new BlockPos(x, 0, z), (edge ? Blocks.WAXED_CUT_COPPER
                        : x == 0 ? Blocks.STRIPPED_SPRUCE_LOG : Blocks.DARK_OAK_PLANKS).defaultBlockState());
                if (edge) {
                    boolean post = Math.abs(x) >= 3 && Math.abs(z) >= 2;
                    for (int y = 1; y <= 3; y++) {
                        Block wall = post ? Blocks.STRIPPED_DARK_OAK_LOG : y == 1 ? Blocks.WAXED_COPPER_BLOCK
                                : y == 2 ? Blocks.GLASS : Blocks.SPRUCE_PLANKS;
                        parts.put(new BlockPos(x, y, z), wall.defaultBlockState());
                    }
                }
                if (!edge) parts.put(new BlockPos(x, 4, z), (Math.abs(x) == 2 && z == 0 ?
                        Blocks.OCHRE_FROGLIGHT : Blocks.WAXED_CUT_COPPER).defaultBlockState());
            }
        }
        for (int x : new int[]{-3, 3}) for (int z : new int[]{-2, 2}) {
            for (int y = 4; y <= 8; y++) parts.put(new BlockPos(x, y, z), Blocks.STRIPPED_DARK_OAK_LOG.defaultBlockState());
            parts.put(new BlockPos(x, 5, z), Blocks.OCHRE_FROGLIGHT.defaultBlockState());
        }
        parts.put(HATCH, GATE.defaultBlockState());
        parts.put(HATCH.above(), GATE.defaultBlockState());
        parts.put(CARGO, Blocks.BARREL.defaultBlockState());
        var white = ExternalMods.block("aeronautics:white_envelope");
        var orange = ExternalMods.block("aeronautics:orange_envelope");
        for (int x = -6; x <= 6; x++) for (int y = 6; y <= 12; y++) for (int z = -3; z <= 3; z++) {
            if (!inside(x, y, z)) continue;
            BlockPos at = new BlockPos(x, y, z);
            if (inside(Math.abs(x) + 1, y, z) && inside(x, 10 + Math.abs(y - 9), z)
                    && inside(x, y, Math.abs(z) + 1)) {
                parts.remove(at);
                continue;
            }
            parts.put(at, (Math.abs(x) == 3 || y == 9 ? orange : white).defaultBlockState());
        }
        return parts;
    }

    private static boolean inside(int x, int y, int z) {
        return x * x / 42.0 + ((y - 9) * (y - 9) + z * z) / 11.5 <= 1;
    }
}
