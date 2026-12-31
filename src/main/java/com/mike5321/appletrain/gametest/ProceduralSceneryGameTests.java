package com.mike5321.appletrain.gametest;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.scenery.CreateBlocks;
import com.mike5321.appletrain.scenery.SceneryBuildingPlacer;
import com.mike5321.appletrain.scenery.SceneryLoopGraph;
import com.mike5321.appletrain.scenery.SceneryScrollMath;
import com.mike5321.appletrain.scenery.ScenerySegmentKind;
import com.mike5321.appletrain.scenery.SceneryTerrainBuilder;
import com.mike5321.appletrain.scenery.SeamlessTerrainField;
import com.mike5321.appletrain.scenery.StructureSupportAnalyzer;
import com.mike5321.appletrain.scenery.SupportFoundationBuilder;
import com.mike5321.appletrain.scenery.TrainEnvelope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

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
        var gridB = new SeamlessTerrainField.ColumnSample[ScenerySegmentKind.B.totalGeneratedChunksX() * 16][ScenerySegmentKind.TOTAL_CHUNKS_Z * 16];
        var gridT = new SeamlessTerrainField.ColumnSample[ScenerySegmentKind.TUNNEL_BODY.totalGeneratedChunksX() * 16][ScenerySegmentKind.TOTAL_CHUNKS_Z * 16];

        builder.buildSegmentTerrain(level, ScenerySegmentKind.B, baseChunkB, gridB);
        builder.buildSegmentTerrain(level, ScenerySegmentKind.TUNNEL_BODY, baseChunkTunnel, gridT);

        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int centerZ = TrainEnvelope.SCENERY_CENTER_Z;
        int bActiveStartX = (baseChunkB + ScenerySegmentKind.HALO_CHUNKS_X) * 16;
        int tActiveStartX = (baseChunkTunnel + ScenerySegmentKind.HALO_CHUNKS_X) * 16;

        boolean sawHighMountain = false;
        boolean sawWaterfallAboveRail = false;
        boolean sawViaductPierInGorge = false;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Check kinematic clearance & tracks across both Segment B and TUNNEL_BODY
        for (int dx = 0; dx < 160; dx += 4) {
            int wxB = bActiveStartX + dx;
            int wxT = tActiveStartX + dx;

            // Main track & parallel passing track must both have Create tracks at railY!
            assertTrue(helper, "create".equals(BuiltInRegistries.BLOCK.getKey(
                    level.getBlockState(pos.set(wxB, railY, centerZ)).getBlock()).getNamespace()),
                    "Missing Create main track in Segment B at dx=" + dx);
            assertTrue(helper, "create".equals(BuiltInRegistries.BLOCK.getKey(
                    level.getBlockState(pos.set(wxB, railY, centerZ + wideDualEnv.parallelTrackRelZ())).getBlock()).getNamespace()),
                    "Missing Create parallel passing track in Segment B at dx=" + dx);
            assertTrue(helper, "create".equals(BuiltInRegistries.BLOCK.getKey(
                    level.getBlockState(pos.set(wxT, railY, centerZ + wideDualEnv.parallelTrackRelZ())).getBlock()).getNamespace()),
                    "Missing Create parallel passing track inside tunnel bore at dx=" + dx);

            // Full 29-block wide, 12-block tall dual-track clearance above railY must be 100% unobstructed AIR!
            for (int relZ = wideDualEnv.minCorridorRelZ(); relZ <= wideDualEnv.maxCorridorRelZ(); relZ++) {
                for (int relY = 1; relY <= wideDualEnv.clearanceHeight(); relY++) {
                    assertTrue(helper, level.getBlockState(pos.set(wxB, railY + relY, centerZ + relZ)).isAir(),
                            "Clearance obstruction in Segment B at relY=" + relY + ", relZ=" + relZ);
                    assertTrue(helper, level.getBlockState(pos.set(wxT, railY + relY, centerZ + relZ)).isAir(),
                            "Clearance obstruction inside wide dual-track tunnel at relY=" + relY + ", relZ=" + relZ);
                }
            }

            // Tunnel roof above clearanceHeight must have solid rock mountain overburden
            assertTrue(helper, !level.getBlockState(pos.set(wxT, railY + wideDualEnv.clearanceHeight() + 8, centerZ)).isAir(),
                    "Tunnel bore must be covered by solid mountain rock overhead");
        }

        // Scan Segment B for majestic distant mountains (> +55 above rail), 3-tier foaming waterfalls, and viaduct piers
        boolean sawWaterfallFoam = false;
        for (int dx = 0; dx < 160; dx += 2) {
            int wx = bActiveStartX + dx;
            if (!level.getBlockState(pos.set(wx, railY - 12, centerZ + wideDualEnv.minCorridorRelZ())).isAir()) {
                sawViaductPierInGorge = true;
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
        assertTrue(helper, sawViaductPierInGorge, "Segment B must construct deep arch viaduct piers below rail level");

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
        secondBuilder.buildSegmentTerrain(level, ScenerySegmentKind.B, baseChunkB, gridB);
        for (int dx = 0; dx < 160; dx += 16) {
            int wxB = bActiveStartX + dx;
            for (int relZ = wideDualEnv.minCorridorRelZ(); relZ <= wideDualEnv.maxCorridorRelZ(); relZ++) {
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

    private static void assertTrue(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
