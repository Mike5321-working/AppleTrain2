package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.scenery.SeamlessTerrainField.BiomeZone;
import com.mike5321.appletrain.scenery.SeamlessTerrainField.BridgeStyle;
import com.mike5321.appletrain.scenery.SeamlessTerrainField.ColumnSample;

/** One survey of the ungraded terrain, shared by every chunk slice, building and tree in a segment. */
public record RailwayProfile(ColumnSample[][] terrain, Section[] sections) {
    private static final int HALO = ScenerySegmentKind.HALO_CHUNKS_X * 16;
    private static final int CENTER = ScenerySegmentKind.HALF_CHUNKS_Z * 16 + TrainEnvelope.SCENERY_CENTER_Z;
    private static final int FLANK_DISTANCE = 36;
    private static final int MIN_PASSING_LENGTH = 24;
    private static final int MAX_PASSING_LENGTH = 48;

    /** branchZ is zero on the main line. The signed slope is dZ/dX, not dZ/distance travelled. */
    public record Section(int minZ, int maxZ, BridgeStyle bridge, int branchZ, int slope, boolean junction) {
        public boolean trackAt(int z) {
            return z == 0 || z == branchZ;
        }

        public boolean sleeperAt(int z) {
            return Math.abs(z) <= 1 || Math.abs(z - branchZ) <= 1;
        }

        public int distanceOutside(int z) {
            return Math.max(minZ - z, z - maxZ);
        }
    }

    public static RailwayProfile sample(SeamlessTerrainField field, ScenerySegmentKind segment) {
        int width = segment.totalGeneratedChunksX() * 16;
        ColumnSample[][] terrain = new ColumnSample[width][ScenerySegmentKind.TOTAL_CHUNKS_Z * 16];
        Section[] sections = new Section[width];
        TrainEnvelope env = field.envelope();
        for (int x = 0; x < width; x++) {
            ColumnSample[] row = terrain[x];
            for (int z = 0; z < row.length; z++) {
                row[z] = field.sampleSegmentColumn(segment, x - HALO, z - CENTER);
            }
            sections[x] = new Section(env.mainMinZ(), env.mainMaxZ(), bridgeAcross(row, env), 0, 0, false);
        }
        RailwayProfile result = new RailwayProfile(terrain, sections);
        if (env.dualTrack() && !segment.isTunnelRelated()) {
            result.planPassingLoop(env);
        }
        return result;
    }

    /** Use one deck type across the whole cross-section, even on a diagonal shore. */
    private static BridgeStyle bridgeAcross(ColumnSample[] row, TrainEnvelope env) {
        ColumnSample lowest = row[CENTER];
        if (lowest.tunnelRoofed()) return BridgeStyle.EMBANKMENT;
        int from = Math.max(0, CENTER + env.mainMinZ() - 1);
        int to = Math.min(row.length - 1, CENTER + env.mainMaxZ() + 1);
        for (int z = from; z <= to; z++) {
            if (row[z].naturalRelY() < lowest.naturalRelY()) lowest = row[z];
        }
        if (lowest.naturalRelY() >= -4) return BridgeStyle.EMBANKMENT;
        return lowest.bridgeStyle() == BridgeStyle.STEEL_TRUSS
                ? BridgeStyle.STEEL_TRUSS : BridgeStyle.STONE_ARCH_VIADUCT;
    }

    private void planPassingLoop(TrainEnvelope env) {
        int offset = env.parallelTrackRelZ();
        int spacing = Math.abs(offset);
        int side = Integer.signum(offset);
        int minZ = env.mainMinZ() + Math.min(0, offset);
        int maxZ = env.mainMaxZ() + Math.max(0, offset);
        if (spacing < env.trainWidth() || CENTER + minZ < FLANK_DISTANCE
                || CENTER + maxZ + FLANK_DISTANCE >= terrain[0].length) return;

        // Keep both points outside the seam padding. Only a continuous dry, level bench beneath
        // a high valley flank qualifies. An ordinary flat plain never creates a second line.
        int bestLength = 0, bestEnd = 0, length = 0;
        for (int x = 2 * HALO; x < terrain.length - 2 * HALO; x++) {
            if (sections[x].bridge == BridgeStyle.EMBANKMENT && isValleyBench(terrain[x], minZ, maxZ)) {
                length++;
                if (length > bestLength) {
                    bestLength = length;
                    bestEnd = x;
                }
            } else {
                length = 0;
            }
        }
        int passingLength = Math.min(MAX_PASSING_LENGTH, bestLength - 1 - 2 * spacing);
        if (passingLength < MIN_PASSING_LENGTH) return;

        int span = 2 * spacing + passingLength;
        int start = bestEnd - (bestLength - 1 + span) / 2;
        for (int i = 0; i <= span; i++) {
            int distance = Math.min(i, span - i);
            int branchZ = side * Math.min(distance, spacing);
            int slope = distance > spacing ? 0 : (i <= spacing ? side : -side);
            sections[start + i] = new Section(env.mainMinZ() + Math.min(0, branchZ),
                    env.mainMaxZ() + Math.max(0, branchZ), BridgeStyle.EMBANKMENT, branchZ, slope,
                    distance == 0 || distance == spacing);
        }
    }

    private static boolean isValleyBench(ColumnSample[] row, int minZ, int maxZ) {
        int left = row[CENTER + minZ - FLANK_DISTANCE].naturalRelY();
        int right = row[CENTER + maxZ + FLANK_DISTANCE].naturalRelY();
        if (Math.max(left, right) < 12) return false;
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int z = minZ - 2; z <= maxZ + 2; z++) {
            ColumnSample col = row[CENTER + z];
            int y = col.naturalRelY();
            if (y < -4 || y > 3 || col.viaductZone() || col.waterfallChannel() || col.waterfallSprayZone()
                    || col.biome() == BiomeZone.FJORD_LAKE || col.biome() == BiomeZone.WATERFALL_GORGE) return false;
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        return high - low <= 5;
    }
}
