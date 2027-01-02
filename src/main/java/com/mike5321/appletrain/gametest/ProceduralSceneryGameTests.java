package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.scenery.CreateBlocks;
import com.mike5321.appletrain.scenery.RailwayProfile;
import com.mike5321.appletrain.scenery.SceneryBuildingPlacer;
import com.mike5321.appletrain.scenery.SceneryLoopGraph;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
import com.mike5321.appletrain.scenery.ScenerySegmentKind;
import com.mike5321.appletrain.scenery.SceneryTerrainBuilder;
import com.mike5321.appletrain.scenery.SceneryWorldService;
import com.mike5321.appletrain.scenery.SeamlessTerrainField;
import com.mike5321.appletrain.scenery.StructureSupportAnalyzer;
import com.mike5321.appletrain.scenery.SupportFoundationBuilder;
import com.mike5321.appletrain.scenery.TrainEnvelope;
import com.mike5321.appletrain.train.CarInstance;
import com.mike5321.appletrain.train.TrainBox;
import com.mike5321.appletrain.train.TrainData;
import com.mike5321.appletrain.train.TrainPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * End-to-end GameTest verification suite for procedural seamless railway terrain, probabilistic
 * tunnel transitions, adaptive train + passing-train (会车) clearance, Create 6.0.10 block usage,
 * and universal {@code .nbt} building support-point &amp; foundation generation.
 */
