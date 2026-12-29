package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Non-destructive target survey. Placement rechecks every write and verifies player occupancy per batch. */
final class SiteCheck {
    static final int READ_BUDGET = 32_768;
    private record Plot(TrainBox box, String label) {}
    private final List<Plot> plots = new ArrayList<>();
    TrainRun current;
    private long total;
    private int index;
    private Iterator<BlockPos> positions;

    void add(TrainBox box, String label, ChunkLease lease) {
        if ((total += box.volume()) > 4_194_304L) throw new IllegalArgumentException(label + " 候选占地检查超过 4194304 格");
        lease.include(box, label);
        plots.add(new Plot(box, label));
    }

    boolean tick(ServerLevel level) {
        int budget = READ_BUDGET;
        while (index < plots.size()) {
            Plot plot = plots.get(index);
            if (positions == null) positions = plot.box.positions().iterator();
            while (positions.hasNext()) {
                if (budget-- <= 0) return false;
                BlockPos pos = positions.next();
                if (current != null && (current.body.owns(pos) || current.platform.owns(pos))) continue;
                if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null) {
                    throw new IllegalArgumentException(plot.label + " 目标有建筑 @" + pos.toShortString());
                }
            }
            index++;
            positions = null;
        }
        checkPlayers(level);
        return true;
    }

    void checkPlayers(ServerLevel level) {
        for (Plot plot : plots) checkPlayers(level, plot.box, plot.label, current);
    }

    static void checkPlayers(ServerLevel level, TrainBox box, String label) {
        checkPlayers(level, box, label, null);
    }

    private static void checkPlayers(ServerLevel level, TrainBox box, String label, TrainRun current) {
        for (var player : level.players()) {
            if (current != null && current.intersects(player.getBoundingBox())) continue;
            if (player.getBoundingBox().intersects(box.bounds())) {
                throw new IllegalArgumentException(label + " 有玩家占用 " + player.getName().getString() + " @" + player.blockPosition().toShortString());
            }
        }
    }
}
