package com.mike5321.appletrain.scenery;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Generates real physical Minecraft + Create blocks into {@code ServerLevel(appletrain:scenery)}
 * chunks for a single {@link ScenerySegmentKind} (including its 1-chunk West/East seam halos):
 * <ul>
 *   <li>Geological rock strata (Create limestone, asurine, ochrum, veridium, crimsite, layered calcite/tuff/deepslate)</li>
 *   <li>Alpine snow caps, glaciers, talus slopes, river gorges, and multi-tier cascading waterfalls</li>
 *   <li>Create dual-track railway roadbed ({@code create:track}), arch viaducts, deep bridge piers, and catenary gantries</li>
 *   <li>Monumental Create tunnel portals, stepped retaining walls, and lit arched railway tunnel bores</li>
 *   <li>Biome-aware coniferous & deciduous forests, mossy boulders, and meadow flora</li>
 * </ul>
 */
public final class SceneryTerrainBuilder {
    private static final int MIN_BUILD_Y = -64;
    private static final int MAX_BUILD_Y = 256;
    private static final BlockState FALLING_WATER = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 8);

    private final SeamlessTerrainField field;
    private final TrainEnvelope env;

    public SceneryTerrainBuilder(SeamlessTerrainField field) {
        this.field = field;
        this.env = field.envelope();
    }

    /**
     * Populates terrain, waterfalls, railway viaduct/roadbed, and tunnel structures across all
     * chunks belonging to {@code segment} starting at {@code regionStartChunkX} in {@code sceneryLevel}.
     */
    public void buildSegmentTerrain(
            ServerLevel sceneryLevel,
            ScenerySegmentKind segment,
            int regionStartChunkX,
            SeamlessTerrainField.ColumnSample[][] sampleGrid
    ) {
        int totalChunksX = segment.totalGeneratedChunksX();
        int minChunkZ = -ScenerySegmentKind.HALF_CHUNKS_Z;
        int maxChunkZ = ScenerySegmentKind.HALF_CHUNKS_Z;

        // Precompute column samples across the entire segment + 1-block neighbor border for slope calculation
        int widthX = totalChunksX * 16;
        int widthZ = ScenerySegmentKind.TOTAL_CHUNKS_Z * 16;
        int minBlockZ = minChunkZ * 16;

        for (int gx = 0; gx < widthX; gx++) {
            int localX = gx - ScenerySegmentKind.HALO_CHUNKS_X * 16;
            for (int gz = 0; gz < widthZ; gz++) {
                int relZ = (minBlockZ + gz) - TrainEnvelope.SCENERY_CENTER_Z;
                sampleGrid[gx][gz] = field.sampleSegmentColumn(segment, localX, relZ);
            }
        }

        // Fill chunk columns directly via LevelChunkSection for fast pre-departure generation
        for (int cx = 0; cx < totalChunksX; cx++) {
            int worldChunkX = regionStartChunkX + cx;
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                LevelChunk chunk = sceneryLevel.getChunk(worldChunkX, cz);
                clearChunkSections(chunk);
                populateChunkTerrain(chunk, segment, cx, cz, widthX, widthZ, minBlockZ, sampleGrid);
                chunk.setUnsaved(true);
            }
        }
    }

    private static void clearChunkSections(LevelChunk chunk) {
        for (LevelChunkSection section : chunk.getSections()) {
            if (section != null && !section.hasOnlyAir()) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            section.setBlockState(x, y, z, Blocks.AIR.defaultBlockState(), false);
                        }
                    }
                }
            }
        }
    }

    private void populateChunkTerrain(
            LevelChunk chunk,
            ScenerySegmentKind segment,
            int relChunkX,
            int chunkZ,
            int widthX,
            int widthZ,
            int minBlockZ,
            SeamlessTerrainField.ColumnSample[][] sampleGrid
    ) {
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int waterWorldY = railY + SeamlessTerrainField.WATER_REL_Y;

        for (int lx = 0; lx < 16; lx++) {
            int gx = relChunkX * 16 + lx;
            int localX = gx - ScenerySegmentKind.HALO_CHUNKS_X * 16;
            for (int lz = 0; lz < 16; lz++) {
                int gz = (chunkZ - (-ScenerySegmentKind.HALF_CHUNKS_Z)) * 16 + lz;
                int worldZ = minBlockZ + gz;
                int relZ = worldZ - TrainEnvelope.SCENERY_CENTER_Z;

                SeamlessTerrainField.ColumnSample col = sampleGrid[gx][gz];
                int sx0 = sampleGrid[Math.max(0, gx - 1)][gz].surfaceRelY();
                int sx1 = sampleGrid[Math.min(widthX - 1, gx + 1)][gz].surfaceRelY();
                int sz0 = sampleGrid[gx][Math.max(0, gz - 1)].surfaceRelY();
                int sz1 = sampleGrid[gx][Math.min(widthZ - 1, gz + 1)].surfaceRelY();
                int slope = Math.max(Math.abs(sx1 - sx0), Math.abs(sz1 - sz0));

                int topRelY = col.tunnelRoofed() ? col.tunnelRockTopRelY() : col.surfaceRelY();
                int topWorldY = Math.min(MAX_BUILD_Y, railY + topRelY);

                // 1. Solid strata & surface soil/snow/rock
                for (int y = MIN_BUILD_Y; y <= topWorldY; y++) {
                    int relY = y - railY;
                    BlockState state = pickStratumBlock(y, relY, topRelY, slope, localX, relZ, col);
                    setFast(chunk, lx, y, lz, state);
                }

                // 2. 3D cliff overhangs on rugged mountain faces
                if (!col.tunnelRoofed() && slope >= 3) {
                    for (int dy = 1; dy <= 7 && topWorldY + dy <= MAX_BUILD_Y; dy++) {
                        int relY = topRelY + dy;
                        if (field.hasCliffOverhang(segment, localX, relY, relZ, col)) {
                            Block rock = selectCliffStratum(relY, localX, relZ, col.biome());
                            setFast(chunk, lx, topWorldY + dy, lz, rock.defaultBlockState());
                        }
                    }
                }

                // 3. Gorge river water & waterfall cascading water curtains
                if (!col.tunnelRoofed() && !env.inClearance(0, relZ)) {
                    for (int y = topWorldY + 1; y <= waterWorldY; y++) {
                        setFast(chunk, lx, y, lz, Blocks.WATER.defaultBlockState());
                    }
                    if (col.waterfallChannel() && col.waterfallWaterTopRelY() > topRelY) {
                        int wfTopWorld = Math.min(MAX_BUILD_Y, railY + col.waterfallWaterTopRelY());
                        for (int y = Math.max(waterWorldY + 1, topWorldY + 1); y <= wfTopWorld; y++) {
                            setFast(chunk, lx, y, lz, y == wfTopWorld ? Blocks.WATER.defaultBlockState() : FALLING_WATER);
                        }
                        // Submerged sea-lantern / mossy glowstone natural mist illumination behind plunge base
                        if (topWorldY <= waterWorldY + 2 && ((localX + relZ) & 3) == 0) {
                            setFast(chunk, lx, topWorldY, lz, Blocks.SEA_LANTERN.defaultBlockState());
                        }
                    }
                }

                // 4. Snow layer / meadow wildflowers & ferns on gentle slopes outside railway clearance
                if (!col.tunnelRoofed() && topWorldY >= waterWorldY + 1 && slope <= 2
                        && Math.abs(relZ) > Math.max(Math.abs(env.minCorridorRelZ()), env.maxCorridorRelZ()) + 6
                        && !col.waterfallChannel()) {
                    if (col.snowiness() > 0.52) {
                        setFast(chunk, lx, topWorldY + 1, lz, Blocks.SNOW.defaultBlockState());
                    } else {
                        double floraRoll = field.hashUnit(localX * 7349L + relZ * 9157L + segment.ordinal() * 313L);
                        if (floraRoll < 0.14) {
                            Block flora = switch (col.biome()) {
                                case WATERFALL_GORGE -> floraRoll < 0.05 ? Blocks.FERN : Blocks.LARGE_FERN.defaultBlockState().isAir() ? Blocks.FERN : Blocks.SHORT_GRASS;
                                case CREATE_HIGHLANDS -> floraRoll < 0.03 ? Blocks.DANDELION : floraRoll < 0.06 ? Blocks.CORNFLOWER : Blocks.SHORT_GRASS;
                                default -> Blocks.FERN;
                            };
                            setFast(chunk, lx, topWorldY + 1, lz, flora.defaultBlockState());
                        }
                    }
                }

                // 5. Civil Engineering: Create Dual-Track Roadbed, Arch Viaduct, Retaining Walls, or Tunnel Bore!
                buildRailwayEngineeringColumn(chunk, segment, lx, lz, localX, relZ, topWorldY, waterWorldY, col);
            }
        }
    }

    private BlockState pickStratumBlock(
            int worldY,
            int relY,
            int topRelY,
            int slope,
            int localX,
            int relZ,
            SeamlessTerrainField.ColumnSample col
    ) {
        if (worldY <= MIN_BUILD_Y) {
            return Blocks.BEDROCK.defaultBlockState();
        }
        int depth = topRelY - relY;
        boolean underwater = (TrainEnvelope.SCENERY_RAIL_Y + topRelY) < (TrainEnvelope.SCENERY_RAIL_Y + SeamlessTerrainField.WATER_REL_Y);

        if (depth == 0) {
            if (underwater) {
                return ((localX + relZ) & 3) == 0 ? Blocks.MOSSY_COBBLESTONE.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
            }
            if (col.snowiness() > 0.72 && slope <= 3) {
                return Blocks.SNOW_BLOCK.defaultBlockState();
            }
            if (col.snowiness() > 0.85 && slope <= 5 && relY > 52) {
                return Blocks.PACKED_ICE.defaultBlockState();
            }
            if (slope >= 4) {
                return selectCliffStratum(relY, localX, relZ, col.biome()).defaultBlockState();
            }
            if (col.biome() == SeamlessTerrainField.BiomeZone.WATERFALL_GORGE && relY < 8) {
                return ((localX * 3 + relZ) & 3) == 0 ? Blocks.MOSS_BLOCK.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
            }
            return col.snowiness() > 0.48 ? Blocks.SNOW_BLOCK.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
        }

        if (depth <= 3 && slope < 4) {
            return col.snowiness() > 0.8 && relY > 45 ? Blocks.CALCITE.defaultBlockState()
                    : Blocks.DIRT.defaultBlockState();
        }

        return selectCliffStratum(relY, localX, relZ, col.biome()).defaultBlockState();
    }

    private static Block selectCliffStratum(int relY, int localX, int relZ, SeamlessTerrainField.BiomeZone biome) {
        if (relY < -28) {
            return ((relY + localX) & 7) == 0 ? CreateBlocks.layeredDeepslate() : Blocks.DEEPSLATE;
        }
        int band = Math.floorMod(relY + (localX >> 2) + (relZ >> 2), 18);
        return switch (biome) {
            case ALPINE_SNOW -> {
                if (band < 3) yield CreateBlocks.layeredCalcite();
                if (band < 6) yield CreateBlocks.asurine();
                if (band < 8) yield CreateBlocks.layeredAsurine();
                if (band < 12) yield Blocks.STONE;
                yield Blocks.TUFF;
            }
            case WATERFALL_GORGE -> {
                if (band < 3) yield CreateBlocks.veridium();
                if (band < 6) yield CreateBlocks.layeredVeridium();
                if (band < 10) yield Blocks.ANDESITE;
                if (band < 13) yield CreateBlocks.layeredTuff();
                yield Blocks.STONE;
            }
            case CREATE_HIGHLANDS -> {
                if (band < 4) yield CreateBlocks.limestone();
                if (band < 7) yield CreateBlocks.layeredLimestone();
                if (band < 10) yield CreateBlocks.ochrum();
                if (band < 12) yield CreateBlocks.layeredOchrum();
                yield Blocks.STONE;
            }
            case PINE_CRAGS -> {
                if (band < 3) yield CreateBlocks.crimsite();
                if (band < 5) yield CreateBlocks.layeredCrimsite();
                if (band < 9) yield Blocks.ANDESITE;
                if (band < 13) yield CreateBlocks.layeredTuff();
                yield Blocks.STONE;
            }
        };
    }

    /**
     * Builds the Create railway infrastructure aligned precisely to {@link TrainEnvelope}:
     * <ul>
     *   <li>Main track {@code create:track} at {@code relZ = 0, relY = 0} and optional parallel
     *       passing-train (会车) track at {@code relZ = parallelTrackRelZ, relY = 0}.</li>
     *   <li>Ballast & {@code create:railway_casing} deck curb across {@code [minCorridorRelZ, maxCorridorRelZ]}.</li>
     *   <li>Grand Create arch viaduct with deep tapered masonry piers across gorges & rivers.</li>
     *   <li>Portal approach retaining walls, monumental portal headwalls, and lit arched tunnel vaults.</li>
     *   <li>Strict clearance guarantee: every block inside {@link TrainEnvelope#inClearance(int, int)} above
     *       {@code relY = 0} (except the non-colliding track at {@code relY = 0}) is guaranteed {@code AIR}.</li>
     * </ul>
     */
    private void buildRailwayEngineeringColumn(
            LevelChunk chunk,
            ScenerySegmentKind segment,
            int lx,
            int lz,
            int localX,
            int relZ,
            int naturalTopWorldY,
            int waterWorldY,
            SeamlessTerrainField.ColumnSample col
    ) {
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int minCorr = env.minCorridorRelZ();
        int maxCorr = env.maxCorridorRelZ();
        int deckMinZ = minCorr - 1;
        int deckMaxZ = maxCorr + 1;
        int periodicX = Math.floorMod(localX, 16);

        // --- Case A: Enclosed Tunnel Vault (T_IN portal mouth, T_MID, T_OUT exit mouth) ---
        if (col.tunnelRoofed()) {
            int wallMinZ = minCorr - 2;
            int wallMaxZ = maxCorr + 2;
            if (relZ >= wallMinZ && relZ <= wallMaxZ) {
                int halfSpan = Math.max(4, (maxCorr - minCorr) / 2 + 1);
                double midZ = (minCorr + maxCorr) * 0.5;
                double normZ = Math.abs(relZ - midZ) / (double) (halfSpan + 1.5);
                int archDrop = (int) Math.round(normZ * normZ * 3.0);
                int ceilingRelY = env.clearanceHeight() + 2 - archDrop;
                int roofShellTopRelY = env.clearanceHeight() + 4;

                // Ballast sub-floor & drainage
                setFast(chunk, lx, railY - 2, lz, CreateBlocks.smallDeepslateBricks().defaultBlockState());
                Block ballast = (relZ == 0 || (env.dualTrack() && relZ == env.parallelTrackRelZ()))
                        ? CreateBlocks.railwayCasing()
                        : ((localX + relZ) & 1) == 0 ? Blocks.TUFF : Blocks.GRAVEL;
                setFast(chunk, lx, railY - 1, lz, ballast.defaultBlockState());

                // Carve interior tunnel air bore
                for (int ry = 0; ry <= roofShellTopRelY; ry++) {
                    if (relZ == wallMinZ || relZ == wallMaxZ || ry > ceilingRelY) {
                        // Outer tunnel masonry lining + Create girder ribs every 8 blocks
                        boolean rib = Math.floorMod(localX, 8) == 0;
                        Block wallBlock = rib
                                ? (ry <= 2 ? CreateBlocks.andesiteCasing() : CreateBlocks.industrialIron())
                                : (ry == 1 ? CreateBlocks.polishedCutAndesite() : CreateBlocks.smallDeepslateBricks());
                        setFast(chunk, lx, railY + ry, lz, wallBlock.defaultBlockState());
                    } else {
                        setFast(chunk, lx, railY + ry, lz, Blocks.AIR.defaultBlockState());
                    }
                }

                // Warm tunnel wall lighting niches every 8 blocks on BOTH outer walls (outside train clearance!)
                int nicheZNorth = minCorr - 1;
                int nicheZSouth = maxCorr + 1;
                if ((relZ == nicheZNorth || relZ == nicheZSouth) && Math.floorMod(localX, 8) == 4) {
                    int lampY = railY + Math.min(env.trainHeight() - 1, 4);
                    setFast(chunk, lx, lampY - 1, lz, CreateBlocks.brassCasing().defaultBlockState());
                    setFast(chunk, lx, lampY, lz, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
                    setFast(chunk, lx, lampY + 1, lz, CreateBlocks.girderAxis(Direction.Axis.Y));
                }

                // Lay Create railway tracks along main centerline and parallel passing centerline
                layTracksAtColumn(chunk, lx, lz, railY, relZ);

                // Portal headwall facade right at mouth transitions (T_IN progress=72 -> localX=24, T_OUT progress=24 -> localX=72)
                boolean isPortalFace = (segment == ScenerySegmentKind.TUNNEL_ENTER && (localX == 24 || localX == 25))
                        || (segment == ScenerySegmentKind.TUNNEL_EXIT && (localX == 71 || localX == 72));
                if (isPortalFace) {
                    for (int ry = roofShellTopRelY + 1; ry <= roofShellTopRelY + 6; ry++) {
                        Block crown = ry == roofShellTopRelY + 6 ? CreateBlocks.brassCasing()
                                : (ry == roofShellTopRelY + 5 ? CreateBlocks.andesiteCasing() : CreateBlocks.polishedCutDeepslate());
                        setFast(chunk, lx, railY + ry, lz, crown.defaultBlockState());
                    }
                    if ((relZ == wallMinZ || relZ == wallMaxZ)) {
                        setFast(chunk, lx, railY + roofShellTopRelY + 7, lz, Blocks.LANTERN.defaultBlockState());
                    }
                }
            }
            return;
        }

        // --- Case B: Open Air Railway Corridor, Arch Viaduct & Portal Approach Cutting ---
        if (relZ >= deckMinZ - 1 && relZ <= deckMaxZ + 1) {
            // Strictly clear any terrain/overhang inside the railway envelope above railY - 1
            int clearTopWorld = Math.min(MAX_BUILD_Y, railY + env.clearanceHeight() + 6);
            for (int y = railY; y <= clearTopWorld; y++) {
                setFast(chunk, lx, y, lz, Blocks.AIR.defaultBlockState());
            }

            // Portal approach stepped masonry retaining walls when approaching/leaving a tunnel
            if ((relZ == deckMinZ - 1 || relZ == deckMaxZ + 1) && col.portalCutWeight() > 0.25) {
                int wallHeight = 2 + (int) Math.round(col.portalCutWeight() * (env.trainHeight() + 3));
                boolean buttress = Math.floorMod(localX, 6) == 0;
                for (int ry = -2; ry <= wallHeight; ry++) {
                    Block b = ry == wallHeight ? CreateBlocks.polishedCutAndesite()
                            : (buttress ? CreateBlocks.andesitePillar() : CreateBlocks.smallDeepslateBricks());
                    setFast(chunk, lx, railY + ry, lz, b.defaultBlockState());
                }
                if (buttress) {
                    setFast(chunk, lx, railY + wallHeight + 1, lz, Blocks.LANTERN.defaultBlockState());
                }
                return;
            }

            if (relZ >= deckMinZ && relZ <= deckMaxZ) {
                boolean onBridge = naturalTopWorldY < railY - 3;

                // Continuous Create railway deck & ballast
                setFast(chunk, lx, railY - 2, lz, CreateBlocks.polishedCutDeepslate().defaultBlockState());
                if (relZ == deckMinZ || relZ == deckMaxZ) {
                    // Outer viaduct/embankment curb + Create girder edge parapet below car doors
                    setFast(chunk, lx, railY - 1, lz, CreateBlocks.andesiteCasing().defaultBlockState());
                    if (onBridge) {
                        setFast(chunk, lx, railY - 3, lz, CreateBlocks.girderAxis(Direction.Axis.X));
                    }
                } else {
                    boolean underRail = Math.abs(relZ) <= 1 || (env.dualTrack() && Math.abs(relZ - env.parallelTrackRelZ()) <= 1);
                    Block sleeper = (underRail && (localX & 1) == 0)
                            ? CreateBlocks.railwayCasing()
                            : (((localX + relZ) & 1) == 0 ? Blocks.GRAVEL : Blocks.TUFF);
                    setFast(chunk, lx, railY - 1, lz, sleeper.defaultBlockState());
                }

                // Grand Arch Viaduct & Deep Gorge Bridge Piers (period = 16m, dividing 160m and 96m seamlessly!)
                if (onBridge) {
                    int distFromPierCenter = Math.min(periodicX, 16 - periodicX); // 0..8
                    // Parabolic stone/iron arch ring spanning between piers every 16m
                    int archDepth = 3 + (int) Math.round((8 - distFromPierCenter) * (8 - distFromPierCenter) / 10.0);
                    for (int y = railY - archDepth; y <= railY - 3; y++) {
                        if (relZ == deckMinZ || relZ == deckMaxZ || y >= railY - 3) {
                            Block archMat = y == railY - archDepth
                                    ? CreateBlocks.industrialIron()
                                    : CreateBlocks.smallDeepslateBricks();
                            setFast(chunk, lx, y, lz, archMat.defaultBlockState());
                        }
                    }

                    // Tapered masonry & girder viaduct piers anchored all the way down into bedrock/riverbed
                    boolean inPierZ = (relZ >= deckMinZ + 1 && relZ <= deckMinZ + 3)
                            || (relZ >= deckMaxZ - 3 && relZ <= deckMaxZ - 1)
                            || (env.corridorWidth() >= 18 && Math.abs(relZ - (minCorr + maxCorr) / 2) <= 1);
                    if (distFromPierCenter <= 1 && inPierZ) {
                        int footingBottom = Math.max(MIN_BUILD_Y + 1, naturalTopWorldY - 3);
                        for (int y = footingBottom; y <= railY - 3; y++) {
                            boolean crossBrace = Math.floorMod(railY - y, 7) == 0;
                            Block pierBlock = crossBrace
                                    ? CreateBlocks.andesiteCasing()
                                    : (distFromPierCenter == 1 ? CreateBlocks.deepslatePillar() : CreateBlocks.smallDeepslateBricks());
                            setFast(chunk, lx, y, lz, pierBlock.defaultBlockState());
                        }
                    } else if (distFromPierCenter == 2 && inPierZ) {
                        // Submerged widened pier cutwater footing in river/gorge floor
                        int footingTop = Math.max(naturalTopWorldY + 3, waterWorldY + 1);
                        if (footingTop < railY - 6) {
                            for (int y = Math.max(MIN_BUILD_Y + 1, naturalTopWorldY - 2); y <= footingTop; y++) {
                                setFast(chunk, lx, y, lz, CreateBlocks.polishedCutDeepslate().defaultBlockState());
                            }
                        }
                    }
                } else {
                    // Solid cut-and-fill embankment masonry down to natural ground
                    for (int y = Math.min(naturalTopWorldY, railY - 3); y <= railY - 3; y++) {
                        setFast(chunk, lx, y, lz, CreateBlocks.smallAndesiteBricks().defaultBlockState());
                    }
                }

                // Lay Create tracks on main & parallel passing centerlines
                layTracksAtColumn(chunk, lx, lz, railY, relZ);
            }
        }

        // Create Overhead Catenary / Signal Masts every 32 blocks, strictly OUTSIDE corridor + station margin!
        int mastZ = maxCorr + 2;
        if (!col.tunnelRoofed() && relZ == mastZ && Math.floorMod(localX, 32) == 8 && col.portalCutWeight() < 0.6) {
            int mastBase = Math.min(naturalTopWorldY, railY - 2);
            int mastTop = railY + env.trainHeight() + 2;
            for (int y = mastBase; y <= railY - 1; y++) {
                setFast(chunk, lx, y, lz, CreateBlocks.andesiteCasing().defaultBlockState());
            }
            for (int y = railY; y <= mastTop; y++) {
                setFast(chunk, lx, y, lz, CreateBlocks.girderAxis(Direction.Axis.Y));
            }
            setFast(chunk, lx, mastTop + 1, lz, Blocks.LANTERN.defaultBlockState());
        }
    }

    private void layTracksAtColumn(LevelChunk chunk, int lx, int lz, int railY, int relZ) {
        if (relZ == 0 || (env.dualTrack() && relZ == env.parallelTrackRelZ())) {
            setFast(chunk, lx, railY, lz, CreateBlocks.eastWestTrack());
        }
    }

    /**
     * Plants biome-aware coniferous & deciduous trees across the generated segment, strictly
     * respecting railway clearance, waterfall channels, and reserved building footprints.
     */
    public void populateVegetation(
            ServerLevel sceneryLevel,
            ScenerySegmentKind segment,
            int regionStartChunkX,
            SeamlessTerrainField.ColumnSample[][] sampleGrid,
            java.util.List<PlacedSiteMask> buildingMasks
    ) {
        if (segment == ScenerySegmentKind.TUNNEL_BODY) {
            return;
        }
        int totalChunksX = segment.totalGeneratedChunksX();
        int widthX = totalChunksX * 16;
        int widthZ = ScenerySegmentKind.TOTAL_CHUNKS_Z * 16;
        int minBlockX = regionStartChunkX * 16;
        int minBlockZ = -ScenerySegmentKind.HALF_CHUNKS_Z * 16;
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int waterWorldY = railY + SeamlessTerrainField.WATER_REL_Y;
        int minTreeSafeZ = env.minCorridorRelZ() - 9;
        int maxTreeSafeZ = env.maxCorridorRelZ() + 9;

        for (int gx = 4; gx < widthX - 4; gx += 5) {
            for (int gz = 6; gz < widthZ - 6; gz += 5) {
                int localX = gx - ScenerySegmentKind.HALO_CHUNKS_X * 16;
                int canonicalS = canonicalTreeS(segment, localX);
                int jitterDx = (int) (field.hashUnit(canonicalS * 311L + gz * 977L + 1) * 4) - 2;
                int jitterDz = (int) (field.hashUnit(canonicalS * 613L + gz * 431L + 2) * 4) - 2;
                int jitterX = gx + jitterDx;
                int jitterZ = gz + jitterDz;
                if (jitterX < 3 || jitterX >= widthX - 3 || jitterZ < 4 || jitterZ >= widthZ - 4) continue;

                int treeS = canonicalTreeS(segment, jitterX - ScenerySegmentKind.HALO_CHUNKS_X * 16);
                int worldX = minBlockX + jitterX;
                int worldZ = minBlockZ + jitterZ;
                int relZ = worldZ - TrainEnvelope.SCENERY_CENTER_Z;
                if (relZ >= minTreeSafeZ && relZ <= maxTreeSafeZ) continue;

                SeamlessTerrainField.ColumnSample col = sampleGrid[jitterX][jitterZ];
                if (col.tunnelRoofed() || col.waterfallChannel() || col.snowiness() > 0.78) continue;

                int groundY = railY + col.surfaceRelY();
                if (groundY <= waterWorldY + 1 || groundY > railY + 72) continue;

                int slope = Math.abs(col.surfaceRelY() - sampleGrid[jitterX + 1][jitterZ].surfaceRelY())
                        + Math.abs(col.surfaceRelY() - sampleGrid[jitterX][jitterZ + 1].surfaceRelY());
                if (slope > 3) continue;

                double densityRoll = field.hashUnit(treeS * 1301L + relZ * 2089L + 79L);
                if (densityRoll > 0.54) continue;

                boolean blocked = false;
                for (PlacedSiteMask mask : buildingMasks) {
                    if (mask.containsXZ(worldX, worldZ, 4)) {
                        blocked = true;
                        break;
                    }
                }
                if (blocked) continue;

                placeTree(sceneryLevel, worldX, groundY + 1, worldZ, col,
                        field.hashUnit(treeS * 4099L + relZ * 5171L + 9));
            }
        }
    }

    private static int canonicalTreeS(ScenerySegmentKind segment, int localX) {
        int progress = segment.lengthBlocks() - localX;
        int base = switch (segment) {
            case A -> 0;
            case B -> 160;
            case C -> 320;
            case D -> 480;
            case TUNNEL_ENTER -> 1000;
            case TUNNEL_BODY -> 2000;
            case TUNNEL_EXIT -> 3000;
        };
        if (!segment.isTunnelRelated()) {
            return Math.floorMod(base + progress, ScenerySegmentKind.LOOP_CYCLE_BLOCKS);
        }
        return base + progress;
    }

    private static void placeTree(
            ServerLevel level,
            int x,
            int baseY,
            int z,
            SeamlessTerrainField.ColumnSample col,
            double variant
    ) {
        boolean conifer = col.biome() == SeamlessTerrainField.BiomeZone.ALPINE_SNOW
                || col.biome() == SeamlessTerrainField.BiomeZone.PINE_CRAGS
                || variant < 0.55;
        boolean snowy = col.snowiness() > 0.45;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Block ground = level.getBlockState(pos.set(x, baseY - 1, z)).getBlock();
        if (ground != Blocks.GRASS_BLOCK && ground != Blocks.DIRT && ground != Blocks.SNOW_BLOCK && ground != Blocks.MOSS_BLOCK) {
            return;
        }

        if (conifer) {
            int height = 8 + (int) (variant * 7.0); // 8..14 tall alpine spruce/pine
            BlockState log = Blocks.SPRUCE_LOG.defaultBlockState();
            BlockState leaves = Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
            for (int dy = 0; dy < height - 1; dy++) {
                level.setBlock(pos.set(x, baseY + dy, z), log, 2);
            }
            for (int dy = 3; dy <= height + 1; dy++) {
                int tier = height + 1 - dy;
                int radius = dy == height + 1 ? 0 : Math.min(3, (tier / 2) + (dy % 2 == 0 ? 1 : 0));
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx == 0 && dz == 0 && dy < height - 1) continue;
                        if (dx * dx + dz * dz > radius * radius + 1) continue;
                        pos.set(x + dx, baseY + dy, z + dz);
                        if (level.getBlockState(pos).isAir()) {
                            level.setBlock(pos, leaves, 2);
                            if (snowy && level.getBlockState(pos.above()).isAir()) {
                                level.setBlock(pos.above(), Blocks.SNOW.defaultBlockState(), 2);
                            }
                        }
                    }
                }
            }
        } else {
            boolean birch = col.biome() == SeamlessTerrainField.BiomeZone.CREATE_HIGHLANDS && variant > 0.80;
            int height = 6 + (int) (variant * 4.0);
            BlockState log = (birch ? Blocks.BIRCH_LOG : Blocks.OAK_LOG).defaultBlockState();
            BlockState leaves = (birch ? Blocks.BIRCH_LEAVES : Blocks.AZALEA_LEAVES)
                    .defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
            for (int dy = 0; dy < height - 1; dy++) {
                level.setBlock(pos.set(x, baseY + dy, z), log, 2);
            }
            for (int dy = height - 3; dy <= height + 1; dy++) {
                int radius = (dy == height + 1 || dy == height - 3) ? 1 : 2;
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx == 0 && dz == 0 && dy < height - 1) continue;
                        if (Math.abs(dx) == radius && Math.abs(dz) == radius && dy >= height) continue;
                        pos.set(x + dx, baseY + dy, z + dz);
                        if (level.getBlockState(pos).isAir()) {
                            level.setBlock(pos, leaves, 2);
                        }
                    }
                }
            }
        }
    }

    public record PlacedSiteMask(int minX, int minZ, int maxX, int maxZ) {
        public boolean containsXZ(int x, int z, int margin) {
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin;
        }
    }

    private static void setFast(LevelChunk chunk, int lx, int worldY, int lz, BlockState state) {
        if (worldY < chunk.getMinBuildHeight() || worldY >= chunk.getMaxBuildHeight()) {
            return;
        }
        int sectionIndex = chunk.getSectionIndex(worldY);
        LevelChunkSection section = chunk.getSection(sectionIndex);
        section.setBlockState(lx & 15, worldY & 15, lz & 15, state, false);
    }
}
