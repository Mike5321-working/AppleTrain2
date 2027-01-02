package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.scenery.SeamlessTerrainField.BiomeZone;
import com.mike5321.appletrain.scenery.SeamlessTerrainField.BridgeStyle;
import com.mike5321.appletrain.scenery.SeamlessTerrainField.ColumnSample;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One survey of the ungraded terrain, shared by every chunk slice, building and tree in a segment. */
public record RailwayProfile(ColumnSample[][] terrain, Section[] sections, List<TurnEndpoint> turnEndpoints) {
    private static final int HALO = ScenerySegmentKind.HALO_CHUNKS_X * 16;
    private static final int SEAM_MARGIN = HALO + 4;
    private static final int CENTER = ScenerySegmentKind.HALF_CHUNKS_Z * 16 + TrainEnvelope.SCENERY_CENTER_Z;
    private static final int FLANK_DISTANCE = 36;

    /**
     * Exact Create 45-degree circular Bezier arc grid delta between {@code shape=xo} and {@code shape=pd/nd}:
     * tangent lengths {@code s1 = 7 - 3 - 0.5 = 3.500} and {@code s2 = 2.5 * sqrt(2) = 3.536} (radius ~8.45m),
     * matching {@code TrackPlacement.tryConnect} with zero straight-extent padding.
     */
    public static final int CURVE_DX = 7;
    public static final int CURVE_DZ = 3;

    private static final int MIN_PASSING_LENGTH = 56;
    private static final int MAX_PASSING_LENGTH = 108;

    /**
     * {@code branchZ} is non-zero only where a discrete block-grid branch {@code create:track} block is placed
     * (diagonal {@code pd/nd} approaches and parallel {@code xo} siding). Under Bezier curve spans,
     * {@code branchZ == 0} while {@code guideZ} tracks the curved centerline for roadbed ties and catenary droppers.
     */
    public record Section(
            int minZ,
            int maxZ,
            BridgeStyle bridge,
            int branchZ,
            int guideZ,
            int slope,
            boolean junction,
            boolean branchTurn
    ) {
        public boolean trackAt(int z) {
            return z == 0 || (branchZ != 0 && z == branchZ);
        }

        public boolean catenaryAt(int z) {
            return z == 0 || (guideZ != 0 && z == guideZ);
        }

        public boolean sleeperAt(int z) {
            return Math.abs(z) <= 1 || (guideZ != 0 && Math.abs(z - guideZ) <= 1);
        }

        public int distanceOutside(int z) {
            return Math.max(minZ - z, z - maxZ);
        }
    }

    /** Owns the serialized Create {@code TrackBlockEntity} {@code Connections} list for one {@code turn=true} block. */
    public record TurnEndpoint(int gx, int relZ, List<CompoundTag> connections) {
        public CompoundTag toBlockEntityTag() {
            CompoundTag tag = new CompoundTag();
            ListTag list = new ListTag();
            for (CompoundTag c : connections) {
                list.add(c.copy());
            }
            tag.put("Connections", list);
            return tag;
        }
    }

