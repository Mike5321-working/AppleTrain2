package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Self-contained trial fixtures. No workshop originals, editable templates or published plans. */
final class SampleRide {
    private static final String PLAN = "window_test";
    private final Map<BlockPos, BlockState> blocks = new HashMap<>();

    static boolean active(TrainRun run) {
        return run != null && run.mode == Journey.Mode.PREVIEW && PLAN.equals(run.plan.name());
    }

    static TrainData catalogue(String scene) {
        if (!scene.equals("snow") && !scene.equals("cherry")) throw new IllegalArgumentException("请选择雪原或暮色山谷");
        var scope = new TrainData();
        var sample = new SampleRide();
        sample.coach(scope);
        scope.routes.put(scene, new RoutePlan(scene, RoutePlan.Mode.INFINITE, RoutePlan.AUTOMATIC.steps()));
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
            boolean post = x == 0 || x == 4 || x == 10 || x == 15;
            for (int z = 0; z < 9; z++) {
                put(x, 2, z, z == 4 ? Blocks.STRIPPED_SPRUCE_LOG : Blocks.SPRUCE_PLANKS);
                put(x, 6, z, z == 4 && x % 5 == 2 ? Blocks.OCHRE_FROGLIGHT : Blocks.DARK_OAK_PLANKS);
                if (z >= 2 && z <= 6) put(x, 1, z, Blocks.POLISHED_DEEPSLATE);
                if (z == 0 || z == 8 || x == 0 || x == 15) {
                    put(x, 3, z, Blocks.DARK_PRISMARINE);
                    // Keep the panoramic bay enclosed without a glass grid across the passenger's view.
                    Block window = x > 4 && x < 10 ? Blocks.BARRIER : Blocks.GLASS;
                    if (post && (z == 0 || z == 8)) window = Blocks.STRIPPED_DARK_OAK_LOG;
                    for (int y = 4; y <= 5; y++) put(x, y, z, window);
                }
                if ((z == 1 || z == 7) && (x == 2 || x == 3 || x == 12 || x == 13)) put(x, 0, z, Blocks.BLACK_CONCRETE);
                if ((z == 1 || z == 7) && (x == 4 || x == 11)) put(x, 3, z, Blocks.CYAN_WOOL);
            }
        }
        // Face the wide north window immediately on arrival.
        freeze(scope, new TrainTemplate("panorama", 1, new TrainBox(BlockPos.ZERO, new BlockPos(15, 6, 8)),
                new BlockPos(7, 2, 4), List.of(new TrainTemplate.Spawn(new BlockPos(7, 3, 2), 180)), List.of(), null));
    }
}
