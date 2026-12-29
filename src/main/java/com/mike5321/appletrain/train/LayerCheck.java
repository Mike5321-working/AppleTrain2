package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Inspect only the common volume of layers that can appear together, including unchosen alternatives. */
final class LayerCheck {
    private record Overlap(String first, TrainBox a, String second, TrainBox b, Iterator<BlockPos> points) {}
    private final ArrayDeque<Overlap> checks = new ArrayDeque<>();

    void include(RoutePlan route, Map<String, TrainTemplate> templates) {
        Set<String> seen = new HashSet<>();
        for (String step : route.steps()) {
            for (String option : step.split("\\|")) {
                String[] names = option.split("\\+");
                Arrays.sort(names);
                for (int i = 0; i < names.length; i++) {
                    for (int j = i + 1; j < names.length; j++) {
                        if (seen.add(names[i] + "+" + names[j])) add(templates.get(names[i]), templates.get(names[j]));
                    }
                }
            }
        }
    }

    private static TrainBox relative(TrainTemplate layer) {
        return layer.box().at(BlockPos.ZERO, layer.scenery().baseY(), layer.scenery().centerZ());
    }

    private void add(TrainTemplate first, TrainTemplate second) {
        TrainBox a = relative(first);
        TrainBox b = relative(second);
        if (!a.bounds().intersects(b.bounds())) return;
        var points = BlockPos.betweenClosed(0, Math.max(a.min().getY(), b.min().getY()), Math.max(a.min().getZ(), b.min().getZ()),
                Math.min(a.max().getX(), b.max().getX()), Math.min(a.max().getY(), b.max().getY()), Math.min(a.max().getZ(), b.max().getZ()));
        checks.addLast(new Overlap(first.name(), a, second.name(), b, points.iterator()));
    }

    /** A buried post can be intentional. Warn once per pair with both workshop coordinates. */
    boolean tick(Map<String, TemplateSnapshot> snapshots, List<String> report) {
        int budget = SiteCheck.READ_BUDGET;
        while (!checks.isEmpty()) {
            Overlap check = checks.getFirst();
            TemplateSnapshot a = snapshots.get(check.first);
            TemplateSnapshot b = snapshots.get(check.second);
            while (check.points.hasNext()) {
                if (budget-- <= 0) return false;
                BlockPos point = check.points.next();
                BlockPos left = check.a.local(point);
                if (a.getBlockState(left).isAir()) continue;
                BlockPos right = check.b.local(point);
                if (b.getBlockState(right).isAir()) continue;
                report.add("提示，景物层方块重叠 " + check.first + " @" + a.template.box().world(left).toShortString()
                        + " 与 " + check.second + " @" + b.template.box().world(right).toShortString());
                break;
            }
            checks.removeFirst();
        }
        return true;
    }
}