    public static RailwayProfile sample(SeamlessTerrainField field, ScenerySegmentKind segment) {
        int width = segment.totalGeneratedChunksX() * 16;
        ColumnSample[][] terrain = new ColumnSample[width][ScenerySegmentKind.TOTAL_CHUNKS_Z * 16];
        Section[] sections = new Section[width];
        List<TurnEndpoint> turnEndpoints = new ArrayList<>();
        TrainEnvelope env = field.envelope();
        for (int x = 0; x < width; x++) {
            ColumnSample[] row = terrain[x];
            for (int z = 0; z < row.length; z++) {
                row[z] = field.sampleSegmentColumn(segment, x - HALO, z - CENTER);
            }
            sections[x] = new Section(env.mainMinZ(), env.mainMaxZ(), bridgeAcross(row, env), 0, 0, 0, false, false);
        }
        RailwayProfile result = new RailwayProfile(terrain, sections, turnEndpoints);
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
        if (spacing < Math.max(2 * CURVE_DZ, env.trainWidth())
                || CENTER + minZ < FLANK_DISTANCE
                || CENTER + maxZ + FLANK_DISTANCE >= terrain[0].length) {
            return;
        }

        // Keep both turnouts strictly inside the visible segment interior away from seam padding.
        // Only a continuous dry, level bench beneath a high valley flank qualifies;
        // an ordinary flat plain never creates a second line.
        int bestLength = 0, bestEnd = 0, length = 0;
        for (int x = SEAM_MARGIN; x < terrain.length - SEAM_MARGIN; x++) {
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

        int diagSteps = spacing - 2 * CURVE_DZ;
        int turnoutSpan = 2 * CURVE_DX + diagSteps;
        int passingLength = Math.min(MAX_PASSING_LENGTH, bestLength - 1 - 2 * turnoutSpan);
        if (passingLength < MIN_PASSING_LENGTH) return;

        int span = 2 * turnoutSpan + passingLength;
        int start = bestEnd - (bestLength - 1 + span) / 2;
        int end = start + span;

        for (int i = 0; i <= span; i++) {
            int distance = Math.min(i, span - i);
            boolean firstHalf = i <= span / 2;
            int branchZ = 0;
            int guideZ;
            int slope = 0;
            boolean mainJunction = (i == 0 || i == span);
            boolean branchTurn = false;

            if (distance == 0) {
                guideZ = 0;
            } else if (distance < CURVE_DX) {
                // Smooth 45-degree Bezier turnout arc between main line (z=0) and diagonal entry (|z|=CURVE_DZ)
                double u = distance / (double) CURVE_DX;
                guideZ = side * Math.max(1, (int) Math.round(u * u * CURVE_DZ));
            } else if (distance <= CURVE_DX + diagSteps) {
                // Genuine Create 45-degree diagonal track (shape=pd or shape=nd)
                int d = distance - CURVE_DX;
                branchZ = side * (CURVE_DZ + d);
                guideZ = branchZ;
                slope = firstHalf ? side : -side;
                branchTurn = (d == 0 || d == diagSteps);
            } else if (distance < turnoutSpan) {
                // Smooth 45-degree Bezier curve between diagonal exit and parallel siding (|z|=spacing)
                double u = (turnoutSpan - distance) / (double) CURVE_DX;
                guideZ = side * (spacing - Math.max(0, (int) Math.round(u * u * CURVE_DZ)));
            } else {
                // Long parallel Create straight siding (shape=xo)
                branchZ = side * spacing;
                guideZ = branchZ;
                branchTurn = (distance == turnoutSpan);
            }

            sections[start + i] = new Section(
                    env.mainMinZ() + Math.min(0, guideZ),
                    env.mainMaxZ() + Math.max(0, guideZ),
                    BridgeStyle.EMBANKMENT,
                    branchZ,
                    guideZ,
                    slope,
                    mainJunction,
                    branchTurn
            );
        }

        // Register all 4 authentic Create BezierConnection turnouts/curves (primary + secondary endpoints)
        Map<Long, List<CompoundTag>> endpointMap = new LinkedHashMap<>();
        int diag1StartX = start + CURVE_DX;
        int diag1EndX = diag1StartX + diagSteps;
        int parallelStartX = start + turnoutSpan;
        int parallelEndX = end - turnoutSpan;
        int diag2StartX = parallelEndX + CURVE_DX;
        int diag2EndX = end - CURVE_DX;

        int innerDiagZ = side * CURVE_DZ;
        int outerDiagZ = side * (spacing - CURVE_DZ);
        int parallelZ = side * spacing;

        // 1. Main line (xo) -> diverging 45-degree diagonal (pd/nd)
        addBezierTurn(endpointMap, start, 0, 0, diag1StartX, innerDiagZ, side);
        // 2. Diverging 45-degree diagonal (pd/nd) -> parallel siding (xo)
        addBezierTurn(endpointMap, diag1EndX, outerDiagZ, side, parallelStartX, parallelZ, 0);
        // 3. Parallel siding (xo) -> converging 45-degree diagonal (nd/pd)
        addBezierTurn(endpointMap, parallelEndX, parallelZ, 0, diag2StartX, outerDiagZ, -side);
        // 4. Converging 45-degree diagonal (nd/pd) -> main line (xo)
        addBezierTurn(endpointMap, diag2EndX, innerDiagZ, -side, end, 0, 0);

        for (Map.Entry<Long, List<CompoundTag>> entry : endpointMap.entrySet()) {
            int gx = (int) (entry.getKey() >> 32);
            int relZ = (int) (long) entry.getKey();
            turnEndpoints.add(new TurnEndpoint(gx, relZ, List.copyOf(entry.getValue())));
        }
    }

    private static void addBezierTurn(
            Map<Long, List<CompoundTag>> endpointMap,
            int gx1,
            int z1,
            int slope1,
            int gx2,
            int z2,
            int slope2
    ) {
        Vec3 step1 = new Vec3(1.0, 0.0, slope1);
        Vec3 step2 = new Vec3(-1.0, 0.0, -slope2);
        Vec3 start1Local = new Vec3(0.5 + 0.5 * step1.x, 0.0, 0.5 + 0.5 * step1.z);
        Vec3 start2Local = new Vec3(0.5 + 0.5 * step2.x, 0.0, 0.5 + 0.5 * step2.z);
        Vec3 axis1 = step1.normalize();
        Vec3 axis2 = step2.normalize();

        int dx = gx2 - gx1;
        int dz = z2 - z1;
        CompoundTag primary = CreateBlocks.bezierConnectionTag(
                new BlockPos(dx, 0, dz),
                start1Local,
                start2Local.add(dx, 0.0, dz),
                axis1,
                axis2,
                true
        );
        CompoundTag secondary = CreateBlocks.bezierConnectionTag(
                new BlockPos(-dx, 0, -dz),
                start2Local,
                start1Local.add(-dx, 0.0, -dz),
                axis2,
                axis1,
                false
        );

        endpointMap.computeIfAbsent(packEndpoint(gx1, z1), k -> new ArrayList<>(2)).add(primary);
        endpointMap.computeIfAbsent(packEndpoint(gx2, z2), k -> new ArrayList<>(2)).add(secondary);
    }

    private static long packEndpoint(int gx, int relZ) {
        return ((long) gx << 32) | (relZ & 0xFFFFFFFFL);
    }

    private static boolean isValleyBench(ColumnSample[] row, int minZ, int maxZ) {
        int left = row[CENTER + minZ - FLANK_DISTANCE].naturalRelY();
        int right = row[CENTER + maxZ + FLANK_DISTANCE].naturalRelY();
        if (Math.max(left, right) < 12) return false;
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int z = minZ - 2; z <= maxZ + 2; z++) {
            ColumnSample col = row[CENTER + z];
            int y = col.naturalRelY();
            if (y < -4 || y > 8 || col.viaductZone() || col.waterfallChannel() || col.waterfallSprayZone()
                    || col.biome() == BiomeZone.FJORD_LAKE || col.biome() == BiomeZone.WATERFALL_GORGE) return false;
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        return high - low <= 9;
    }
}
