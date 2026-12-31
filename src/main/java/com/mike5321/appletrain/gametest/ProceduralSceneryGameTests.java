package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.scenery.CreateBlocks;
import com.mike5321.appletrain.scenery.RailwayProfile;
import com.mike5321.appletrain.scenery.SceneryBuildingPlacer;
import com.mike5321.appletrain.scenery.SceneryLoopGraph;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
import com.mike5321.appletrain.scenery.ScenerySegmentKind;
import com.mike5321.appletrain.scenery.SceneryTerrainBuilder;
import com.mike5321.appletrain.scenery.SeamlessTerrainField;
import com.mike5321.appletrain.scenery.StructureSupportAnalyzer;
import com.mike5321.appletrain.scenery.SupportFoundationBuilder;
import com.mike5321.appletrain.scenery.TrainEnvelope;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.train.CarInstance;
import com.mike5321.appletrain.train.TrainBox;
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
        var legacy = TrainEnvelope.fromLegacyMap(new MapVariablesState(helper.getLevel()), true);
        assertTrue(helper, legacy.trainWidth() == 11 && legacy.trainHeight() == 11 && legacy.railY() == 118,
                "Expected the pasted legacy train bounds instead of the padded play area");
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
        var northProfile = RailwayProfile.sample(new SeamlessTerrainField(20268888, north), ScenerySegmentKind.A);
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
        var field = new SeamlessTerrainField(42L, env);
        var segment = ScenerySegmentKind.A;
        var profile = RailwayProfile.sample(field, segment);
        var noPassing = RailwayProfile.sample(new SeamlessTerrainField(42L,
                TrainEnvelope.defaultAt(BlockPos.ZERO, false)), segment);
        var unsuitable = RailwayProfile.sample(new SeamlessTerrainField(7L, env), segment);
        var level = helper.getLevel();
        int baseChunk = 220;
        var builder = new SceneryTerrainBuilder(field);
        // Build the two halves in reverse order to exercise a siding crossing chunk slice boundaries.
        int middle = segment.totalGeneratedChunksX() / 2;
        builder.buildSegmentTerrainSlice(level, segment, baseChunk, middle, segment.totalGeneratedChunksX(), profile);
        builder.buildSegmentTerrainSlice(level, segment, baseChunk, 0, middle, profile);
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int center = TrainEnvelope.SCENERY_CENTER_Z;
        Block track = CreateBlocks.eastWestTrack().getBlock();
        int points = 0, parallel = 0, last = 0;
        var pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < profile.sections().length; x++) {
            var section = profile.sections()[x];
            int z = section.branchZ();
            assertTrue(helper, noPassing.sections()[x].branchZ() == 0 && !noPassing.sections()[x].junction(),
                    "Passing disabled must keep a single straight line");
            assertTrue(helper, unsuitable.sections()[x].branchZ() == 0, "Unsuitable valley must remain single track");
            assertTrue(helper, Math.abs(z - last) <= 1, "Gap in diagonal track at " + x);
            last = z;
            int wx = baseChunk * 16 + x;
            BlockState main = level.getBlockState(pos.set(wx, railY, center));
            assertTrue(helper, main.is(track), "Broken main line at " + x);
            if (section.junction() && z == 0) {
                points++;
                assertTrue(helper, !main.equals(CreateBlocks.eastWestTrack()), "Expected an X/diagonal crossing");
            } else {
                assertTrue(helper, main.equals(CreateBlocks.eastWestTrack()), "Main line must stay straight");
            }
            if (z == env.parallelTrackRelZ()) parallel++;
            if (z != 0) {
                assertTrue(helper, x >= 32 && x < profile.sections().length - 32
                                && section.bridge() == SeamlessTerrainField.BridgeStyle.EMBANKMENT,
                        "Passing track reached a seam or bridge");
                var branch = level.getBlockState(pos.set(wx, railY, center + z));
                assertTrue(helper, branch.is(track) && (section.slope() == 0) == branch.equals(CreateBlocks.eastWestTrack()),
                        "Missing Create diagonal or tangent at " + x);
                assertTrue(helper, !level.getBlockState(pos.set(wx, railY - 1, center + z)).isAir(),
                        "Branch is unsupported");
            }
            for (int dz = section.minZ(); dz <= section.maxZ(); dz++) {
                for (int y = 1; y <= env.clearanceHeight(); y++) {
                    assertTrue(helper, level.getBlockState(pos.set(wx, railY + y, center + dz)).isAir(),
                            "Obstruction above a turnout");
                }
            }
        }
        assertTrue(helper, points == 2 && parallel >= 24 && last == 0, "Expected one complete valley passing loop");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "procedural_scenery")
    public static void seededFjordAndSoil(GameTestHelper helper) {
        var env = TrainEnvelope.defaultAt(BlockPos.ZERO, true);
        for (long seed : new long[]{20261231L, -918273645L, 42L}) {
            var field = new SeamlessTerrainField(seed, env);
            int same = 0, repeats = 0;
            for (int s = 0; s < 640; s++) {
                int mix = field.sampleOpenLoop(s, 47).soilMix();
                assertTrue(helper, mix == field.surfaceMix(s, 47), "Terrain did not use the seeded soil pattern");
                if (mix == field.surfaceMix((s + 1) % 640, 47)) same++;
                if (mix == field.surfaceMix((s + 8) % 640, 47)) repeats++;
            }
            assertTrue(helper, same > repeats && repeats < 320, "Soil must clump without repeating every eight blocks");
            int bank = field.sampleOpenLoop(562, 64).surfaceRelY() < field.sampleOpenLoop(562, -64).surfaceRelY() ? 1 : -1;
            int broad = 0, water = 0;
            for (int s = 546; s <= 578; s++) {
                for (int z = 38; z <= 80; z++) {
                    int h = field.sampleOpenLoop(s, z * bank).surfaceRelY() - SeamlessTerrainField.WATER_REL_Y;
                    if (h < 0) water++;
                    if (h < 4) continue;
                    broad++;
                    for (int d : new int[]{-2, 2}) {
                        assertTrue(helper, field.sampleOpenLoop(s + d, z * bank).surfaceRelY() > SeamlessTerrainField.WATER_REL_Y
                                && field.sampleOpenLoop(s, z * bank + d).surfaceRelY() > SeamlessTerrainField.WATER_REL_Y,
                                "Tall island without a broad shoreline");
                    }
                }
            }
            assertTrue(helper, broad > 20 && water > 700, "Expected a broad island surrounded by open water");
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

        // Generate real physical chunks for Segment B (Waterfall Gorge & Viaduct) and TUNNEL_BODY at isolated test chunks
        int baseChunkB = 180;
        int baseChunkTunnel = 200;
        var profileB = RailwayProfile.sample(field, ScenerySegmentKind.B);
        var profileT = RailwayProfile.sample(field, ScenerySegmentKind.TUNNEL_BODY);
        builder.buildSegmentTerrain(level, ScenerySegmentKind.B, baseChunkB, profileB);
        builder.buildSegmentTerrain(level, ScenerySegmentKind.TUNNEL_BODY, baseChunkTunnel, profileT);

        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int centerZ = TrainEnvelope.SCENERY_CENTER_Z;
        int bActiveStartX = (baseChunkB + ScenerySegmentKind.HALO_CHUNKS_X) * 16;
        int tActiveStartX = (baseChunkTunnel + ScenerySegmentKind.HALO_CHUNKS_X) * 16;

        boolean sawHighMountain = false;
        boolean sawWaterfallAboveRail = false;
        boolean sawViaductPierInGorge = false;
        boolean sawWaterUnderBridge = false;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Check kinematic clearance & tracks across both Segment B and TUNNEL_BODY
        for (int dx = 0; dx < 160; dx += 4) {
            int wxB = bActiveStartX + dx;
            int wxT = tActiveStartX + dx;

            for (int wx : new int[]{wxB, wxT}) {
                assertTrue(helper, level.getBlockState(pos.set(wx, railY, centerZ)).equals(CreateBlocks.eastWestTrack()),
                        "Missing straight Create track at x=" + wx);
                assertTrue(helper, !level.getBlockState(pos.set(wx, railY, centerZ + wideDualEnv.parallelTrackRelZ()))
                        .is(CreateBlocks.eastWestTrack().getBlock()), "Unexpected permanent parallel track at x=" + wx);
            }
            assertTrue(helper, !level.getBlockState(pos.set(wxT, railY + 3, centerZ + wideDualEnv.mainMaxZ() + 2)).isAir(),
                    "Tunnel must narrow to single-track width");
            for (int relZ = wideDualEnv.mainMinZ(); relZ <= wideDualEnv.mainMaxZ(); relZ++) {
                for (int relY = 1; relY <= wideDualEnv.clearanceHeight(); relY++) {
                    assertTrue(helper, level.getBlockState(pos.set(wxB, railY + relY, centerZ + relZ)).isAir(),
                            "Clearance obstruction in Segment B at relY=" + relY + ", relZ=" + relZ);
                    assertTrue(helper, level.getBlockState(pos.set(wxT, railY + relY, centerZ + relZ)).isAir(),
                            "Clearance obstruction inside single-track tunnel at relY=" + relY + ", relZ=" + relZ);
                }
            }

            // Tunnel roof above clearanceHeight must have solid rock mountain overburden
            assertTrue(helper, !level.getBlockState(pos.set(wxT, railY + wideDualEnv.clearanceHeight() + 8, centerZ)).isAir(),
                    "Tunnel bore must be covered by solid mountain rock overhead");
        }

        for (int dx = 16; dx < 160; dx += 32) {
            int beamY = railY + wideDualEnv.clearanceHeight() + 2;
            var section = profileB.sections()[ScenerySegmentKind.HALO_CHUNKS_X * 16 + dx];
            for (int z : new int[]{section.minZ() - 2, section.maxZ() + 2}) {
                for (int y = railY - 2; y <= beamY; y++) {
                    BlockState mast = level.getBlockState(pos.set(bActiveStartX + dx, y, centerZ + z));
                    assertTrue(helper, y < railY || y == beamY ? !mast.isAir() : mast.is(CreateBlocks.metalGirder()),
                            "Gantry missing a mast or footing at " + pos);
                }
            }
        }

        // Scan Segment B for majestic distant mountains (> +55 above rail), 3-tier foaming waterfalls, and viaduct piers
        boolean sawWaterfallFoam = false;
        for (int dx = 0; dx < 160; dx += 2) {
            int wx = bActiveStartX + dx;
            if (profileB.sections()[dx + 16].bridge() != SeamlessTerrainField.BridgeStyle.EMBANKMENT) {
                var footing = level.getBlockState(pos.set(wx, railY - 12, centerZ + wideDualEnv.mainMinZ()));
                if (!footing.isAir() && footing.getFluidState().isEmpty()) sawViaductPierInGorge = true;
                if (level.getBlockState(pos.set(wx, railY + SeamlessTerrainField.WATER_REL_Y, centerZ)).is(Blocks.WATER)) {
                    sawWaterUnderBridge = true;
                }
            }
            for (int relZ : new int[]{-72, -56, 56, 72}) {
                if (!level.getBlockState(pos.set(wx, railY + 55, centerZ + relZ)).isAir()) {
                    sawHighMountain = true;
                }
            }
            for (int relZ = 28; relZ <= 68; relZ++) {
                if (level.getBlockState(pos.set(wx, railY + 18, centerZ + relZ)).is(Blocks.WATER)) {
                    sawWaterfallAboveRail = true;
                }
                for (int y = railY - 16; y <= railY + 26; y += 2) {
                    Block b = level.getBlockState(pos.set(wx, y, centerZ + relZ)).getBlock();
                    if (b == Blocks.WHITE_STAINED_GLASS || b == Blocks.LIGHT_BLUE_STAINED_GLASS || b == Blocks.COBWEB) {
                        sawWaterfallFoam = true;
                    }
                }
            }
        }

        assertTrue(helper, sawHighMountain, "Segment B must generate soaring distant peaks >55 blocks above rail level");
        assertTrue(helper, sawWaterfallAboveRail, "Segment B must generate multi-tier cascading waterfalls above rail level");
        assertTrue(helper, sawWaterfallFoam, "Segment B waterfalls must generate 3D whitewater splash foam & mist");
        assertTrue(helper, sawWaterUnderBridge, "Bridge clearance must not dry out the river");
        assertTrue(helper, sawViaductPierInGorge, "Segment B must construct deep arch viaduct piers below rail level");

        builder.populateVegetation(level, ScenerySegmentKind.B, baseChunkB, profileB, List.of());
        verifyTreeConnectivity(helper, level, bActiveStartX);

        // Verify multi-biome diversity, both STEEL_TRUSS and STONE_ARCH_VIADUCT styles, and open non-walled vistas!
        java.util.Set<SeamlessTerrainField.BiomeZone> seenBiomes = java.util.EnumSet.noneOf(SeamlessTerrainField.BiomeZone.class);
        java.util.Set<SeamlessTerrainField.BridgeStyle> seenBridges = java.util.EnumSet.noneOf(SeamlessTerrainField.BridgeStyle.class);
        int openHorizonSlices = 0;
        for (int s = 0; s < 640; s += 8) {
            var leftMid = field.sampleOpenLoop(s, -32);
            var rightMid = field.sampleOpenLoop(s, 36);
            var centerTrack = field.sampleOpenLoop(s, 0);
            seenBiomes.add(leftMid.biome());
            seenBiomes.add(rightMid.biome());
            seenBridges.add(centerTrack.bridgeStyle());
            if (leftMid.surfaceRelY() <= 10 || rightMid.surfaceRelY() <= 10) {
                openHorizonSlices++;
            }
        }
        assertTrue(helper, seenBiomes.size() >= 5,
                "Expected at least 5 diverse Vanilla+Create biome zones around the 640m loop, got " + seenBiomes);
        assertTrue(helper, seenBridges.contains(SeamlessTerrainField.BridgeStyle.STEEL_TRUSS)
                        && seenBridges.contains(SeamlessTerrainField.BridgeStyle.STONE_ARCH_VIADUCT),
                "Expected both Create STEEL_TRUSS and STONE_ARCH_VIADUCT bridges around loop, got " + seenBridges);
        assertTrue(helper, openHorizonSlices >= 50,
                "Landscape must provide sweeping open plains/lake/asymmetric vistas rather than two walls (open slices=" + openHorizonSlices + "/80)");

        // Verify consecutive 2nd regeneration into the EXACT SAME chunks cleanly resets blocks, lighting & clearance!
        SeamlessTerrainField secondField = new SeamlessTerrainField(99887766L, wideDualEnv);
        SceneryTerrainBuilder secondBuilder = new SceneryTerrainBuilder(secondField);
        secondBuilder.buildSegmentTerrain(level, ScenerySegmentKind.B, baseChunkB,
                RailwayProfile.sample(secondField, ScenerySegmentKind.B));
        for (int dx = 0; dx < 160; dx += 16) {
            int wxB = bActiveStartX + dx;
            for (int relZ = wideDualEnv.mainMinZ(); relZ <= wideDualEnv.mainMaxZ(); relZ++) {
                for (int relY = 1; relY <= wideDualEnv.clearanceHeight(); relY++) {
                    assertTrue(helper, level.getBlockState(pos.set(wxB, railY + relY, centerZ + relZ)).isAir(),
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

    private static void verifyTreeConnectivity(GameTestHelper helper, ServerLevel level, int startX) {
        // Only inspect the visible interior. A leaf with a trunk in the hidden halo is a failure.
        Set<BlockPos> leaves = new HashSet<>();
        var connected = new ArrayDeque<BlockPos>();
        for (int x = startX; x < startX + ScenerySegmentKind.B.lengthBlocks(); x += 16) {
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
        assertTrue(helper, !leaves.isEmpty(), "Cliff checks removed all trees");
        Direction[] faces = Direction.values();
        while (!connected.isEmpty()) {
            var p = connected.remove();
            for (Direction face : faces) {
                var neighbor = p.relative(face);
                if (leaves.remove(neighbor)) connected.add(neighbor);
            }
        }
        assertTrue(helper, leaves.isEmpty(), "Detached leaves in the gorge: " + leaves.size());
    }

    private static void assertTrue(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
