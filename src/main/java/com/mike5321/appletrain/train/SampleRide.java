package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Self-contained trial fixtures. No workshop originals, editable templates or published plans. */
final class SampleRide {
    private static final String PLAN = "window_test";
    private static final int CENTER = 20;
    private final Map<BlockPos, BlockState> blocks = new HashMap<>();

    static boolean active(TrainRun run) {
        return run != null && run.mode == Journey.Mode.PREVIEW && PLAN.equals(run.plan.name());
    }

    static TrainData catalogue(String scene) {
        if (!scene.equals("snow") && !scene.equals("cherry")) throw new IllegalArgumentException("请选择雪原或樱林");
        var scope = new TrainData();
        var sample = new SampleRide();
        sample.coach(scope);
        sample.landscape(scope, scene);
        scope.routes.put(scene, new RoutePlan(scene, RoutePlan.Mode.INFINITE, List.of(scene)));
        scope.plans.put(PLAN, new TrainPlan(PLAN, 1, new BlockPos(0, 100, 0),
                List.of(new TrainPlan.Slot(List.of("panorama"))), scene));
        return scope;
    }

    static TrainPlan plan(TrainData scope) { return scope.plan(PLAN); }

    private void put(int x, int y, int z, Block block) {
        blocks.put(new BlockPos(x, y, z), block.defaultBlockState());
    }

    private void freeze(TrainData scope, TrainTemplate template) {
        scope.templates.put(template.name(), template);
        scope.prototypes.put(template.name(), TemplateSnapshot.generated(template, blocks));
        blocks.clear();
    }

    private void coach(TrainData scope) {
        for (int x = 0; x < 16; x++) {
            boolean post = x % 5 == 0;
            for (int z = 0; z < 9; z++) {
                put(x, 2, z, z == 4 ? Blocks.STRIPPED_SPRUCE_LOG : Blocks.SPRUCE_PLANKS);
                put(x, 6, z, z == 4 && x % 5 == 2 ? Blocks.OCHRE_FROGLIGHT : Blocks.DARK_OAK_PLANKS);
                if (z >= 2 && z <= 6) put(x, 1, z, Blocks.POLISHED_DEEPSLATE);
                if (z == 0 || z == 8 || x == 0 || x == 15) {
                    put(x, 3, z, Blocks.DARK_PRISMARINE);
                    for (int y = 4; y <= 5; y++) put(x, y, z, post && (z == 0 || z == 8)
                            ? Blocks.STRIPPED_DARK_OAK_LOG : Blocks.GLASS);
                }
                if ((z == 1 || z == 7) && (x == 2 || x == 3 || x == 12 || x == 13)) put(x, 0, z, Blocks.BLACK_CONCRETE);
                if ((z == 1 || z == 7) && (x == 4 || x == 11)) put(x, 3, z, Blocks.CYAN_WOOL);
            }
        }
        // Face the wide north window immediately on arrival.
        freeze(scope, new TrainTemplate("panorama", 1, new TrainBox(BlockPos.ZERO, new BlockPos(15, 6, 8)),
                new BlockPos(7, 2, 4), List.of(new TrainTemplate.Spawn(new BlockPos(7, 3, 2), 180)), List.of(), null));
    }

    private void landscape(TrainData scope, String scene) {
        boolean snow = scene.equals("snow");
        for (int x = 0; x < 64; x++) {
            for (int z = 0; z <= CENTER * 2; z++) {
                int distance = Math.abs(z - CENTER);
                if (distance <= 4) {
                    put(x, 0, z, x % 2 == 0 ? Blocks.SPRUCE_PLANKS : Blocks.ANDESITE);
                    if (distance == 3) put(x, 1, z, Blocks.POLISHED_ANDESITE);
                    continue;
                }
                double wave = Math.sin(x * Math.PI / 16 + (z < CENTER ? 0 : 2));
                int top = 2 + (int) (Math.max(0, distance - 11) * (0.94 + 0.39 * wave));
                for (int y = 0; y < top; y++) put(x, y, z, snow ? Blocks.STONE : Blocks.DIRT);
                put(x, top, z, snow ? Blocks.SNOW_BLOCK : Blocks.GRASS_BLOCK);
                if (!snow && distance > 7 && (x * 7 + z * 3) % 11 == 0)
                    put(x, top + 1, z, x % 2 == 0 ? Blocks.POPPY : Blocks.DANDELION);
            }
        }
        for (int side : new int[]{-1, 1}) {
            for (int x = 4; x < 62; x += 8) {
                int z = CENTER + side * (10 + (x / 8) % 3);
                tree(x, z, snow);
            }
            // Roadside numerals read correctly from either side of the coach.
            int[] rows = snow ? new int[]{2, 6, 2, 2, 7} : new int[]{7, 1, 7, 4, 7};
            for (int x : new int[]{8, 40}) {
                int z = CENTER + side * 8;
                put(x, 3, z, Blocks.DARK_OAK_LOG);
                for (int col = -2; col <= 2; col++) for (int row = -1; row <= 5; row++) {
                    boolean lit = Math.abs(col) <= 1 && row >= 0 && row < 5 && (rows[row] & 1 << (1 - col)) != 0;
                    put(x - side * col, 9 - row, z, lit ? Blocks.SEA_LANTERN : snow ? Blocks.BLUE_CONCRETE : Blocks.MAGENTA_CONCRETE);
                }
            }
        }
        freeze(scope, new TrainTemplate(scene, 1, new TrainBox(BlockPos.ZERO, new BlockPos(63, 18, CENTER * 2)),
                null, List.of(), List.of(), new TrainTemplate.Scenery(TrainTemplate.Layer.TRACK, 4, CENTER, "open", "open", 0, null)));
    }

    private void tree(int x, int z, boolean snow) {
        int tip = 11 + x / 8 % 4;
        var leaves = (snow ? Blocks.SPRUCE_LEAVES : Blocks.CHERRY_LEAVES).defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int y = 3; y <= tip; y++) {
            put(x, y, z, snow ? Blocks.SPRUCE_LOG : Blocks.CHERRY_LOG);
            if (y < (snow ? 6 : tip - 3)) continue;
            int radius = snow ? 1 + (tip - y) / 3 : y == tip ? 2 : 3;
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz <= radius * radius + 1)
                    blocks.putIfAbsent(new BlockPos(x + dx, y, z + dz), leaves);
            }
        }
        if (snow) put(x, tip + 1, z, Blocks.SNOW_BLOCK);
        else blocks.put(new BlockPos(x, tip + 1, z), leaves);
    }
}