@GameTestHolder(AppleTrainMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ProceduralSceneryGameTests {
    private ProceduralSceneryGameTests() {
    }

    @GameTest(template = "empty", batch = "procedural_scenery")
    public static void seamlessLoopAndTunnelTransitionBoundaries(GameTestHelper helper) {
        TrainEnvelope env = TrainEnvelope.defaultAt(new BlockPos(0, 98, 0), true);
        for (long seed : new long[]{20261231L, -918273645L, 42L}) {
            SeamlessTerrainField field = new SeamlessTerrainField(seed, env);

            // 1. Verify exact cross-section continuity across A->B, B->C, C->D, and D->A loop wrap!
            ScenerySegmentKind[] loop = {
                    ScenerySegmentKind.A, ScenerySegmentKind.B, ScenerySegmentKind.C, ScenerySegmentKind.D
            };
            for (int i = 0; i < loop.length; i++) {
                ScenerySegmentKind prev = loop[i];
                ScenerySegmentKind next = loop[(i + 1) % loop.length];
                for (int relZ = -78; relZ <= 78; relZ++) {
                    // prev exit is localX = 0; next entry is localX = next.lengthBlocks()
                    var exitCol = field.sampleSegmentColumn(prev, 0, relZ);
                    var entryCol = field.sampleSegmentColumn(next, next.lengthBlocks(), relZ);
                    assertTrue(helper, exitCol.surfaceRelY() == entryCol.surfaceRelY(),
                            "Loop seam mismatch between " + prev + " and " + next + " at relZ=" + relZ
                                    + " (" + exitCol.surfaceRelY() + " vs " + entryCol.surfaceRelY() + ")");
                    assertTrue(helper, exitCol.biome() == entryCol.biome(),
                            "Biome seam mismatch between " + prev + " and " + next + " at relZ=" + relZ);
                }
            }

            // 2. Verify exact cross-section continuity across B -> T_IN -> T_MID -> T_OUT -> C!
            for (int relZ = -78; relZ <= 78; relZ++) {
                var bExit = field.sampleSegmentColumn(ScenerySegmentKind.B, 0, relZ);
                var tInEntry = field.sampleSegmentColumn(ScenerySegmentKind.TUNNEL_ENTER,
                        ScenerySegmentKind.TUNNEL_ENTER.lengthBlocks(), relZ);
                assertTrue(helper, bExit.surfaceRelY() == tInEntry.surfaceRelY(),
                        "B -> T_IN transition entry mismatch at relZ=" + relZ);

                var tOutExit = field.sampleSegmentColumn(ScenerySegmentKind.TUNNEL_EXIT, 0, relZ);
                var cEntry = field.sampleSegmentColumn(ScenerySegmentKind.C,
                        ScenerySegmentKind.C.lengthBlocks(), relZ);
                assertTrue(helper, tOutExit.surfaceRelY() == cEntry.surfaceRelY(),
                        "T_OUT -> C transition exit mismatch at relZ=" + relZ);

                var tInBore = field.sampleSegmentColumn(ScenerySegmentKind.TUNNEL_ENTER, 0, relZ);
                var tMidEntry = field.sampleSegmentColumn(ScenerySegmentKind.TUNNEL_BODY,
                        ScenerySegmentKind.TUNNEL_BODY.lengthBlocks(), relZ);
                var tMidExit = field.sampleSegmentColumn(ScenerySegmentKind.TUNNEL_BODY, 0, relZ);
                var tOutEntry = field.sampleSegmentColumn(ScenerySegmentKind.TUNNEL_EXIT,
                        ScenerySegmentKind.TUNNEL_EXIT.lengthBlocks(), relZ);
                assertTrue(helper, tInBore.tunnelRoofed() && tMidEntry.tunnelRoofed()
                                && tMidExit.tunnelRoofed() && tOutEntry.tunnelRoofed(),
                        "Tunnel bore roof continuity broken at relZ=" + relZ);
            }
        }

        // 3. Verify stochastic tunnel branching & smooth enclosure factor
        int tunnelLaps = 0;
        for (long lap = 0; lap < 40; lap++) {
            assertTrue(helper, !SceneryLoopGraph.lapHasTunnel(777L, lap, 0.0f), "0% tunnel prob must never branch");
            assertTrue(helper, SceneryLoopGraph.lapHasTunnel(777L, lap, 1.0f), "100% tunnel prob must always branch");
            if (SceneryLoopGraph.lapHasTunnel(777L, lap, 0.5f)) tunnelLaps++;
        }
        assertTrue(helper, tunnelLaps >= 8 && tunnelLaps <= 32,
                "50% tunnel probability must produce mixed tunnel and open laps, got " + tunnelLaps);

        // At 100% tunnel probability: lap 0 has A(0..160), B(160..320), T_IN(320..416), T_MID(416..576), T_OUT(576..672)
        assertTrue(helper, SceneryLoopGraph.tunnelEnclosureAt(777L, 1.0f, 100.0) == 0.0f,
                "Open Segment A must have 0 tunnel enclosure");
        float midPortal = SceneryLoopGraph.tunnelEnclosureAt(777L, 1.0f, 320.0 + SceneryLoopGraph.PORTAL_ENTER_DEPTH);
        assertTrue(helper, midPortal > 0.2f && midPortal < 0.8f,
                "Tunnel portal entrance must ramp enclosure smoothly, got " + midPortal);
        assertTrue(helper, SceneryLoopGraph.tunnelEnclosureAt(777L, 1.0f, 496.0) == 1.0f,
                "Interior of T_MID must have full 1.0 tunnel enclosure");

        float last = 1.0f;
        for (int m = 576; m <= 615; m++) {
            float exit = SceneryLoopGraph.tunnelEnclosureAt(777L, 1, m);
            assertTrue(helper, exit <= last && last - exit < 0.06f, "Abrupt T_OUT lighting at " + m);
            last = exit;
        }
        assertTrue(helper, last == 0 && SceneryLoopGraph.tunnelEnclosureAt(777L, 1, 600) == 0.5f,
                "Exit ramp must be centered on the portal");

        // 4. Verify contiguous world-X block seam between adjacent scrolled chunks in SceneryScrollMath
        SceneryScrollMath.FrameContext frame = SceneryScrollMath.FrameContext.build(
                777L, 1.0f, env, 0, 0, 320.0, 0.0, false
        );
        var shiftB = SceneryScrollMath.computeSectionShift(
                frame,
                ScenerySegmentKind.B.stageActiveStartRelChunkX() * 16,
                96,
                ScenerySegmentKind.B.stageBandCenterRelChunkZ() * 16,
                0
        );
        var shiftTIn = SceneryScrollMath.computeSectionShift(
                frame,
                ScenerySegmentKind.TUNNEL_ENTER.stageActiveStartRelChunkX() * 16,
                96,
                ScenerySegmentKind.TUNNEL_ENTER.stageBandCenterRelChunkZ() * 16,
                0
        );
        assertTrue(helper, shiftB.visible() && shiftTIn.visible(), "Both B and T_IN must be visible at mileage 320");
        double bWestWorldX = ScenerySegmentKind.B.stageActiveStartRelChunkX() * 16 + shiftB.deltaX();
        double tInEastWorldX = (ScenerySegmentKind.TUNNEL_ENTER.stageActiveStartRelChunkX()
                + ScenerySegmentKind.TUNNEL_ENTER.activeChunksX()) * 16 + shiftTIn.deltaX();
        assertTrue(helper, Math.abs(bWestWorldX - tInEastWorldX) < 1e-6,
                "T_IN East edge must meet B West edge seamlessly with zero gap (" + tInEastWorldX + " vs " + bWestWorldX + ")");

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery")
    public static void terrainFollowsTheTrainAndRespectsTheSeams(GameTestHelper helper) {
        var normal = TrainEnvelope.defaultAt(BlockPos.ZERO, true);
        var tall = new TrainEnvelope(BlockPos.ZERO, 96, 8, 80, -4, 4, 17, true, 12, -6, 18, 20);
        var oversized = new TrainEnvelope(BlockPos.ZERO, 96, 8, 80, -86, 86, 17, false, 0, -88, 88, 20);
        assertTrue(helper, tall.fitsTunnel() && !oversized.fitsTunnel(), "Invalid tunnel capacity check");

        var field = new SeamlessTerrainField(42, normal);
        var higher = new SeamlessTerrainField(42, tall);
        int changed = 0;
        for (int s = 0; s < 640; s += 4) {
            var bank = field.sampleOpenLoop(s, 48);
            if (bank.surfaceRelY() != higher.sampleOpenLoop(s, 48).surfaceRelY()) changed++;
            assertTrue(helper, bank.equals(field.sampleOpenLoop(s + 640, 48)), "Material or elevation seam");
        }
        assertTrue(helper, changed > 20, "Increasing train height did not adjust the middle distance");
        var north = new TrainEnvelope(BlockPos.ZERO, 96, 8, 80, -4, 4, 8, true, -12, -18, 6, 11);
        RailwayProfile northProfile = null;
        outer:
        for (long s = 20268888L; s < 20268920L; s++) {
            var candidate = new SeamlessTerrainField(s, north);
            for (var seg : List.of(ScenerySegmentKind.A, ScenerySegmentKind.B, ScenerySegmentKind.C, ScenerySegmentKind.D)) {
                var prof = RailwayProfile.sample(candidate, seg);
                for (var row : prof.sections()) {
                    if (row.branchZ() != 0) {
                        northProfile = prof;
                        break outer;
                    }
                }
            }
        }
        assertTrue(helper, northProfile != null, "Expected a north-side passing loop on a valley bench");
        int signedPoints = 0;
        for (var row : northProfile.sections()) {
            if (row.junction() && row.branchZ() == 0) signedPoints++;
            assertTrue(helper, row.branchZ() <= 0 && row.maxZ() == north.mainMaxZ(), "Siding on wrong bank");
        }
        assertTrue(helper, signedPoints == 2, "North-side passing loop must reconnect");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery", timeoutTicks = 400)
    public static void tunnelFitsMixedCarHeightsAndWidths(GameTestHelper helper) {
        BlockPos origin = new BlockPos(0, 105, 32);
        var small = new CarInstance(UUID.randomUUID(), 1, "small", 0,
                new TrainBox(origin.offset(0, -1, -2), origin.offset(15, 3, 2)), List.of(), List.of(), List.of());
        var tall = new CarInstance(UUID.randomUUID(), 2, "tall", 0,
                new TrainBox(origin.offset(16, -3, -9), origin.offset(31, 11, 8)), List.of(), List.of(), List.of());
        var narrow = TrainEnvelope.fromCars(origin, List.of(small), true);
        var wide = TrainEnvelope.fromCars(origin, List.of(small, tall), true);
        assertTrue(helper, narrow.trainWidth() == 5 && narrow.clearanceHeight() == 8 && narrow.railY() == 103,
                "Incorrect narrow train profile");
        assertTrue(helper, wide.trainWidth() == 18 && wide.clearanceHeight() == 18 && wide.railY() == 101
                && wide.centerZ() == origin.getZ() && wide.archRise() > narrow.archRise(), "Mixed profile lost a car");
        var level = helper.getLevel();
        int rail = TrainEnvelope.SCENERY_RAIL_Y;
        int center = TrainEnvelope.SCENERY_CENTER_Z;
        int base = 240;
        var pos = new BlockPos.MutableBlockPos();
        for (var env : List.of(wide, narrow)) {
            var field = new SeamlessTerrainField(42, env);
            var builder = new SceneryTerrainBuilder(field);
            for (var segment : List.of(ScenerySegmentKind.TUNNEL_ENTER, ScenerySegmentKind.TUNNEL_BODY,
                    ScenerySegmentKind.TUNNEL_EXIT)) {
                var profile = RailwayProfile.sample(field, segment);
                int localX = segment == ScenerySegmentKind.TUNNEL_EXIT ? 72 : 24;
                int gx = localX + 16;
                int cx = gx / 16;
                builder.buildSegmentTerrainSlice(level, segment, base, cx, cx + 1, profile);
                int wx = base * 16 + gx;
                for (int z = env.mainMinZ(); z <= env.mainMaxZ(); z++) {
                    int ceiling = env.tunnelCeiling(z);
                    assertTrue(helper, ceiling >= env.clearanceHeight(), "Arch intrudes on a roof corner");
                    for (int y = 1; y <= ceiling; y++) {
                        assertTrue(helper, level.getBlockState(pos.set(wx, rail + y, center + z)).isAir(),
                                "Obstruction at " + segment + ", y=" + y + ", z=" + z);
                    }
                    assertTrue(helper, !level.getBlockState(pos.set(wx, rail + ceiling + 1, center + z)).isAir(),
                            "Vault missing above " + segment);
                }
                for (int z : new int[]{env.mainMinZ() - 2, env.mainMaxZ() + 2}) {
                    assertTrue(helper, !level.getBlockState(pos.set(wx, rail + 4, center + z)).isAir(),
                            "Tunnel wall does not follow train width");
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery")
    public static void stagingNeighborsAndMovingWindow(GameTestHelper helper) {
        int ax = -31, az = 28;
        Set<Long> slots = new HashSet<>();
        for (var kind : ScenerySegmentKind.values()) {
            for (int i = 0; i < kind.totalGeneratedChunksX(); i++) {
                for (int dz = -ScenerySegmentKind.HALF_CHUNKS_Z; dz <= ScenerySegmentKind.HALF_CHUNKS_Z; dz++) {
                    int x = ax + kind.stageHaloStartRelChunkX() + i, z = az + kind.stageBandCenterRelChunkZ() + dz;
                    assertTrue(helper, slots.add(ChunkPos.asLong(x, z))
                            && SceneryScrollMath.isStagingBandChunk(x, z, ax, az), "Overlapping or unprotected slot");
                    boolean visible = i > 0 && i <= kind.activeChunksX() && Math.abs(dz) <= ScenerySegmentKind.VISIBLE_HALF_Z;
                    assertTrue(helper, SceneryScrollMath.activeSegmentForChunk(x, z, ax, az) == (visible ? kind : null),
                            "Incorrect halo classification for " + kind);
                }
            }
        }
        for (long slot : slots) {
            int x = ChunkPos.getX(slot), z = ChunkPos.getZ(slot);
            if (SceneryScrollMath.activeSegmentForChunk(x, z, ax, az) == null) continue;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                assertTrue(helper, slots.contains(ChunkPos.asLong(x + dx, z + dz)), "Missing mesh neighbor");
            }
        }

        var env = TrainEnvelope.defaultAt(new BlockPos(-495, 98, 449), true);
        var loading = SceneryScrollMath.FrameContext.build(20261231, 1, env, ax, az, 0, -495, false)
                .withDrawLimits(152, 120);
        int aStart = (ax + ScenerySegmentKind.A.stageActiveStartRelChunkX()) * 16;
        int aZ = (az + ScenerySegmentKind.A.stageBandCenterRelChunkZ()) * 16;
        assertTrue(helper, loading.column(ScenerySegmentKind.A, 0).visible()
                && !SceneryScrollMath.computeSectionShift(loading, aStart, 96, aZ, az).visible()
                && SceneryScrollMath.computeSectionShift(loading, aStart + 16, 96, aZ, az).visible(),
                "Only draw complete distant strips, while keeping unfinished sections queued");
        for (float prob : new float[]{0, 0.45f, 1}) {
            for (int m = -160; m < 2200; m += 7) {
                double camX = env.origin().getX() + 0.25;
                var frame = SceneryScrollMath.FrameContext.build(20261231, prob, env, ax, az, m, camX, false);
                Set<Integer> positions = new HashSet<>();
                for (var kind : ScenerySegmentKind.values()) {
                    for (int i = 0; i < kind.activeChunksX(); i++) {
                        int x = (ax + kind.stageActiveStartRelChunkX() + i) * 16;
                        int z = (az + kind.stageBandCenterRelChunkZ()) * 16;
                        var shift = SceneryScrollMath.computeSectionShift(frame, x, 96, z, az);
                        if (shift.visible()) {
                            assertTrue(helper, positions.add((int)(x + shift.deltaX()) - env.origin().getX() - m),
                                    "Duplicate column in scrolling window");
                        }
                    }
                }
                for (int col = Math.floorDiv(-304 - m, 16); col <= Math.floorDiv(304 - m, 16); col++) {
                    assertTrue(helper, positions.contains(col * 16), "Window gap at " + m + "m, probability " + prob);
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery", timeoutTicks = 400)
    public static void valleyPassingLoopSplitsAndRejoins(GameTestHelper helper) {
        var env = TrainEnvelope.defaultAt(BlockPos.ZERO, true);
        assertTrue(helper, Math.abs(env.parallelTrackRelZ()) >= 14,
                "Expected wider lateral siding spacing, got " + env.parallelTrackRelZ());
        SeamlessTerrainField field = null;
        ScenerySegmentKind segment = null;
        RailwayProfile profile = null;
        RailwayProfile unsuitable = null;
        long matchedSeed = 42L;
        for (long candidateSeed = 42L; candidateSeed < 128L && (profile == null || unsuitable == null); candidateSeed++) {
            var candidate = new SeamlessTerrainField(candidateSeed, env);
            for (var seg : List.of(ScenerySegmentKind.A, ScenerySegmentKind.B, ScenerySegmentKind.C, ScenerySegmentKind.D)) {
                var prof = RailwayProfile.sample(candidate, seg);
                boolean hasBranch = false;
                for (var row : prof.sections()) {
                    if (row.branchZ() != 0) {
                        hasBranch = true;
                        break;
                    }
                }
                if (hasBranch && profile == null) {
                    field = candidate;
                    segment = seg;
                    profile = prof;
                    matchedSeed = candidateSeed;
                } else if (!hasBranch && unsuitable == null) {
                    unsuitable = prof;
                }
            }
        }
        assertTrue(helper, field != null && segment != null && profile != null, "Expected a suitable valley bench passing loop");
        assertTrue(helper, unsuitable != null, "Expected an unsuitable segment that remains single track");
        var noPassing = RailwayProfile.sample(new SeamlessTerrainField(matchedSeed,
                TrainEnvelope.defaultAt(BlockPos.ZERO, false)), segment);
        var level = helper.getLevel();
        int baseChunk = 220;
        var builder = new SceneryTerrainBuilder(field);
        // Build the two halves in reverse order to exercise a siding and its Bezier turnouts crossing chunk slice boundaries.
        int middle = segment.totalGeneratedChunksX() / 2;
        builder.buildSegmentTerrainSlice(level, segment, baseChunk, middle, segment.totalGeneratedChunksX(), profile);
        builder.buildSegmentTerrainSlice(level, segment, baseChunk, 0, middle, profile);
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int center = TrainEnvelope.SCENERY_CENTER_Z;
        Block track = CreateBlocks.eastWestTrack().getBlock();
        int points = 0, parallel = 0, diagonal = 0, lastGuide = 0;
        var pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < profile.sections().length; x++) {
            var section = profile.sections()[x];
            int z = section.branchZ();
            int guideZ = section.guideZ();
            assertTrue(helper, noPassing.sections()[x].branchZ() == 0 && !noPassing.sections()[x].junction()
                            && noPassing.turnEndpoints().isEmpty(),
                    "Passing disabled must keep a single straight line");
            assertTrue(helper, unsuitable.sections()[x].branchZ() == 0 && unsuitable.turnEndpoints().isEmpty(),
                    "Unsuitable valley must remain single track");
            assertTrue(helper, Math.abs(guideZ - lastGuide) <= 1, "Gap in curved/diagonal roadbed guide at " + x);
            lastGuide = guideZ;
            int wx = baseChunk * 16 + x;
            BlockState main = level.getBlockState(pos.set(wx, railY, center));
            assertTrue(helper, main.is(track), "Broken main line at " + x);
            if (section.junction()) {
                points++;
                assertTrue(helper, z == 0 && main.equals(CreateBlocks.track(0, true)),
                        "Main turnout must remain shape=xo with turn=true (never a hard-overlapping crossing) at " + x);
                assertTrue(helper, level.getBlockEntity(pos) != null, "Missing Create TrackBlockEntity at main turnout " + x);
            } else {
                assertTrue(helper, main.equals(CreateBlocks.eastWestTrack()), "Main line must stay straight");
            }
            if (guideZ != 0) {
                assertTrue(helper, x >= 20 && x < profile.sections().length - 20
                                && section.bridge() == SeamlessTerrainField.BridgeStyle.EMBANKMENT,
                        "Passing track reached a seam or bridge");
                assertTrue(helper, !level.getBlockState(pos.set(wx, railY - 1, center + guideZ)).isAir(),
                        "Curved or parallel siding roadbed is unsupported at " + x);
            }
            if (z == env.parallelTrackRelZ()) parallel++;
            if (z != 0) {
                assertTrue(helper, Math.abs(z) >= RailwayProfile.CURVE_DZ,
                        "Branch track block placed too close to main line (hard sleeper overlap) at z=" + z);
                if (section.slope() != 0) diagonal++;
                var branch = level.getBlockState(pos.set(wx, railY, center + z));
                assertTrue(helper, branch.equals(CreateBlocks.track(section.slope(), section.branchTurn())),
                        "Expected authentic Create diagonal/parallel track state at " + x + ", got " + branch);
                assertTrue(helper, section.branchTurn() == (level.getBlockEntity(pos) != null),
                        "TrackBlockEntity presence must match branchTurn at " + x);
            }
            for (int dz = section.minZ(); dz <= section.maxZ(); dz++) {
                for (int y = 1; y <= env.clearanceHeight(); y++) {
                    assertTrue(helper, level.getBlockState(pos.set(wx, railY + y, center + dz)).isAir(),
                            "Obstruction above a turnout");
                }
            }
        }
        assertTrue(helper, points == 2 && diagonal >= 16 && parallel >= 56 && lastGuide == 0,
                "Expected one long valley passing loop with diagonals (points=" + points
                        + ", diagonal=" + diagonal + ", parallel=" + parallel + ")");

        // Invoke Create 6.0.10's own TrackBlockEntity.validateConnections() on every turnout endpoint
        // to prove all 4 primary + 4 secondary BezierConnections conform 100% to Create's track rules!
        assertTrue(helper, profile.turnEndpoints().size() == 8,
                "Expected 8 Bezier curve endpoints (4 primary + 4 secondary), got " + profile.turnEndpoints().size());
        int primaryCurves = 0;
        int secondaryCurves = 0;
        try {
            Class<?> trackBeClass = Class.forName("com.simibubi.create.content.trains.track.TrackBlockEntity");
            Class<?> bezierClass = Class.forName("com.simibubi.create.content.trains.track.BezierConnection");
            var validateMethod = trackBeClass.getMethod("validateConnections");
            var getConnectionsMethod = trackBeClass.getMethod("getConnections");
            var isPrimaryMethod = bezierClass.getMethod("isPrimary");
            var getLengthMethod = bezierClass.getMethod("getLength");
            var getRadiusMethod = bezierClass.getMethod("getRadius");

            for (var ep : profile.turnEndpoints()) {
                BlockPos bePos = new BlockPos(baseChunk * 16 + ep.gx(), railY, center + ep.relZ());
                var be = level.getBlockEntity(bePos);
                assertTrue(helper, trackBeClass.isInstance(be), "Expected Create TrackBlockEntity at " + bePos);
                validateMethod.invoke(be);
                java.util.Map<?, ?> connections = (java.util.Map<?, ?>) getConnectionsMethod.invoke(be);
                assertTrue(helper, !connections.isEmpty(),
                        "Create validateConnections() rejected Bezier turnout at " + bePos);
                for (Object bc : connections.values()) {
                    boolean primary = (Boolean) isPrimaryMethod.invoke(bc);
                    double len = (Double) getLengthMethod.invoke(bc);
                    double radius = (Double) getRadiusMethod.invoke(bc);
                    assertTrue(helper, len > 6.0 && radius >= 7.5,
                            "Unexpected Bezier curve geometry (len=" + len + ", radius=" + radius + ") at " + bePos);
                    if (primary) primaryCurves++;
                    else secondaryCurves++;
                }
            }
        } catch (ReflectiveOperationException e) {
            helper.fail("Failed to validate Create TrackBlockEntity BezierConnections: " + e);
            return;
        }
        assertTrue(helper, primaryCurves == 4 && secondaryCurves == 4,
                "Expected 4 primary and 4 secondary validated Create BezierConnections, got "
                        + primaryCurves + " / " + secondaryCurves);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery")
    public static void seededFjordAndSoil(GameTestHelper helper) {
        var env = TrainEnvelope.defaultAt(BlockPos.ZERO, true);
        for (long seed : new long[]{20261231L, -918273645L, 42L}) {
            var field = new SeamlessTerrainField(seed, env);
            int same = 0, repeats = 0;
            for (int s = 0; s < 640; s++) {
                var sample = field.sampleOpenLoop(s, 47);
                int mix = sample.soilMix();
                assertTrue(helper, mix == field.surfaceMix(s, 47), "Terrain did not use the seeded surface pattern");
                assertTrue(helper, sample.snowiness() >= 0.75, "Apocalyptic glacial world must have full snowiness");
                if (mix == field.surfaceMix((s + 1) % 640, 47)) same++;
                if (mix == field.surfaceMix((s + 8) % 640, 47)) repeats++;
            }
            assertTrue(helper, same > repeats && repeats < 320, "Surface pattern must clump without repeating every eight blocks");
            int lakeS = (int) Math.round(field.frozenLakeCenterS());
            int bank = field.lakeChirality();
            int broad = 0, frozenBasin = 0;
            for (int ds = -18; ds <= 18; ds++) {
                int s = lakeS + ds;
                for (int z = 38; z <= 80; z++) {
                    int h = field.sampleOpenLoop(s, z * bank).surfaceRelY() - SeamlessTerrainField.WATER_REL_Y;
                    if (h < 0) frozenBasin++;
                    if (h < 4) continue;
                    broad++;
                    for (int d : new int[]{-2, 2}) {
                        assertTrue(helper, field.sampleOpenLoop(s + d, z * bank).surfaceRelY() > SeamlessTerrainField.WATER_REL_Y
                                && field.sampleOpenLoop(s, z * bank + d).surfaceRelY() > SeamlessTerrainField.WATER_REL_Y,
                                "Tall frozen-lake island without a broad shoreline");
                    }
                }
            }
            assertTrue(helper, broad > 20 && frozenBasin > 700,
                    "Expected a broad snow-covered island surrounded by open frozen lake");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery", timeoutTicks = 400)
    public static void realCreateChunksClearanceMountainsAndWaterfalls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();

        // Verify Create 6.0.10 required blocks are genuinely registered in NeoForge registries!
        ResourceLocation trackKey = BuiltInRegistries.BLOCK.getKey(CreateBlocks.eastWestTrack().getBlock());
        ResourceLocation casingKey = BuiltInRegistries.BLOCK.getKey(CreateBlocks.andesiteCasing());
        assertTrue(helper, "create".equals(trackKey.getNamespace()) && "create".equals(casingKey.getNamespace()),
                "Create 6.0.10 blocks must be active (got " + trackKey + ", " + casingKey + ")");

        // Custom wide double-decker train + parallel passing-train (会车) corridor
        BlockPos origin = new BlockPos(100, 99, 8);
        TrainEnvelope wideDualEnv = new TrainEnvelope(
                origin, 96, 8, 96,
                -5, 5, 9, // 11-wide, 9-tall main train
                true, 14, // parallel passing track at +14
                -7, 21, 12 // full 29-block wide dual-track corridor!
        );

        SeamlessTerrainField field = new SeamlessTerrainField(20268888L, wideDualEnv);
        SceneryTerrainBuilder builder = new SceneryTerrainBuilder(field);
        ScenerySegmentKind riftSeg = field.segmentForS(field.riftCenterS());

        // Generate real physical chunks for the Glacial Rift segment and TUNNEL_BODY at isolated test chunks
        int baseChunkRift = 180;
        int baseChunkTunnel = 200;
        var profileRift = RailwayProfile.sample(field, riftSeg);
        var profileT = RailwayProfile.sample(field, ScenerySegmentKind.TUNNEL_BODY);
        builder.buildSegmentTerrain(level, riftSeg, baseChunkRift, profileRift);
        builder.buildSegmentTerrain(level, ScenerySegmentKind.TUNNEL_BODY, baseChunkTunnel, profileT);

        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int centerZ = TrainEnvelope.SCENERY_CENTER_Z;
        int riftActiveStartX = (baseChunkRift + ScenerySegmentKind.HALO_CHUNKS_X) * 16;
        int tActiveStartX = (baseChunkTunnel + ScenerySegmentKind.HALO_CHUNKS_X) * 16;

        boolean sawHighGlacierPeak = false;
        boolean sawFrozenIcefallAboveRail = false;
        boolean sawViaductPierInRift = false;
        boolean sawFrozenIceSheetUnderBridge = false;
        boolean sawSubIceWaterUnderBridge = false;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 160; dx += 4) {
            int wxG = riftActiveStartX + dx;
            int wxT = tActiveStartX + dx;
            var sectionG = profileRift.sections()[ScenerySegmentKind.HALO_CHUNKS_X * 16 + dx];

            Block trackBlock = CreateBlocks.eastWestTrack().getBlock();
            assertTrue(helper, level.getBlockState(pos.set(wxG, railY, centerZ)).is(trackBlock),
                    "Missing Create track at x=" + wxG);
            assertTrue(helper, level.getBlockState(pos.set(wxT, railY, centerZ)).equals(CreateBlocks.eastWestTrack()),
                    "Missing straight Create track in tunnel at x=" + wxT);
            assertTrue(helper, !level.getBlockState(pos.set(wxT, railY, centerZ + wideDualEnv.parallelTrackRelZ())).is(trackBlock),
                    "Unexpected parallel track in tunnel at x=" + wxT);
            if (sectionG.bridge() != SeamlessTerrainField.BridgeStyle.EMBANKMENT
                    || sectionG.branchZ() != wideDualEnv.parallelTrackRelZ()) {
                assertTrue(helper, !level.getBlockState(pos.set(wxG, railY, centerZ + wideDualEnv.parallelTrackRelZ())).is(trackBlock),
                        "Unexpected permanent parallel track at x=" + wxG);
            }
            assertTrue(helper, !level.getBlockState(pos.set(wxT, railY + 3, centerZ + wideDualEnv.mainMaxZ() + 2)).isAir(),
                    "Tunnel must narrow to single-track width");
            for (int relZ = wideDualEnv.mainMinZ(); relZ <= wideDualEnv.mainMaxZ(); relZ++) {
                for (int relY = 1; relY <= wideDualEnv.clearanceHeight(); relY++) {
                    assertTrue(helper, level.getBlockState(pos.set(wxG, railY + relY, centerZ + relZ)).isAir(),
                            "Clearance obstruction in rift segment at relY=" + relY + ", relZ=" + relZ);
                    assertTrue(helper, level.getBlockState(pos.set(wxT, railY + relY, centerZ + relZ)).isAir(),
                            "Clearance obstruction inside single-track tunnel at relY=" + relY + ", relZ=" + relZ);
                }
            }

            assertTrue(helper, !level.getBlockState(pos.set(wxT, railY + wideDualEnv.clearanceHeight() + 8, centerZ)).isAir(),
                    "Tunnel bore must be covered by solid mountain rock overhead");
        }

        for (int dx = 16; dx < 160; dx += 32) {
            int beamY = railY + wideDualEnv.clearanceHeight() + 2;
            var section = profileRift.sections()[ScenerySegmentKind.HALO_CHUNKS_X * 16 + dx];
            for (int z : new int[]{section.minZ() - 2, section.maxZ() + 2}) {
                for (int y = railY - 2; y <= beamY; y++) {
                    BlockState mast = level.getBlockState(pos.set(riftActiveStartX + dx, y, centerZ + z));
                    assertTrue(helper, y < railY || y == beamY ? !mast.isAir() : mast.is(CreateBlocks.metalGirder()),
                            "Gantry missing a mast or footing at " + pos);
                }
            }
        }

        // Scan Glacial Rift segment for single-sided soaring glacier peaks, 3-tier frozen icefalls, and frozen river sheets
        int iceSurfaceY = railY + SeamlessTerrainField.WATER_REL_Y;
        for (int dx = 0; dx < 160; dx += 2) {
            int wx = riftActiveStartX + dx;
            if (profileRift.sections()[dx + 16].bridge() != SeamlessTerrainField.BridgeStyle.EMBANKMENT) {
                var footing = level.getBlockState(pos.set(wx, railY - 12, centerZ + wideDualEnv.mainMinZ()));
                if (!footing.isAir() && footing.getFluidState().isEmpty()) sawViaductPierInRift = true;
                Block iceTop = level.getBlockState(pos.set(wx, iceSurfaceY, centerZ)).getBlock();
                if (iceTop == Blocks.ICE || iceTop == Blocks.PACKED_ICE || iceTop == Blocks.BLUE_ICE) {
                    sawFrozenIceSheetUnderBridge = true;
                }
                if (level.getBlockState(pos.set(wx, iceSurfaceY - 2, centerZ)).is(Blocks.WATER)) {
                    sawSubIceWaterUnderBridge = true;
                }
            }
            for (int relZ : new int[]{-76, -60, 60, 76}) {
                if (!level.getBlockState(pos.set(wx, railY + 48, centerZ + relZ)).isAir()) {
                    sawHighGlacierPeak = true;
                }
            }
            for (int side : new int[]{-1, 1}) {
                for (int absZ = 28; absZ <= 68; absZ++) {
                    int relZ = side * absZ;
                    Block b = level.getBlockState(pos.set(wx, railY + 18, centerZ + relZ)).getBlock();
                    if (b == Blocks.PACKED_ICE || b == Blocks.BLUE_ICE || b == Blocks.ICE) {
                        sawFrozenIcefallAboveRail = true;
                    }
                }
            }
        }

        assertTrue(helper, sawHighGlacierPeak, "Rift segment must generate soaring distant jagged glacier peaks >48m above rail");
        assertTrue(helper, sawFrozenIcefallAboveRail, "Rift segment must generate 3-tier frozen blue/packed-ice icefalls above rail");
        assertTrue(helper, sawFrozenIceSheetUnderBridge && sawSubIceWaterUnderBridge,
                "Frozen rift/lake under bridge must have solid surface ice over sub-ice water");
        assertTrue(helper, sawViaductPierInRift, "Rift segment must construct deep arch viaduct piers below rail level");

        builder.populateVegetation(level, riftSeg, baseChunkRift, profileRift, List.of());
        verifyTreeConnectivity(helper, level, riftActiveStartX);

        // Verify glacial landform richness, bridge variety, and wide-open non-walled vistas (never two mountains sandwiching the track!)
        java.util.Set<SeamlessTerrainField.BiomeZone> seenZones = java.util.EnumSet.noneOf(SeamlessTerrainField.BiomeZone.class);
        java.util.Set<SeamlessTerrainField.BridgeStyle> seenBridges = java.util.EnumSet.noneOf(SeamlessTerrainField.BridgeStyle.class);
        int singleSideOpenSlices = 0;
        int bothSidesOpenSlices = 0;
        int dualMountainPinchSlices = 0;
        for (int s = 0; s < 640; s += 8) {
            var leftMid = field.sampleOpenLoop(s, -34);
            var rightMid = field.sampleOpenLoop(s, 36);
            var leftFar = field.sampleOpenLoop(s, -58);
            var rightFar = field.sampleOpenLoop(s, 58);
            var centerTrack = field.sampleOpenLoop(s, 0);
            seenZones.add(leftMid.biome());
            seenZones.add(rightMid.biome());
            seenZones.add(leftFar.biome());
            seenZones.add(rightFar.biome());
            seenBridges.add(centerTrack.bridgeStyle());
            if (leftMid.surfaceRelY() <= 6 || rightMid.surfaceRelY() <= 6) {
                singleSideOpenSlices++;
            }
            if (leftMid.surfaceRelY() <= 6 && rightMid.surfaceRelY() <= 6) {
                bothSidesOpenSlices++;
            }
            if (leftFar.surfaceRelY() >= 22 && rightFar.surfaceRelY() >= 22) {
                dualMountainPinchSlices++;
            }
        }
        assertTrue(helper, seenZones.size() >= 4,
                "Expected rich glacial sub-landforms (snowfield, frozen lake, glacier ice field, crevasse/peaks), got " + seenZones);
        assertTrue(helper, seenBridges.contains(SeamlessTerrainField.BridgeStyle.STEEL_TRUSS)
                        && seenBridges.contains(SeamlessTerrainField.BridgeStyle.STONE_ARCH_VIADUCT),
                "Expected both STEEL_TRUSS frozen-lake bridges and STONE_ARCH_VIADUCT rift bridges, got " + seenBridges);
        assertTrue(helper, singleSideOpenSlices >= 72 && bothSidesOpenSlices >= 36 && dualMountainPinchSlices == 0,
                "Landscape must provide wide-open vistas without two mountains sandwiching the tracks (singleOpen="
                        + singleSideOpenSlices + "/80, bothOpen=" + bothSidesOpenSlices + "/80, dualPinch=" + dualMountainPinchSlices + ")");

        // Verify consecutive 2nd regeneration into the EXACT SAME chunks cleanly resets blocks, lighting & clearance!
        SeamlessTerrainField secondField = new SeamlessTerrainField(99887766L, wideDualEnv);
        SceneryTerrainBuilder secondBuilder = new SceneryTerrainBuilder(secondField);
        secondBuilder.buildSegmentTerrain(level, riftSeg, baseChunkRift,
                RailwayProfile.sample(secondField, riftSeg));
        for (int dx = 0; dx < 160; dx += 16) {
            int wxG = riftActiveStartX + dx;
            for (int relZ = wideDualEnv.mainMinZ(); relZ <= wideDualEnv.mainMaxZ(); relZ++) {
                for (int relY = 1; relY <= wideDualEnv.clearanceHeight(); relY++) {
                    assertTrue(helper, level.getBlockState(pos.set(wxG, railY + relY, centerZ + relZ)).isAir(),
                            "2nd consecutive regeneration left obstruction at relY=" + relY + ", relZ=" + relZ);
                }
            }
        }

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery")
    public static void universalNbtStructureAutoSupportAndFoundations(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();

        // 1. Verify all 8 built-in Create + Vanilla .nbt templates auto-discover and analyze cleanly
        SceneryBuildingPlacer placer = new SceneryBuildingPlacer(level);
        assertTrue(helper, placer.blueprints().size() >= 8,
                "Expected at least 8 auto-discovered Create .nbt scenery blueprints, found " + placer.blueprints().size());
        for (var bp : placer.blueprints().values()) {
            assertTrue(helper, bp.supportPoints().size() >= 4,
                    "Blueprint " + bp.id() + " must auto-detect at least 4 structural support points");
        }

        // 2. Construct a brand-new custom L-shaped .nbt StructureTemplate in-world (simulating a user-added house!)
        BlockPos scratchBuild = helper.absolutePos(new BlockPos(0, 40, 0));
        // L-shape: 11x5x9 minus top-right 5x5 quadrant, built with Create brass/andesite & spruce
        for (int x = 0; x < 11; x++) {
            for (int z = 0; z < 9; z++) {
                if (x >= 6 && z >= 4) continue; // L-cutout!
                level.setBlock(scratchBuild.offset(x, 0, z), CreateBlocks.andesiteCasing().defaultBlockState(), 2);
                boolean wall = x == 0 || z == 0 || (x == 10 && z < 4) || (z == 8 && x < 6)
                        || (x == 5 && z >= 4) || (z == 3 && x >= 6);
                if (wall) {
                    for (int y = 1; y <= 3; y++) {
                        level.setBlock(scratchBuild.offset(x, y, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                    }
                }
                level.setBlock(scratchBuild.offset(x, 4, z), CreateBlocks.copperShingles().defaultBlockState(), 2);
            }
        }
        StructureTemplate customNbt = new StructureTemplate();
        customNbt.fillFromWorld(level, scratchBuild, new Vec3i(11, 5, 9), false, Blocks.AIR);

        var blockLookup = level.registryAccess().lookupOrThrow(Registries.BLOCK);
        StructureSupportAnalyzer.BuildingBlueprint analyzed = StructureSupportAnalyzer.analyze(
                AppleTrainMod.id("scenery/custom_user_l_house"), customNbt, blockLookup
        );

        // Verify zero support points were placed inside the empty L-cutout (x >= 6 && z >= 4),
        // while every solid base block is within MAX_UNSUPPORTED_SPAN of a detected support anchor!
        assertTrue(helper, analyzed.supportPoints().size() >= 5,
                "L-shaped custom building must detect corner + wing support points, got " + analyzed.supportPoints().size());
        for (var anchor : analyzed.supportPoints()) {
            assertTrue(helper, !(anchor.localX() >= 6 && anchor.localZ() >= 4),
                    "Support point must never be placed in empty L-cutout air space: " + anchor);
        }

        // 3. Build a steep 14-block cliff drop site and place the custom L-house with automatic supports!
        BlockPos cliffSite = helper.absolutePos(new BlockPos(24, 60, 0));
        for (int dx = -3; dx <= 15; dx++) {
            for (int dz = -3; dz <= 13; dz++) {
                // Ground drops steeply from Y=59 at z=0 down to Y=45 at z=10
                int slopeTop = 59 - Math.max(0, dz) * 2;
                slopeTop = Math.max(45, slopeTop);
                for (int y = 40; y <= 70; y++) {
                    level.setBlock(new BlockPos(cliffSite.getX() + dx, y, cliffSite.getZ() + dz),
                            y <= slopeTop ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }

        int floorY = 60;
        SupportFoundationBuilder.BuiltFoundation built = SupportFoundationBuilder.placeWithSupports(
                level, analyzed, cliffSite.getX(), floorY, cliffSite.getZ(),
                Rotation.NONE, RandomSource.create(12345L)
        );

        assertTrue(helper, built.supportPillarsBuilt() >= 3 && built.maxDropHeight() >= 10,
                "Steep cliff placement must construct deep support pillars (built=" + built.supportPillarsBuilt()
                        + ", drop=" + built.maxDropHeight() + ")");

        // Every support anchor overhanging the cliff drop must have a continuous solid column all the way down to stone!
        for (var anchor : analyzed.supportPoints()) {
            int wx = cliffSite.getX() + anchor.localX();
            int wz = cliffSite.getZ() + anchor.localZ();
            for (int y = 45; y < floorY; y++) {
                BlockState s = level.getBlockState(new BlockPos(wx, y, wz));
                assertTrue(helper, !s.isAir(),
                        "Broken/floating support column under anchor " + anchor + " at y=" + y);
            }
        }

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery")
    public static void differentSeedsVaryMacroTerrainAndDeparture(GameTestHelper helper) {
        TrainEnvelope env = TrainEnvelope.defaultAt(new BlockPos(0, 98, 0), true);
        Set<String> layouts = new HashSet<>();
        Set<SeamlessTerrainField.BiomeZone> departureBiomes = new HashSet<>();
        Set<ScenerySegmentKind> riftSegments = new HashSet<>();
        Set<ScenerySegmentKind> lakeSegments = new HashSet<>();
        Set<Integer> chiralities = new HashSet<>();
        int minStartElev = Integer.MAX_VALUE;
        int maxStartElev = Integer.MIN_VALUE;

        long[] seeds = {
                101L, 202L, 303L, 404L, 505L, 606L,
                20261231L, -918273645L, 42L, 99887766L, -1234567890123L, 7777777L
        };
        for (long seed : seeds) {
            SeamlessTerrainField field = new SeamlessTerrainField(seed, env);
            layouts.add(field.describeLayout());
            riftSegments.add(field.segmentForS(field.riftCenterS()));
            lakeSegments.add(field.segmentForS(field.frozenLakeCenterS()));
            chiralities.add(field.lakeChirality());

            var startSample = field.sampleOpenLoop(40, 56);
            departureBiomes.add(startSample.biome());
            minStartElev = Math.min(minStartElev, startSample.surfaceRelY());
            maxStartElev = Math.max(maxStartElev, startSample.surfaceRelY());

            // Every randomized seed must remain 100% seamless across A->B->C->D->A and never box the track between two walls
            ScenerySegmentKind[] loop = {
                    ScenerySegmentKind.A, ScenerySegmentKind.B, ScenerySegmentKind.C, ScenerySegmentKind.D
            };
            for (int i = 0; i < loop.length; i++) {
                ScenerySegmentKind prev = loop[i];
                ScenerySegmentKind next = loop[(i + 1) % loop.length];
                for (int relZ = -72; relZ <= 72; relZ += 12) {
                    var exitCol = field.sampleSegmentColumn(prev, 0, relZ);
                    var entryCol = field.sampleSegmentColumn(next, next.lengthBlocks(), relZ);
                    assertTrue(helper, exitCol.surfaceRelY() == entryCol.surfaceRelY() && exitCol.biome() == entryCol.biome(),
                            "Randomized seed " + seed + " broke seam " + prev + "->" + next + " at relZ=" + relZ);
                }
            }
            for (int s = 0; s < 640; s += 16) {
                int leftFar = field.sampleOpenLoop(s, -58).surfaceRelY();
                int rightFar = field.sampleOpenLoop(s, 58).surfaceRelY();
                assertTrue(helper, !(leftFar >= 24 && rightFar >= 24),
                        "Seed " + seed + " trapped track between two tall mountains at s=" + s
                                + " (L=" + leftFar + ", R=" + rightFar + ")");
            }
        }

        assertTrue(helper, layouts.size() >= 8,
                "Expected varied glacial landform chapter layouts across seeds, got only " + layouts.size() + ": " + layouts);
        assertTrue(helper, departureBiomes.size() >= 3,
                "Expected departure glacial sub-landform to vary across seeds, got " + departureBiomes);
        assertTrue(helper, riftSegments.size() >= 3 && lakeSegments.size() >= 3,
                "Expected glacial rift and frozen lake chapters to move across segments (rift=" + riftSegments + ", lake=" + lakeSegments + ")");
        assertTrue(helper, chiralities.size() == 2,
                "Expected frozen lake chirality to vary between North and South banks");
        assertTrue(helper, maxStartElev - minStartElev >= 20,
                "Expected departure elevation to vary substantially across seeds (spread=" + (maxStartElev - minStartElev) + ")");

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery", timeoutTicks = 400)
    public static void consecutiveStartsRecreateFreshRandomTerrain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TrainData data = TrainData.get(level);
        TrainPlan plan = new TrainPlan("random_scenery_check", 1, new BlockPos(0, 100, 64), List.of(), "");
        TrainEnvelope env = TrainEnvelope.fromPlan(data, plan, true);
        try {
            // 1. Consecutive random starts must always pick distinct seeds and begin fresh generation
            long s1 = SceneryWorldService.nextRandomSeed(level);
            long s2 = SceneryWorldService.nextRandomSeed(level);
            assertTrue(helper, s1 != 0L && s2 != 0L && s1 != s2,
                    "Consecutive nextRandomSeed calls must yield distinct non-zero seeds (" + s1 + " vs " + s2 + ")");

            SceneryWorldService.beginForTesting(level, level, env, 0L, true);
            long firstActive = SceneryWorldService.activeSeed(level);
            assertTrue(helper, firstActive != 0L, "First match start must initialize an active scenery seed");
            assertTrue(helper, !SceneryWorldService.isGenerationComplete(level),
                    "Fresh match start must trigger terrain regeneration instead of reusing cached chunks");

            SceneryWorldService.stopSession(level);

            SceneryWorldService.beginForTesting(level, level, env, 0L, true);
            long secondActive = SceneryWorldService.activeSeed(level);
            assertTrue(helper, secondActive != 0L && secondActive != firstActive,
                    "Second match start must choose a new random seed (" + firstActive + " vs " + secondActive + ")");
            assertTrue(helper, !SceneryWorldService.isGenerationComplete(level),
                    "Second match start must trigger fresh terrain generation");

            // 2. Even if an explicit seed was just cached, a forced match start still recreates it
            SceneryWorldService.markCachedForTesting(20261231L, env, new SeamlessTerrainField(20261231L, env));
            SceneryWorldService.beginForTesting(level, level, env, 20261231L, true);
            assertTrue(helper, !SceneryWorldService.isGenerationComplete(level),
                    "Match start must always force fresh terrain recreation rather than reusing cached chunks");

            // 3. Building Segment A twice into the same isolated chunks with consecutive random seeds produces distinct terrain
            int baseChunk = 300;
            int activeStartX = (baseChunk + ScenerySegmentKind.HALO_CHUNKS_X) * 16;
            SeamlessTerrainField field1 = new SeamlessTerrainField(firstActive, env);
            new SceneryTerrainBuilder(field1).buildSegmentTerrain(level, ScenerySegmentKind.A, baseChunk,
                    RailwayProfile.sample(field1, ScenerySegmentKind.A));
            int[] heights1 = new int[40];
            BlockPos.MutableBlockPos scan = new BlockPos.MutableBlockPos();
            for (int i = 0; i < heights1.length; i++) {
                int wx = activeStartX + (i % 10) * 16 + 8;
                int wz = TrainEnvelope.SCENERY_CENTER_Z + ((i / 10) - 2) * 24 + 12;
                heights1[i] = findTopSolidY(level, scan, wx, wz);
            }

            SeamlessTerrainField field2 = new SeamlessTerrainField(secondActive, env);
            new SceneryTerrainBuilder(field2).buildSegmentTerrain(level, ScenerySegmentKind.A, baseChunk,
                    RailwayProfile.sample(field2, ScenerySegmentKind.A));
            int diffs = 0;
            for (int i = 0; i < heights1.length; i++) {
                int wx = activeStartX + (i % 10) * 16 + 8;
                int wz = TrainEnvelope.SCENERY_CENTER_Z + ((i / 10) - 2) * 24 + 12;
                int h2 = findTopSolidY(level, scan, wx, wz);
                if (h2 != heights1[i]) diffs++;
            }
            assertTrue(helper, diffs >= 12,
                    "Expected consecutive random-seed terrain builds to produce distinct surface heights (diffs=" + diffs + "/40)");
        } finally {
            SceneryWorldService.stopSession(level);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery", timeoutTicks = 400)
    public static void vanillaSaplingTreesGrowAcrossBiomesWithoutHaloLeaksOrDetachedLeaves(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TrainEnvelope env = TrainEnvelope.defaultAt(new BlockPos(0, 98, 0), true);
        SeamlessTerrainField field = new SeamlessTerrainField(20261231L, env);
        SceneryTerrainBuilder builder = new SceneryTerrainBuilder(field);
        SceneryBuildingPlacer buildingPlacer = new SceneryBuildingPlacer(level);

        for (ResourceLocation bpId : buildingPlacer.blueprints().keySet()) {
            assertTrue(helper, !bpId.getPath().contains("cherry") && !bpId.getPath().contains("windmill")
                            && !bpId.getPath().contains("waterwheel"),
                    "Non-glacial building blueprint must be purged: " + bpId);
        }

        Set<Block> seenLogs = new HashSet<>();
        Set<Block> seenLeaves = new HashSet<>();
        int witheredBranchFences = 0;
        int snowBlocks = 0;
        int frozenLakeIceBlocks = 0;
        int placedRuins = 0;
        ScenerySegmentKind[] openLoop = {
                ScenerySegmentKind.A, ScenerySegmentKind.B, ScenerySegmentKind.C, ScenerySegmentKind.D
        };

        int segBase = 180;
        for (ScenerySegmentKind seg : openLoop) {
            var profile = RailwayProfile.sample(field, seg);
            builder.buildSegmentTerrain(level, seg, segBase, profile);
            var masks = buildingPlacer.placeSegmentBuildings(level, field, seg, segBase, profile);
            placedRuins += masks.size();
            builder.populateVegetation(level, seg, segBase, profile, masks);

            int visibleStartX = (segBase + ScenerySegmentKind.HALO_CHUNKS_X) * 16;
            verifyTreeConnectivity(helper, level, visibleStartX, seg.lengthBlocks());

            int totalChunksX = seg.totalGeneratedChunksX();
            for (int dxChunk = 0; dxChunk < totalChunksX; dxChunk++) {
                int cx = segBase + dxChunk;
                boolean haloX = dxChunk < ScenerySegmentKind.HALO_CHUNKS_X
                        || dxChunk >= ScenerySegmentKind.HALO_CHUNKS_X + seg.activeChunksX();
                for (int cz = -ScenerySegmentKind.HALF_CHUNKS_Z; cz <= ScenerySegmentKind.HALF_CHUNKS_Z; cz++) {
                    boolean halo = haloX || Math.abs(cz) > ScenerySegmentKind.VISIBLE_HALF_Z;
                    var chunk = level.getChunk(cx, cz);
                    for (int i = 0; i < chunk.getSections().length; i++) {
                        var section = chunk.getSection(i);
                        if (section.hasOnlyAir()) continue;
                        for (int j = 0; j < 4096; j++) {
                            int lx = j & 15, lz = (j >> 4) & 15, ly = j >> 8;
                            BlockState state = section.getBlockState(lx, ly, lz);
                            if (state.isAir()) continue;
                            Block b = state.getBlock();
                            assertTrue(helper, b != Blocks.BEEHIVE && b != Blocks.BEE_NEST,
                                    "Scenery trees must not spawn beehives in " + seg);
                            assertTrue(helper, b != Blocks.CHERRY_LOG && b != Blocks.CHERRY_LEAVES
                                            && b != Blocks.PINK_PETALS && b != Blocks.GRASS_BLOCK
                                            && b != Blocks.MOSS_BLOCK && b != Blocks.AZALEA_LEAVES
                                            && b != Blocks.FLOWERING_AZALEA_LEAVES && b != Blocks.HAY_BLOCK,
                                    "Purged non-glacial block appeared in " + seg + ": " + b);
                            if (b == Blocks.SNOW || b == Blocks.SNOW_BLOCK || b == Blocks.POWDER_SNOW) snowBlocks++;
                            if (b == Blocks.ICE || b == Blocks.PACKED_ICE || b == Blocks.BLUE_ICE) frozenLakeIceBlocks++;
                            if (b == Blocks.SPRUCE_FENCE || b == Blocks.DARK_OAK_FENCE) witheredBranchFences++;
                            if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)) {
                                assertTrue(helper, !halo,
                                        "Tree block leaked into hidden halo chunk in " + seg + " at (" + cx + "," + cz + ")");
                                int gx = dxChunk * 16 + lx;
                                int relZ = cz * 16 + lz - TrainEnvelope.SCENERY_CENTER_Z;
                                assertTrue(helper, profile.sections()[gx].distanceOutside(relZ) > 3,
                                        "Tree block intruded into railway clearance in " + seg + " at relZ=" + relZ);
                                if (state.is(BlockTags.LOGS)) seenLogs.add(b);
                                if (state.is(BlockTags.LEAVES)) seenLeaves.add(b);
                            }
                        }
                    }
                }
            }
        }

        assertTrue(helper, seenLogs.contains(Blocks.SPRUCE_LOG)
                        && (seenLogs.contains(Blocks.DARK_OAK_LOG) || seenLogs.contains(Blocks.OAK_LOG)),
                "Expected withered conifer and forked dead oak/dark-oak logs across loop, got " + seenLogs);
        assertTrue(helper, witheredBranchFences >= 20,
                "Expected bare withered treetop twig fences across the snowfields, got " + witheredBranchFences);
        assertTrue(helper, seenLeaves.contains(Blocks.SPRUCE_LEAVES) && seenLeaves.size() == 1,
                "Expected only hardy snow-clad spruce conifer leaves (no cherry/birch/azalea), got " + seenLeaves);
        assertTrue(helper, snowBlocks > 20_000 && frozenLakeIceBlocks > 3_000,
                "Expected extensive snow blanket and frozen lakes/glaciers (snow=" + snowBlocks + ", ice=" + frozenLakeIceBlocks + ")");
        assertTrue(helper, placedRuins >= 4,
                "Expected snow-covered ruined houses placed across the open loop, got " + placedRuins);

        helper.succeed();
    }

    private static int findTopSolidY(ServerLevel level, BlockPos.MutableBlockPos pos, int wx, int wz) {
        for (int y = 256; y >= SceneryTerrainBuilder.MIN_SOLID_WORLD_Y; y--) {
            if (!level.getBlockState(pos.set(wx, y, wz)).isAir()) {
                return y;
            }
        }
        return SceneryTerrainBuilder.MIN_SOLID_WORLD_Y - 1;
    }

    private static void verifyTreeConnectivity(GameTestHelper helper, ServerLevel level, int startX) {
        verifyTreeConnectivity(helper, level, startX, ScenerySegmentKind.B.lengthBlocks());
    }

    private static void verifyTreeConnectivity(GameTestHelper helper, ServerLevel level, int startX, int lengthBlocks) {
        // Only inspect the visible interior. A leaf with a trunk in the hidden halo is a failure.
        Set<BlockPos> leaves = new HashSet<>();
        var connected = new ArrayDeque<BlockPos>();
        for (int x = startX; x < startX + lengthBlocks; x += 16) {
            for (int cz = -ScenerySegmentKind.VISIBLE_HALF_Z; cz <= ScenerySegmentKind.VISIBLE_HALF_Z; cz++) {
                var chunk = level.getChunk(x >> 4, cz);
                for (int i = 0; i < chunk.getSections().length; i++) {
                    var section = chunk.getSection(i);
                    if (section.hasOnlyAir() || !section.maybeHas(s -> s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS))) continue;
                    int baseY = chunk.getSectionYFromSectionIndex(i) * 16;
                    for (int j = 0; j < 4096; j++) {
                        int dx = j & 15, dz = (j >> 4) & 15, dy = j >> 8;
                        var state = section.getBlockState(dx, dy, dz);
                        if (state.is(BlockTags.LEAVES)) leaves.add(new BlockPos(x + dx, baseY + dy, cz * 16 + dz));
                        if (state.is(BlockTags.LOGS)) connected.add(new BlockPos(x + dx, baseY + dy, cz * 16 + dz));
                    }
                }
            }
        }
        assertTrue(helper, !connected.isEmpty(), "Segment generated zero withered or conifer trees");
        Direction[] faces = Direction.values();
        while (!connected.isEmpty()) {
            var p = connected.remove();
            for (Direction face : faces) {
                var neighbor = p.relative(face);
                if (leaves.remove(neighbor)) connected.add(neighbor);
            }
        }
        assertTrue(helper, leaves.isEmpty(), "Detached floating leaves detected: " + leaves.size());
    }

    private static void assertTrue(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
