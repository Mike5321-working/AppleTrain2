package com.mike5321.appletrain.scenery;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.List;

/**
 * High-throughput real-chunk terrain, waterfall, Create railway bridge/tunnel, and Vanilla biome
 * flora generator writing directly into {@code LevelChunkSection} palettes in
 * {@code ServerLevel(appletrain:scenery)}.
 */
public final class SceneryTerrainBuilder {
    /** Lowest solid sub-crust Y generated in scenery chunks (eliminates 104 invisible underground layers). */
    public static final int MIN_SOLID_WORLD_Y = 40;
    private static final int MAX_BUILD_Y = 256;
    private static final BlockState FALLING_WATER = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 8);

    private final SeamlessTerrainField field;
    private final TrainEnvelope env;

    public SceneryTerrainBuilder(SeamlessTerrainField field) {
        this.field = field;
        this.env = field.envelope();
    }

    /** Precomputes all {@code (gx, gz)} terrain column samples for {@code segment} including West/East halos. */
    public void prepareSegmentSampleGrid(
            ScenerySegmentKind segment,
            SeamlessTerrainField.ColumnSample[][] sampleGrid
    ) {
        int widthX = segment.totalGeneratedChunksX() * 16;
        int widthZ = ScenerySegmentKind.TOTAL_CHUNKS_Z * 16;
        int minBlockZ = -ScenerySegmentKind.HALF_CHUNKS_Z * 16;

        for (int gx = 0; gx < widthX; gx++) {
            int localX = gx - ScenerySegmentKind.HALO_CHUNKS_X * 16;
            for (int gz = 0; gz < widthZ; gz++) {
                int relZ = (minBlockZ + gz) - TrainEnvelope.SCENERY_CENTER_Z;
                sampleGrid[gx][gz] = field.sampleSegmentColumn(segment, localX, relZ);
            }
        }
    }

    /**
     * Populates a horizontal slice of X-chunk columns {@code [relChunkXStart, relChunkXEndExclusive)}
     * for {@code segment}, performing O(1) section resets, BlockEntity cleanup, and light-section
     * status resets so consecutive regenerations never stutter or leave stale state.
     */
    public void buildSegmentTerrainSlice(
            ServerLevel sceneryLevel,
            ScenerySegmentKind segment,
            int regionStartChunkX,
            int relChunkXStart,
            int relChunkXEndExclusive,
            SeamlessTerrainField.ColumnSample[][] sampleGrid
    ) {
        int totalChunksX = segment.totalGeneratedChunksX();
        int clampedStart = Math.max(0, relChunkXStart);
        int clampedEnd = Math.min(totalChunksX, relChunkXEndExclusive);
        if (clampedStart >= clampedEnd) return;

        int minChunkZ = -ScenerySegmentKind.HALF_CHUNKS_Z;
        int maxChunkZ = ScenerySegmentKind.HALF_CHUNKS_Z;
        int widthX = totalChunksX * 16;
        int widthZ = ScenerySegmentKind.TOTAL_CHUNKS_Z * 16;
        int minBlockZ = minChunkZ * 16;

        Registry<Biome> biomeRegistry = sceneryLevel.registryAccess().registryOrThrow(Registries.BIOME);
        ThreadedLevelLightEngine lightEngine = sceneryLevel.getChunkSource().getLightEngine();

        for (int cx = clampedStart; cx < clampedEnd; cx++) {
            int worldChunkX = regionStartChunkX + cx;
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                LevelChunk chunk = sceneryLevel.getChunk(worldChunkX, cz);
                resetChunkInstant(sceneryLevel, chunk, biomeRegistry, lightEngine);
                populateChunkTerrain(chunk, segment, cx, cz, widthX, widthZ, minBlockZ, sampleGrid);
                chunk.setUnsaved(true);
            }
        }
    }

    /** Full single-call segment terrain builder (used by synchronous immediate generation & GameTests). */
    public void buildSegmentTerrain(
            ServerLevel sceneryLevel,
            ScenerySegmentKind segment,
            int regionStartChunkX,
            SeamlessTerrainField.ColumnSample[][] sampleGrid
    ) {
        prepareSegmentSampleGrid(segment, sampleGrid);
        buildSegmentTerrainSlice(
                sceneryLevel,
                segment,
                regionStartChunkX,
                0,
                segment.totalGeneratedChunksX(),
                sampleGrid
        );
    }

    /**
     * O(1) section reset + BlockEntity purge + LightEngine section reset so 2nd+ regenerations
     * allocate fresh single-value AIR palettes in nanoseconds and re-propagate skylight cleanly.
     */
    private static void resetChunkInstant(
            ServerLevel level,
            LevelChunk chunk,
            Registry<Biome> biomeRegistry,
            ThreadedLevelLightEngine lightEngine
    ) {
        chunk.clearAllBlockEntities();
        ChunkPos pos = chunk.getPos();
        LevelChunkSection[] sections = chunk.getSections();
        boolean hadAnyBlocks = false;
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection sec = sections[i];
            if (sec != null && !sec.hasOnlyAir()) {
                hadAnyBlocks = true;
                sections[i] = new LevelChunkSection(biomeRegistry);
            }
        }
        if (hadAnyBlocks) {
            lightEngine.setLightEnabled(pos, false);
            for (int secY = lightEngine.getMinLightSection(); secY < lightEngine.getMaxLightSection(); secY++) {
                SectionPos sp = SectionPos.of(pos, secY);
                lightEngine.queueSectionData(LightLayer.BLOCK, sp, null);
                lightEngine.queueSectionData(LightLayer.SKY, sp, null);
            }
            for (int secY = level.getMinSection(); secY < level.getMaxSection(); secY++) {
                lightEngine.updateSectionStatus(SectionPos.of(pos, secY), true);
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
        int meadowCreekWaterY = railY - 4;

        for (int lx = 0; lx < 16; lx++) {
            int gx = relChunkX * 16 + lx;
            int localX = gx - ScenerySegmentKind.HALO_CHUNKS_X * 16;
            int s = SeamlessTerrainField.surfaceCoordinate(segment, localX);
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
                int bottomWorldY = Math.min(MIN_SOLID_WORLD_Y, topWorldY - 4);

                boolean meadowCreekBed = !col.tunnelRoofed()
                        && col.biome() == SeamlessTerrainField.BiomeZone.MEADOW_PLAINS
                        && !col.viaductZone()
                        && topWorldY < meadowCreekWaterY
                        && Math.abs(relZ) > Math.max(Math.abs(env.minCorridorRelZ()), env.maxCorridorRelZ()) + 8;
                int localWaterLevel = meadowCreekBed ? meadowCreekWaterY : waterWorldY;

                // 1. Geological strata & biome-specific surface soil, beaches, podzol, snow, glaciers & moss
                int mix = field.surfaceMix(s, relZ);
                int rockOffset = field.rockOffset(s, relZ);
                for (int y = bottomWorldY; y <= topWorldY; y++) {
                    int relY = y - railY;
                    BlockState state = pickStratumBlock(y, bottomWorldY, relY, topRelY, slope, mix, rockOffset, localWaterLevel, col);
                    setFast(chunk, lx, y, lz, state);
                }

                // 2. 3D natural rock overhangs on distant crags & coastal bluffs
                if (!col.tunnelRoofed() && slope >= 3) {
                    boolean belowSolid = true;
                    int highestNeighbor = Math.max(Math.max(sx0, sx1), Math.max(sz0, sz1));
                    for (int dy = 1; dy <= 6 && topWorldY + dy <= MAX_BUILD_Y; dy++) {
                        int relY = topRelY + dy;
                        // Each ledge must touch its own base or solid terrain on a neighboring face.
                        if (!belowSolid && relY > highestNeighbor) break;
                        belowSolid = field.hasCliffOverhang(segment, localX, relY, relZ, col);
                        if (belowSolid) {
                            Block rock = selectCliffStratum(relY, rockOffset, col.biome());
                            setFast(chunk, lx, topWorldY + dy, lz, rock.defaultBlockState());
                        }
                    }
                }

                // 3. Fjord lakes, meadow creeks, canyon rivers & 3-tier foaming split-stream waterfalls!
                if (!col.tunnelRoofed() && !env.inClearance(0, relZ)) {
                    for (int y = topWorldY + 1; y <= localWaterLevel; y++) {
                        setFast(chunk, lx, y, lz, Blocks.WATER.defaultBlockState());
                    }

                    if (col.waterfallChannel() && col.waterfallWaterTopRelY() > topRelY) {
                        int wfTopWorld = Math.min(MAX_BUILD_Y, railY + col.waterfallWaterTopRelY());
                        int wfStart = Math.max(waterWorldY + 1, topWorldY + 1);
                        for (int y = wfStart; y <= wfTopWorld; y++) {
                            boolean poolSurface = (y == wfTopWorld && (wfTopWorld - topWorldY) <= 3);
                            setFast(chunk, lx, y, lz, poolSurface ? Blocks.WATER.defaultBlockState() : FALLING_WATER);
                        }
                    }

                    // 3D Whitewater Foam, Splash Mist & Submerged Illumination at Tier 1/2/3 Cascade Impacts!
                    if (col.waterfallFoam() > 0.42) {
                        int impactBaseY = col.waterfallChannel()
                                ? Math.max(waterWorldY, Math.min(MAX_BUILD_Y - 4, railY + col.waterfallWaterTopRelY()))
                                : Math.max(waterWorldY, topWorldY);
                        double foamRoll = field.hashUnit(localX * 4933L + relZ * 8191L + 37L);
                        // Subtle submerged glow beneath churning whitewater so waterfalls shimmer day & night
                        if (topWorldY <= waterWorldY + 3 && ((localX + relZ) & 3) == 0) {
                            setFast(chunk, lx, Math.max(bottomWorldY + 1, topWorldY), lz, Blocks.SEA_LANTERN.defaultBlockState());
                        }
                        if (foamRoll < col.waterfallFoam() * 0.82) {
                            Block foamLow = foamRoll < 0.48 ? Blocks.WHITE_STAINED_GLASS : Blocks.LIGHT_BLUE_STAINED_GLASS;
                            setFast(chunk, lx, impactBaseY, lz, foamLow.defaultBlockState());
                            if (col.waterfallFoam() > 0.72 && foamRoll < 0.45) {
                                Block mistMid = foamRoll < 0.22 ? Blocks.COBWEB : Blocks.WHITE_STAINED_GLASS;
                                setFast(chunk, lx, impactBaseY + 1, lz, mistMid.defaultBlockState());
                                if (col.waterfallFoam() > 0.90 && foamRoll < 0.16) {
                                    setFast(chunk, lx, impactBaseY + 2, lz, Blocks.WHITE_STAINED_GLASS_PANE.defaultBlockState());
                                }
                            }
                        }
                    }
                }

                // 4. Biome-authentic Vanilla wildflowers, cherry pink petals, snow layers, ferns & shoreline flora
                int corridorSafeZ = Math.max(Math.abs(env.minCorridorRelZ()), env.maxCorridorRelZ()) + 5;
                if (!col.tunnelRoofed() && topWorldY >= localWaterLevel + 1 && slope <= 2
                        && Math.abs(relZ) > corridorSafeZ
                        && !col.waterfallChannel() && col.waterfallFoam() < 0.2) {
                    decorateGroundCover(chunk, segment, lx, lz, localX, relZ, topWorldY, localWaterLevel, col);
                }

                // 5. Civil Engineering: Create Steel Warren-Truss Bridges, Multi-Arch Stone Viaducts,
                //    Portal Catenary Gantries, Recessed Arch Retaining Walls, and Lit Railway Tunnels!
                buildRailwayEngineeringColumn(chunk, segment, lx, lz, localX, relZ, topWorldY, waterWorldY, col);
            }
        }
    }

    private BlockState pickStratumBlock(
            int worldY,
            int bottomWorldY,
            int relY,
            int topRelY,
            int slope,
            int mix,
            int rockOffset,
            int localWaterLevel,
            SeamlessTerrainField.ColumnSample col
    ) {
        if (worldY <= bottomWorldY) {
            return Blocks.DEEPSLATE.defaultBlockState();
        }
        int depth = topRelY - relY;
        int surfaceWorldY = TrainEnvelope.SCENERY_RAIL_Y + topRelY;
        boolean underwater = surfaceWorldY < localWaterLevel;

        if (depth == 0) {
            if (underwater) {
                int waterDepth = localWaterLevel - surfaceWorldY;
                if (col.biome() == SeamlessTerrainField.BiomeZone.FJORD_LAKE) {
                    if (waterDepth <= 2) {
                        return (mix < 4 ? Blocks.SAND : Blocks.GRAVEL).defaultBlockState();
                    }
                    return (mix == 0 ? CreateBlocks.asurine() : mix < 4 ? Blocks.CLAY : Blocks.GRAVEL).defaultBlockState();
                }
                if (waterDepth >= 4 && mix < 2) {
                    return CreateBlocks.asurine().defaultBlockState();
                }
                return (mix < 3 ? Blocks.MOSSY_COBBLESTONE : Blocks.GRAVEL).defaultBlockState();
            }

            // Wet mossy cliff & boulder spray zone around waterfalls
            if (col.waterfallSprayZone()) {
                if (slope >= 3) {
                    return (mix < 3 ? Blocks.MOSSY_COBBLESTONE
                            : mix < 5 ? CreateBlocks.veridium()
                            : Blocks.MOSSY_STONE_BRICKS).defaultBlockState();
                }
                return (mix < 5 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK).defaultBlockState();
            }

            // Sandy & pebbly Fjord Lake beaches right above water level
            if (col.biome() == SeamlessTerrainField.BiomeZone.FJORD_LAKE
                    && surfaceWorldY <= localWaterLevel + 2 && slope <= 2) {
                return (mix < 5 ? Blocks.SAND : mix < 7 ? Blocks.SMOOTH_SANDSTONE : Blocks.GRAVEL).defaultBlockState();
            }

            // High-altitude snow & Vanilla Jagged/Frozen Peak blue/packed ice glaciers
            if (col.snowiness() > 0.84 && relY > 46 && slope <= 5) {
                return (mix == 0 ? Blocks.BLUE_ICE : mix < 4 ? Blocks.PACKED_ICE : Blocks.SNOW_BLOCK).defaultBlockState();
            }
            if (col.snowiness() > 0.68 && slope <= 3) {
                return Blocks.SNOW_BLOCK.defaultBlockState();
            }

            // Steep cliff rock faces
            if (slope >= 4) {
                return selectCliffStratum(relY, rockOffset, col.biome()).defaultBlockState();
            }

            // Biome-authentic Vanilla surface soils!
            return switch (col.biome()) {
                case OLD_GROWTH_TAIGA -> (mix < 3 ? Blocks.PODZOL
                        : mix == 3 ? Blocks.COARSE_DIRT
                        : mix == 4 ? Blocks.MOSS_BLOCK
                        : Blocks.GRASS_BLOCK).defaultBlockState();
                case CHERRY_GROVE -> (mix == 0 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK).defaultBlockState();
                case WATERFALL_GORGE -> (relY < 10 && mix < 3 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK).defaultBlockState();
                case ALPINE_SNOW -> (col.snowiness() > 0.44 ? Blocks.SNOW_BLOCK
                        : mix < 2 ? Blocks.CALCITE : Blocks.GRASS_BLOCK).defaultBlockState();
                default -> Blocks.GRASS_BLOCK.defaultBlockState();
            };
        }

        if (depth <= 3 && slope < 4) {
            if (col.biome() == SeamlessTerrainField.BiomeZone.FJORD_LAKE && surfaceWorldY <= localWaterLevel + 2) {
                return Blocks.SANDSTONE.defaultBlockState();
            }
            if (col.snowiness() > 0.78 && relY > 42) {
                return Blocks.CALCITE.defaultBlockState();
            }
            return Blocks.DIRT.defaultBlockState();
        }

        return selectCliffStratum(relY, rockOffset, col.biome()).defaultBlockState();
    }

    private static Block selectCliffStratum(int relY, int rockOffset, SeamlessTerrainField.BiomeZone biome) {
        if (relY < -26) {
            return ((relY + rockOffset) & 7) == 0 ? CreateBlocks.layeredDeepslate() : Blocks.DEEPSLATE;
        }
        int band = Math.floorMod(relY + rockOffset, 18);
        return switch (biome) {
            case ALPINE_SNOW -> {
                if (band < 4) yield Blocks.CALCITE;
                if (band < 7) yield CreateBlocks.layeredCalcite();
                if (band < 10) yield CreateBlocks.asurine();
                if (band < 13) yield CreateBlocks.layeredAsurine();
                yield Blocks.STONE;
            }
            case WATERFALL_GORGE -> {
                if (band < 3) yield CreateBlocks.veridium();
                if (band < 6) yield CreateBlocks.layeredVeridium();
                if (band < 9) yield Blocks.MOSSY_COBBLESTONE;
                if (band < 13) yield CreateBlocks.layeredTuff();
                yield Blocks.ANDESITE;
            }
            case FJORD_LAKE, CHERRY_GROVE -> {
                if (band < 4) yield CreateBlocks.limestone();
                if (band < 8) yield CreateBlocks.layeredLimestone();
                if (band < 11) yield Blocks.CALCITE;
                if (band < 14) yield CreateBlocks.ochrum();
                yield Blocks.STONE;
            }
            case MEADOW_PLAINS -> {
                if (band < 5) yield CreateBlocks.limestone();
                if (band < 9) yield CreateBlocks.ochrum();
                if (band < 13) yield CreateBlocks.layeredOchrum();
                yield Blocks.STONE;
            }
            case OLD_GROWTH_TAIGA -> {
                if (band < 3) yield CreateBlocks.crimsite();
                if (band < 6) yield CreateBlocks.layeredCrimsite();
                if (band < 10) yield Blocks.ANDESITE;
                if (band < 14) yield CreateBlocks.layeredTuff();
                yield Blocks.TUFF;
            }
        };
    }

    private void decorateGroundCover(
            LevelChunk chunk,
            ScenerySegmentKind segment,
            int lx,
            int lz,
            int localX,
            int relZ,
            int topWorldY,
            int localWaterLevel,
            SeamlessTerrainField.ColumnSample col
    ) {
        if (col.snowiness() > 0.50) {
            setFast(chunk, lx, topWorldY + 1, lz, Blocks.SNOW.defaultBlockState());
            return;
        }
        double roll = field.hashUnit(SeamlessTerrainField.surfaceCoordinate(segment, localX) * 7349L + relZ * 9157L);

        // Shoreline reeds along calm fjord lake beaches & meadow creeks
        if (topWorldY == localWaterLevel + 1 && roll < 0.08
                && (col.biome() == SeamlessTerrainField.BiomeZone.FJORD_LAKE
                || col.biome() == SeamlessTerrainField.BiomeZone.MEADOW_PLAINS)) {
            Block ground = chunk.getBlockState(new net.minecraft.core.BlockPos(lx, topWorldY, lz)).getBlock();
            if (ground == Blocks.GRASS_BLOCK || ground == Blocks.SAND) {
                setFast(chunk, lx, topWorldY + 1, lz, Blocks.FERN.defaultBlockState());
                return;
            }
        }

        switch (col.biome()) {
            case CHERRY_GROVE -> {
                if (roll < 0.30) {
                    int petals = 1 + ((localX + relZ) & 3);
                    BlockState petalState = Blocks.PINK_PETALS.defaultBlockState()
                            .setValue(PinkPetalsBlock.AMOUNT, petals);
                    setFast(chunk, lx, topWorldY + 1, lz, petalState);
                } else if (roll < 0.40) {
                    setFast(chunk, lx, topWorldY + 1, lz,
                            (roll < 0.34 ? Blocks.ALLIUM : Blocks.SHORT_GRASS).defaultBlockState());
                }
            }
            case MEADOW_PLAINS -> {
                if (roll < 0.28) {
                    Block flower = roll < 0.04 ? Blocks.CORNFLOWER
                            : roll < 0.08 ? Blocks.OXEYE_DAISY
                            : roll < 0.11 ? Blocks.POPPY
                            : roll < 0.15 ? Blocks.DANDELION
                            : roll < 0.18 ? Blocks.AZURE_BLUET
                            : Blocks.SHORT_GRASS;
                    setFast(chunk, lx, topWorldY + 1, lz, flower.defaultBlockState());
                }
            }
            case OLD_GROWTH_TAIGA -> {
                if (roll < 0.22) {
                    Block cover = roll < 0.03 ? Blocks.SWEET_BERRY_BUSH
                            : roll < 0.06 ? Blocks.RED_MUSHROOM
                            : roll < 0.15 ? Blocks.FERN
                            : Blocks.SHORT_GRASS;
                    setFast(chunk, lx, topWorldY + 1, lz, cover.defaultBlockState());
                }
            }
            case WATERFALL_GORGE -> {
                if (roll < 0.24) {
                    Block lush = roll < 0.05 ? Blocks.FLOWERING_AZALEA
                            : roll < 0.09 ? Blocks.AZALEA
                            : roll < 0.18 ? Blocks.FERN
                            : Blocks.MOSS_CARPET;
                    setFast(chunk, lx, topWorldY + 1, lz, lush.defaultBlockState());
                }
            }
            default -> {
                if (roll < 0.14) {
                    setFast(chunk, lx, topWorldY + 1, lz, Blocks.SHORT_GRASS.defaultBlockState());
                }
            }
        }
    }

    /**
     * Builds authentic Create Mod railway engineering strictly respecting {@link TrainEnvelope}:
     * <ul>
     *   <li><b>Create Steel Warren-Truss Bridge</b> across open Fjord Lakes & Meadow Rivers (32m span modules,
     *       under-deck diagonal girder truss, brass gusset nodes, caisson lake piers, open window sightlines!).</li>
     *   <li><b>Swiss / Create Multi-Arch Stone Viaduct</b> across deep Canyons & Waterfall Gorges (16m semicircular
     *       arches, open spandrel relief arches, lower second-tier gorge arcade, cantilevered lantern refuges!).</li>
     *   <li><b>Overhead Electrified Catenary Portal Gantries</b> spanning cleanly above {@code clearanceHeight + 2}
     *       every 32m with twin outer lattice masts and track-aligned chain insulators.</li>
     *   <li><b>Recessed Blind-Arch Retaining Walls</b> & <b>Monumental Create Tunnel Portals / Lit Bores</b>.</li>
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

        // --- Case A: Enclosed Tunnel Vault (T_IN mouth, T_MID, T_OUT mouth) ---
        if (col.tunnelRoofed()) {
            buildTunnelVaultColumn(chunk, segment, lx, lz, localX, relZ, railY, minCorr, maxCorr);
            return;
        }

        // --- Case B: Open Railway Corridor, Bridges, Viaducts & Retaining Cuttings ---
        if (relZ >= deckMinZ - 1 && relZ <= deckMaxZ + 1) {
            // 1. Guarantee 100% unobstructed kinematic air clearance inside [minCorr..maxCorr, railY..clearanceHeight]
            int clearTopWorld = Math.min(MAX_BUILD_Y, railY + env.clearanceHeight() + 6);
            for (int y = railY; y <= clearTopWorld; y++) {
                setFast(chunk, lx, y, lz, Blocks.AIR.defaultBlockState());
            }

            boolean onBridge = naturalTopWorldY < railY - 3;

            // 2. Outer parapet / retaining wall ring at (deckMinZ - 1) and (deckMaxZ + 1) — strictly OUTSIDE clearance!
            if (relZ == deckMinZ - 1 || relZ == deckMaxZ + 1) {
                if (col.portalCutWeight() > 0.20) {
                    buildArchedRetainingWallColumn(chunk, lx, lz, localX, railY, col.portalCutWeight());
                } else if (onBridge) {
                    buildOuterBridgeBalconyOrGuardrail(chunk, lx, lz, localX, railY, col.bridgeStyle());
                }
            } else {
                // 3. Main Railway Deck & Ballast across [deckMinZ .. deckMaxZ]
                boolean isEdgeCurb = (relZ == deckMinZ || relZ == deckMaxZ);
                if (col.bridgeStyle() == SeamlessTerrainField.BridgeStyle.STEEL_TRUSS && onBridge) {
                    buildSteelWarrenTrussColumn(chunk, lx, lz, localX, relZ, railY, deckMinZ, deckMaxZ,
                            minCorr, maxCorr, naturalTopWorldY, waterWorldY, isEdgeCurb);
                } else if (onBridge) {
                    buildGrandStoneArchViaductColumn(chunk, lx, lz, localX, relZ, railY, deckMinZ, deckMaxZ,
                            minCorr, maxCorr, naturalTopWorldY, waterWorldY, isEdgeCurb);
                } else {
                    buildBallastedEmbankmentColumn(chunk, lx, lz, localX, relZ, railY, naturalTopWorldY, isEdgeCurb);
                }

                // 4. Lay Create East-West Tracks on main centerline and parallel passing centerline
                layTracksAtColumn(chunk, lx, lz, railY, relZ);
            }
        }

        // 5. Overhead Electrified Catenary Portal Gantries every 32m (divides 160m & 96m seamlessly!)
        if (Math.floorMod(localX, 32) == 16 && col.portalCutWeight() <= 0.20) {
            buildCatenaryPortalGantryColumn(chunk, lx, lz, relZ, railY, minCorr, maxCorr, naturalTopWorldY);
        }
    }

    /** Create Industrial Steel Warren-Truss Bridge (32m major caisson span / 8m diagonal Warren truss bays). */
    private void buildSteelWarrenTrussColumn(
            LevelChunk chunk,
            int lx,
            int lz,
            int localX,
            int relZ,
            int railY,
            int deckMinZ,
            int deckMaxZ,
            int minCorr,
            int maxCorr,
            int naturalTopWorldY,
            int waterWorldY,
            boolean isEdgeCurb
    ) {
        int mod32 = Math.floorMod(localX, 32);
        int distFromCaisson = Math.min(mod32, 32 - mod32); // 0..16
        int mod8 = Math.floorMod(localX, 8);

        // Deck sub-floor & sleepers
        Block subDeck = (mod8 == 0) ? CreateBlocks.industrialIron() : CreateBlocks.railwayCasing();
        setFast(chunk, lx, railY - 2, lz, subDeck.defaultBlockState());

        if (isEdgeCurb) {
            setFast(chunk, lx, railY - 1, lz, CreateBlocks.industrialIron().defaultBlockState());
        } else {
            boolean underRail = Math.abs(relZ) <= 1 || (env.dualTrack() && Math.abs(relZ - env.parallelTrackRelZ()) <= 1);
            Block sleeper = (underRail && (localX & 1) == 0)
                    ? CreateBlocks.railwayCasing()
                    : ((localX & 3) == 0 ? CreateBlocks.girderAxis(Direction.Axis.Z).getBlock() : Blocks.GRAVEL);
            setFast(chunk, lx, railY - 1, lz,
                    sleeper == CreateBlocks.metalGirder() ? CreateBlocks.girderAxis(Direction.Axis.Z) : sleeper.defaultBlockState());
            // Transverse steel floor-beams tying North & South trusses every 4m
            if ((mod8 & 3) == 0) {
                setFast(chunk, lx, railY - 3, lz, CreateBlocks.girderAxis(Direction.Axis.Z));
            }
        }

        // Under-deck Warren diagonal steel truss girders along BOTH outer fascia planes (deckMinZ & deckMaxZ)
        if (isEdgeCurb && distFromCaisson > 2) {
            int trussTopY = railY - 3;
            int trussBotY = railY - 8;
            setFast(chunk, lx, trussTopY, lz, CreateBlocks.girderAxis(Direction.Axis.X));
            setFast(chunk, lx, trussBotY, lz, CreateBlocks.industrialIron().defaultBlockState());

            // Warren V-diagonal & vertical web members across 8-block bays (depth = 4 blocks: dy in 1..4)
            int dyDiag = (mod8 <= 4) ? mod8 : (8 - mod8); // 0 -> 4 -> 0 V-shape!
            int diagWorldY = trussTopY - dyDiag;
            for (int y = trussBotY + 1; y < trussTopY; y++) {
                if (mod8 == 0 || mod8 == 4) {
                    // Vertical steel posts & brass gusset plates at joints
                    BlockState post = (y == trussTopY - 1 || y == trussBotY + 1)
                            ? CreateBlocks.brassCasing().defaultBlockState()
                            : CreateBlocks.girderAxis(Direction.Axis.Y);
                    setFast(chunk, lx, y, lz, post);
                } else if (Math.abs(y - diagWorldY) <= 0) {
                    setFast(chunk, lx, y, lz, CreateBlocks.weatheredIron().defaultBlockState());
                }
            }
        } else if (!isEdgeCurb && mod8 == 4 && distFromCaisson > 2) {
            // Bottom lateral sway-bracing tie beam every 8m
            setFast(chunk, lx, railY - 8, lz, CreateBlocks.girderAxis(Direction.Axis.Z));
        }

        // Monumental Create Masonry & Copper-Collar Caisson Piers in lake/river every 32m
        boolean inPierZ = (relZ >= deckMinZ && relZ <= deckMinZ + 3)
                || (relZ >= deckMaxZ - 3 && relZ <= deckMaxZ)
                || (env.corridorWidth() >= 16 && Math.abs(relZ - (minCorr + maxCorr) / 2) <= 1);
        if (distFromCaisson <= 2 && inPierZ) {
            int footingBottom = Math.max(MIN_SOLID_WORLD_Y + 1, naturalTopWorldY - 2);
            for (int y = footingBottom; y <= railY - 3; y++) {
                Block pierMat;
                if (y == railY - 3) {
                    pierMat = CreateBlocks.brassCasing();
                } else if (y >= waterWorldY - 1 && y <= waterWorldY + 1) {
                    // Waterline copper anti-erosion caisson collar!
                    pierMat = CreateBlocks.copperCasing();
                } else if (distFromCaisson == 2) {
                    pierMat = (y <= Math.max(naturalTopWorldY + 4, waterWorldY + 2))
                            ? CreateBlocks.polishedCutDeepslate()
                            : Blocks.AIR;
                } else {
                    pierMat = ((railY - y) % 6 == 0)
                            ? CreateBlocks.andesiteCasing()
                            : CreateBlocks.smallDeepslateBricks();
                }
                if (pierMat != Blocks.AIR) {
                    setFast(chunk, lx, y, lz, pierMat.defaultBlockState());
                }
            }
        }
    }

    /** Grand Swiss / Create Multi-Arch Stone Viaduct with Open Spandrel Relief Arches & 2nd-Tier Gorge Arcade! */
    private void buildGrandStoneArchViaductColumn(
            LevelChunk chunk,
            int lx,
            int lz,
            int localX,
            int relZ,
            int railY,
            int deckMinZ,
            int deckMaxZ,
            int minCorr,
            int maxCorr,
            int naturalTopWorldY,
            int waterWorldY,
            boolean isEdgeCurb
    ) {
        int periodicX = Math.floorMod(localX, 16);
        int distFromPier = Math.min(periodicX, 16 - periodicX); // 0..8 (0 = pier center, 8 = arch crown)

        // Upper deck cornice & roadbed
        setFast(chunk, lx, railY - 2, lz, CreateBlocks.polishedLimestone().defaultBlockState());
        if (isEdgeCurb) {
            Block cornice = (distFromPier == 8) ? CreateBlocks.brassCasing() : CreateBlocks.andesiteCasing();
            setFast(chunk, lx, railY - 1, lz, cornice.defaultBlockState());
        } else {
            boolean underRail = Math.abs(relZ) <= 1 || (env.dualTrack() && Math.abs(relZ - env.parallelTrackRelZ()) <= 1);
            Block sleeper = (underRail && (localX & 1) == 0)
                    ? CreateBlocks.railwayCasing()
                    : (((localX + relZ) & 1) == 0 ? Blocks.GRAVEL : Blocks.TUFF);
            setFast(chunk, lx, railY - 1, lz, sleeper.defaultBlockState());
        }

        // Semicircular main arch ring (crown at railY - 4, springing down to railY - 10 at piers)
        double u = (8.0 - distFromPier) / 7.0; // 0 at crown -> ~1 at pier face
        int archBottomY = railY - 4 - (int) Math.round(u * u * 6.0);
        // Open spandrel relief arch window above haunches (distFromPier in 3..4, y in railY-5..railY-4)
        boolean openSpandrelWindow = (distFromPier == 3 || distFromPier == 4);

        for (int y = archBottomY; y <= railY - 3; y++) {
            if (isEdgeCurb || y == railY - 3 || y == archBottomY) {
                if (openSpandrelWindow && (y == railY - 5 || y == railY - 4) && y > archBottomY + 1) {
                    continue; // lacy open spandrel relief cutout!
                }
                Block mat;
                if (y == archBottomY) {
                    mat = (distFromPier == 8) ? CreateBlocks.brassCasing() : CreateBlocks.andesiteCasing();
                } else {
                    mat = CreateBlocks.smallLimestoneBricks();
                }
                setFast(chunk, lx, y, lz, mat.defaultBlockState());
            }
        }

        // Lower Second-Tier Gorge Arcade when viaduct towers > 20m above canyon floor (Pont du Gard style!)
        if (naturalTopWorldY < railY - 20 && distFromPier > 1 && isEdgeCurb) {
            int lowerArchTop = railY - 17;
            int lowerArchBot = lowerArchTop - (int) Math.round(u * u * 3.5);
            for (int y = lowerArchBot; y <= lowerArchTop; y++) {
                Block lowerMat = (y == lowerArchTop)
                        ? CreateBlocks.andesiteCasing()
                        : CreateBlocks.smallAndesiteBricks();
                setFast(chunk, lx, y, lz, lowerMat.defaultBlockState());
            }
        }

        // Tapered Masonry Viaduct Piers with Cutwater River Footings
        boolean inPierZ = (relZ >= deckMinZ && relZ <= deckMinZ + 3)
                || (relZ >= deckMaxZ - 3 && relZ <= deckMaxZ)
                || (env.corridorWidth() >= 16 && Math.abs(relZ - (minCorr + maxCorr) / 2) <= 1);
        if (distFromPier <= 1 && inPierZ) {
            int footingBottom = Math.max(MIN_SOLID_WORLD_Y + 1, naturalTopWorldY - 2);
            for (int y = footingBottom; y <= railY - 3; y++) {
                int depthBelowRail = railY - y;
                Block pierBlock;
                if (depthBelowRail % 8 == 0) {
                    pierBlock = CreateBlocks.andesiteCasing();
                } else if (depthBelowRail > 18) {
                    pierBlock = distFromPier == 1 ? CreateBlocks.deepslatePillar() : CreateBlocks.smallDeepslateBricks();
                } else {
                    pierBlock = distFromPier == 1 ? CreateBlocks.limestonePillar() : CreateBlocks.smallLimestoneBricks();
                }
                setFast(chunk, lx, y, lz, pierBlock.defaultBlockState());
            }
            // Transverse girder cross-bracing deep inside tall gorge piers
            if (distFromPier == 0 && naturalTopWorldY < railY - 18) {
                setFast(chunk, lx, railY - 17, lz, CreateBlocks.girderAxis(Direction.Axis.Z));
            }
        } else if (distFromPier == 2 && inPierZ) {
            // Tapered cutwater plinth at base of tall piers
            int footingTop = Math.max(naturalTopWorldY + 4, waterWorldY + 2);
            if (footingTop < railY - 7) {
                for (int y = Math.max(MIN_SOLID_WORLD_Y + 1, naturalTopWorldY - 2); y <= footingTop; y++) {
                    setFast(chunk, lx, y, lz, CreateBlocks.polishedCutDeepslate().defaultBlockState());
                }
            }
        }
    }

    private static void buildBallastedEmbankmentColumn(
            LevelChunk chunk,
            int lx,
            int lz,
            int localX,
            int relZ,
            int railY,
            int naturalTopWorldY,
            boolean isEdgeCurb
    ) {
        setFast(chunk, lx, railY - 2, lz, CreateBlocks.polishedCutAndesite().defaultBlockState());
        if (isEdgeCurb) {
            setFast(chunk, lx, railY - 1, lz, CreateBlocks.andesiteCasing().defaultBlockState());
        } else {
            Block ballast = ((localX + relZ) & 1) == 0 ? Blocks.GRAVEL : Blocks.TUFF;
            if (relZ == 0 && (localX & 1) == 0) ballast = CreateBlocks.railwayCasing();
            setFast(chunk, lx, railY - 1, lz, ballast.defaultBlockState());
        }
        for (int y = Math.min(naturalTopWorldY, railY - 3); y <= railY - 3; y++) {
            setFast(chunk, lx, y, lz, CreateBlocks.smallAndesiteBricks().defaultBlockState());
        }
    }

    /** Cantilevered pier refuge balconies & low non-obstructing bridge parapet strictly outside clearance. */
    private static void buildOuterBridgeBalconyOrGuardrail(
            LevelChunk chunk,
            int lx,
            int lz,
            int localX,
            int railY,
            SeamlessTerrainField.BridgeStyle style
    ) {
        if (style == SeamlessTerrainField.BridgeStyle.STEEL_TRUSS) {
            int mod8 = Math.floorMod(localX, 8);
            setFast(chunk, lx, railY - 2, lz, CreateBlocks.girderAxis(Direction.Axis.X));
            if (mod8 == 0) {
                setFast(chunk, lx, railY - 1, lz, CreateBlocks.industrialIron().defaultBlockState());
                setFast(chunk, lx, railY, lz, CreateBlocks.girderAxis(Direction.Axis.Y));
                if (Math.floorMod(localX, 16) == 0) {
                    setFast(chunk, lx, railY + 1, lz, Blocks.LANTERN.defaultBlockState());
                }
            }
        } else {
            int distFromPier = Math.min(Math.floorMod(localX, 16), 16 - Math.floorMod(localX, 16));
            if (distFromPier <= 1) {
                // Corbelled stone pier refuge balcony with warm lantern!
                setFast(chunk, lx, railY - 3, lz, CreateBlocks.polishedLimestone().defaultBlockState());
                setFast(chunk, lx, railY - 2, lz, CreateBlocks.smallLimestoneBricks().defaultBlockState());
                setFast(chunk, lx, railY - 1, lz, CreateBlocks.andesiteCasing().defaultBlockState());
                if (distFromPier == 0) {
                    setFast(chunk, lx, railY, lz, Blocks.COBBLESTONE_WALL.defaultBlockState());
                    setFast(chunk, lx, railY + 1, lz, Blocks.LANTERN.defaultBlockState());
                }
            }
        }
    }

    /** Recessed blind-arch masonry retaining wall along portal approaches. */
    private void buildArchedRetainingWallColumn(
            LevelChunk chunk,
            int lx,
            int lz,
            int localX,
            int railY,
            double cutWeight
    ) {
        int wallHeight = 2 + (int) Math.round(cutWeight * (env.trainHeight() + 3));
        int bayX = Math.floorMod(localX, 6);
        boolean pilaster = (bayX == 0 || bayX == 5);
        for (int ry = -2; ry <= wallHeight; ry++) {
            Block b;
            if (ry == wallHeight) {
                b = CreateBlocks.polishedCutAndesite();
            } else if (pilaster || ry == wallHeight - 1) {
                b = CreateBlocks.andesitePillar();
            } else {
                b = (ry <= 0) ? Blocks.MOSSY_STONE_BRICKS : CreateBlocks.smallDeepslateBricks();
            }
            setFast(chunk, lx, railY + ry, lz, b.defaultBlockState());
        }
        if (bayX == 0) {
            setFast(chunk, lx, railY + wallHeight + 1, lz, Blocks.LANTERN.defaultBlockState());
        }
    }

    /**
     * Full Overhead Electrified Catenary Portal Gantry spanning across the railway every 32m.
     * Masts stand at {@code minCorr - 2} and {@code maxCorr + 2}, and the cross-beam spans at
     * {@code railY + clearanceHeight + 2} — 100% outside {@link TrainEnvelope#inClearance(int, int)}.
     */
    private void buildCatenaryPortalGantryColumn(
            LevelChunk chunk,
            int lx,
            int lz,
            int relZ,
            int railY,
            int minCorr,
            int maxCorr,
            int naturalTopWorldY
    ) {
        int northMastZ = minCorr - 2;
        int southMastZ = maxCorr + 2;
        int beamWorldY = railY + env.clearanceHeight() + 2;

        if (relZ == northMastZ || relZ == southMastZ) {
            // On bridges the existing steel beam or masonry balcony carries the mast.
            // Its post replaces the parapet lamp, without a hanging footing underneath.
            int mastBase = naturalTopWorldY < railY - 3 ? railY - 1 : Math.min(naturalTopWorldY, railY - 1);
            for (int y = mastBase; y <= railY - 1; y++) {
                setFast(chunk, lx, y, lz, CreateBlocks.andesiteCasing().defaultBlockState());
            }
            for (int y = railY; y < beamWorldY; y++) {
                setFast(chunk, lx, y, lz, CreateBlocks.girderAxis(Direction.Axis.Y));
            }
            setFast(chunk, lx, beamWorldY, lz, CreateBlocks.andesiteCasing().defaultBlockState());
            setFast(chunk, lx, beamWorldY + 1, lz, Blocks.LANTERN.defaultBlockState());
        } else if (relZ > northMastZ && relZ < southMastZ) {
            setFast(chunk, lx, beamWorldY, lz, CreateBlocks.girderAxis(Direction.Axis.Z));
            // Overhead contact-wire insulator dropper strictly at clearanceHeight + 1 above each track!
            if (relZ == 0 || (env.dualTrack() && relZ == env.parallelTrackRelZ())) {
                setFast(chunk, lx, beamWorldY - 1, lz, Blocks.CHAIN.defaultBlockState());
            }
        }
    }

    private void buildTunnelVaultColumn(
            LevelChunk chunk,
            ScenerySegmentKind segment,
            int lx,
            int lz,
            int localX,
            int relZ,
            int railY,
            int minCorr,
            int maxCorr
    ) {
        int wallMinZ = minCorr - 2;
        int wallMaxZ = maxCorr + 2;
        if (relZ < wallMinZ || relZ > wallMaxZ) {
            return;
        }
        int halfSpan = Math.max(4, (maxCorr - minCorr) / 2 + 1);
        double midZ = (minCorr + maxCorr) * 0.5;
        double normZ = Math.abs(relZ - midZ) / (double) (halfSpan + 1.5);
        int archDrop = (int) Math.round(normZ * normZ * 3.0);
        int ceilingRelY = env.clearanceHeight() + 2 - archDrop;
        int roofShellTopRelY = env.clearanceHeight() + 4;

        setFast(chunk, lx, railY - 2, lz, CreateBlocks.smallDeepslateBricks().defaultBlockState());
        Block ballast = (relZ == 0 || (env.dualTrack() && relZ == env.parallelTrackRelZ()))
                ? CreateBlocks.railwayCasing()
                : ((localX + relZ) & 1) == 0 ? Blocks.TUFF : Blocks.GRAVEL;
        setFast(chunk, lx, railY - 1, lz, ballast.defaultBlockState());

        boolean rib = Math.floorMod(localX, 8) == 0;
        for (int ry = 0; ry <= roofShellTopRelY; ry++) {
            if (relZ == wallMinZ || relZ == wallMaxZ || ry > ceilingRelY) {
                Block wallBlock = rib
                        ? (ry <= 2 ? CreateBlocks.andesiteCasing() : CreateBlocks.industrialIron())
                        : (ry == 1 ? CreateBlocks.polishedCutAndesite() : CreateBlocks.smallDeepslateBricks());
                setFast(chunk, lx, railY + ry, lz, wallBlock.defaultBlockState());
            } else {
                setFast(chunk, lx, railY + ry, lz, Blocks.AIR.defaultBlockState());
            }
        }

        // Warm tunnel wall lighting & copper pipeline niches outside train clearance
        int nicheZNorth = minCorr - 1;
        int nicheZSouth = maxCorr + 1;
        if (relZ == nicheZNorth || relZ == nicheZSouth) {
            if (Math.floorMod(localX, 8) == 4) {
                int lampY = railY + Math.min(env.trainHeight() - 1, 4);
                setFast(chunk, lx, lampY - 1, lz, CreateBlocks.brassCasing().defaultBlockState());
                setFast(chunk, lx, lampY, lz, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
                setFast(chunk, lx, lampY + 1, lz, CreateBlocks.girderAxis(Direction.Axis.Y));
            } else {
                // Continuous industrial copper conduit pipe along lower tunnel wall!
                setFast(chunk, lx, railY + 1, lz, CreateBlocks.copperCasing().defaultBlockState());
            }
        }

        layTracksAtColumn(chunk, lx, lz, railY, relZ);

        // Monumental Create Portal Headwall Facade with Brass Crest & Stepped Wing-Towers
        boolean isPortalFace = (segment == ScenerySegmentKind.TUNNEL_ENTER && (localX == 24 || localX == 25))
                || (segment == ScenerySegmentKind.TUNNEL_EXIT && (localX == 71 || localX == 72));
        if (isPortalFace) {
            for (int ry = roofShellTopRelY + 1; ry <= roofShellTopRelY + 7; ry++) {
                Block crown = ry == roofShellTopRelY + 7 ? CreateBlocks.brassCasing()
                        : ry == roofShellTopRelY + 6 ? CreateBlocks.andesiteCasing()
                        : (relZ == wallMinZ || relZ == wallMaxZ) ? CreateBlocks.deepslatePillar()
                        : CreateBlocks.polishedCutDeepslate();
                setFast(chunk, lx, railY + ry, lz, crown.defaultBlockState());
            }
            if (relZ == wallMinZ || relZ == wallMaxZ || Math.abs(relZ - (int) Math.round(midZ)) <= 1) {
                setFast(chunk, lx, railY + roofShellTopRelY + 8, lz, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
            }
        }
    }

    private void layTracksAtColumn(LevelChunk chunk, int lx, int lz, int railY, int relZ) {
        if (relZ == 0 || (env.dualTrack() && relZ == env.parallelTrackRelZ())) {
            setFast(chunk, lx, railY, lz, CreateBlocks.eastWestTrack());
        }
    }

    /**
     * Populates biome-authentic Vanilla trees (Cherry Blossom Groves, Old-Growth Mega Spruces,
     * Silver Birches, Meadow Oaks, Lush Azaleas), mossy erratic boulders, and meadow haystacks
     * directly into {@link LevelChunkSection}s for ultra-fast pre-departure generation.
     */
    public void populateVegetation(
            ServerLevel sceneryLevel,
            ScenerySegmentKind segment,
            int regionStartChunkX,
            SeamlessTerrainField.ColumnSample[][] sampleGrid,
            List<PlacedSiteMask> buildingMasks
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

        int firstX = ScenerySegmentKind.HALO_CHUNKS_X * 16;
        int lastX = firstX + segment.lengthBlocks() - 1;
        int firstZ = (ScenerySegmentKind.HALF_CHUNKS_Z - ScenerySegmentKind.VISIBLE_HALF_Z) * 16;
        int lastZ = widthZ - firstZ - 1;
        for (int gx = firstX + 3; gx <= lastX; gx += 5) {
            for (int gz = firstZ + 5; gz <= lastZ; gz += 5) {
                int localX = gx - ScenerySegmentKind.HALO_CHUNKS_X * 16;
                int canonicalS = SeamlessTerrainField.surfaceCoordinate(segment, localX);
                int jitterDx = (int) (field.hashUnit(canonicalS * 311L + gz * 977L + 1) * 4) - 2;
                int jitterDz = (int) (field.hashUnit(canonicalS * 613L + gz * 431L + 2) * 4) - 2;
                int jitterX = gx + jitterDx;
                int jitterZ = gz + jitterDz;
                // A halo is never drawn. Keep each feature (including overhanging branches)
                // in one visible segment, but let it freely span ordinary chunk borders.
                int margin = Math.min(Math.min(jitterX - firstX, lastX - jitterX),
                        Math.min(jitterZ - firstZ, lastZ - jitterZ));
                if (margin < 2) continue;

                int treeS = SeamlessTerrainField.surfaceCoordinate(segment, jitterX - ScenerySegmentKind.HALO_CHUNKS_X * 16);
                int worldX = minBlockX + jitterX;
                int worldZ = minBlockZ + jitterZ;
                int relZ = worldZ - TrainEnvelope.SCENERY_CENTER_Z;
                if (relZ >= minTreeSafeZ && relZ <= maxTreeSafeZ) continue;

                SeamlessTerrainField.ColumnSample col = sampleGrid[jitterX][jitterZ];
                if (col.tunnelRoofed() || col.waterfallChannel() || col.snowiness() > 0.76) continue;

                int groundY = railY + col.surfaceRelY();
                if (groundY <= waterWorldY + 1 || groundY > railY + 68) continue;

                int slope = 0;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        var neighbor = sampleGrid[jitterX + dx][jitterZ + dz];
                        int dy = Math.abs(col.surfaceRelY() - neighbor.surfaceRelY());
                        slope = Math.max(slope, neighbor.tunnelRoofed() || neighbor.waterfallChannel() ? 10 : dy);
                    }
                }
                if (slope > 2) continue;

                boolean blocked = false;
                for (PlacedSiteMask mask : buildingMasks) {
                    if (mask.containsXZ(worldX, worldZ, 5)) {
                        blocked = true;
                        break;
                    }
                }
                if (blocked) continue;

                double densityRoll = field.hashUnit(treeS * 1301L + relZ * 2089L + 79L);
                double variant = field.hashUnit(treeS * 4099L + relZ * 5171L + 9);

                // Biome-specific density so Meadow Plains stay airy & open while Taiga/Cherry feel lush!
                double maxTreeThreshold = switch (col.biome()) {
                    case MEADOW_PLAINS -> 0.14;
                    case FJORD_LAKE -> 0.28;
                    case CHERRY_GROVE -> 0.44;
                    case WATERFALL_GORGE -> 0.42;
                    case ALPINE_SNOW -> 0.34;
                    case OLD_GROWTH_TAIGA -> 0.56;
                };

                if (densityRoll <= maxTreeThreshold) {
                    int radius = col.biome() == SeamlessTerrainField.BiomeZone.CHERRY_GROVE ? 5 : 3;
                    if (margin >= radius) placeBiomeTreeFast(sceneryLevel, worldX, groundY + 1, worldZ, col, variant);
                } else if (col.biome() == SeamlessTerrainField.BiomeZone.OLD_GROWTH_TAIGA && densityRoll > 0.90 && slope <= 1) {
                    placeMossyBoulderFast(sceneryLevel, worldX, groundY, worldZ, minBlockX, minBlockX + widthX - 1, variant);
                } else if (col.biome() == SeamlessTerrainField.BiomeZone.MEADOW_PLAINS && densityRoll > 0.95 && slope <= 1) {
                    placeMeadowHaystackFast(sceneryLevel, worldX, groundY + 1, worldZ, minBlockX, minBlockX + widthX - 1);
                }
            }
        }
    }

    /** Build a small, per-tree candidate set. Only face-connected leaves can survive
     * collision with a cliff. No decay updates or world-wide cleanup pass are needed. */
    private static final class TreePlan {
        private static final Direction[] FACES = Direction.values();
        private final Long2ObjectOpenHashMap<BlockState> wood = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<BlockState> leaves = new Long2ObjectOpenHashMap<>();

        void log(int x, int y, int z, BlockState state) {
            wood.put(BlockPos.asLong(x, y, z), state);
        }

        void leaf(int x, int y, int z, BlockState state) {
            long key = BlockPos.asLong(x, y, z);
            if (!wood.containsKey(key)) leaves.put(key, state);
        }

        void place(ServerLevel level, boolean snowy) {
            LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
            for (long p : wood.keySet()) {
                var existing = getWorldFast(level, BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p));
                if (!existing.canBeReplaced() || !existing.getFluidState().isEmpty()) return;
                queue.enqueue(p);
            }
            int planned = leaves.size();
            Long2ObjectOpenHashMap<BlockState> canopy = new Long2ObjectOpenHashMap<>();
            while (!queue.isEmpty()) {
                long p = queue.dequeueLong();
                for (Direction face : FACES) {
                    long next = BlockPos.offset(p, face);
                    BlockState leaf = leaves.remove(next);
                    if (leaf == null || !getWorldFast(level, BlockPos.getX(next), BlockPos.getY(next),
                            BlockPos.getZ(next)).isAir()) continue;
                    canopy.put(next, leaf);
                    queue.enqueue(next);
                }
            }
            if (canopy.size() < Math.max(12, planned / 2)) return;
            wood.long2ObjectEntrySet().fastForEach(entry -> write(level, entry.getLongKey(), entry.getValue()));
            canopy.long2ObjectEntrySet().fastForEach(entry -> write(level, entry.getLongKey(), entry.getValue()));
            if (snowy) {
                for (long p : canopy.keySet()) {
                    long above = BlockPos.offset(p, Direction.UP);
                    if (getWorldFast(level, BlockPos.getX(above), BlockPos.getY(above), BlockPos.getZ(above)).isAir()) {
                        write(level, above, Blocks.SNOW.defaultBlockState());
                    }
                }
            }
        }

        private static void write(ServerLevel level, long pos, BlockState state) {
            int x = BlockPos.getX(pos), z = BlockPos.getZ(pos);
            setFast(level.getChunk(x >> 4, z >> 4), x & 15, BlockPos.getY(pos), z & 15, state);
        }
    }

    private static void placeBiomeTreeFast(
            ServerLevel level,
            int x,
            int baseY,
            int z,
            SeamlessTerrainField.ColumnSample col,
            double variant
    ) {
        Block ground = getWorldFast(level, x, baseY - 1, z).getBlock();
        if (ground != Blocks.GRASS_BLOCK && ground != Blocks.DIRT && ground != Blocks.PODZOL
                && ground != Blocks.COARSE_DIRT && ground != Blocks.SNOW_BLOCK && ground != Blocks.MOSS_BLOCK) {
            return;
        }

        TreePlan tree = new TreePlan();
        if (col.biome() == SeamlessTerrainField.BiomeZone.CHERRY_GROVE) {
            placeCherryBlossomTreeFast(tree, x, baseY, z, variant);
            tree.place(level, false);
            return;
        }

        boolean conifer = col.biome() == SeamlessTerrainField.BiomeZone.ALPINE_SNOW
                || col.biome() == SeamlessTerrainField.BiomeZone.OLD_GROWTH_TAIGA
                || (col.biome() == SeamlessTerrainField.BiomeZone.FJORD_LAKE && variant < 0.72);
        boolean snowy = col.snowiness() > 0.45;

        if (conifer) {
            int height = 9 + (int) (variant * 8.0); // 9..16 tall spruce/pine
            BlockState log = Blocks.SPRUCE_LOG.defaultBlockState();
            BlockState leaves = Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
            for (int dy = 0; dy < height - 1; dy++) {
                tree.log(x, baseY + dy, z, log);
            }
            for (int dy = 3; dy <= height + 1; dy++) {
                int tier = height + 1 - dy;
                int radius = dy == height + 1 ? 0 : Math.min(3, (tier / 2) + (dy % 2 == 0 ? 1 : 0));
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx == 0 && dz == 0 && dy < height - 1) continue;
                        if (dx * dx + dz * dz > radius * radius + 1) continue;
                        tree.leaf(x + dx, baseY + dy, z + dz, leaves);
                    }
                }
            }
        } else {
            boolean birch = col.biome() == SeamlessTerrainField.BiomeZone.MEADOW_PLAINS && variant > 0.55;
            boolean lushAzalea = col.biome() == SeamlessTerrainField.BiomeZone.WATERFALL_GORGE;
            int height = birch ? (7 + (int) (variant * 4.0)) : (5 + (int) (variant * 4.0));
            BlockState log = (birch ? Blocks.BIRCH_LOG : Blocks.OAK_LOG).defaultBlockState();
            Block leafBlock = birch ? Blocks.BIRCH_LEAVES
                    : lushAzalea ? (variant > 0.45 ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.AZALEA_LEAVES)
                    : Blocks.OAK_LEAVES;
            BlockState leaves = leafBlock.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
            for (int dy = 0; dy < height - 1; dy++) {
                tree.log(x, baseY + dy, z, log);
            }
            for (int dy = height - 3; dy <= height + 1; dy++) {
                int radius = (dy == height + 1 || dy == height - 3) ? 1 : 2;
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx == 0 && dz == 0 && dy < height - 1) continue;
                        if (Math.abs(dx) == radius && Math.abs(dz) == radius && dy >= height) continue;
                        tree.leaf(x + dx, baseY + dy, z + dz, leaves);
                    }
                }
            }
        }
        tree.place(level, snowy && conifer);
    }

    /** Branching Vanilla 1.20 Cherry Blossom tree with wide flat-layered pink canopy & curved boughs! */
    private static void placeCherryBlossomTreeFast(
            TreePlan tree,
            int x,
            int baseY,
            int z,
            double variant
    ) {
        BlockState trunk = Blocks.CHERRY_LOG.defaultBlockState();
        BlockState branchX = Blocks.CHERRY_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        BlockState branchZ = Blocks.CHERRY_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
        BlockState leaves = Blocks.CHERRY_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);

        int trunkH = 5 + (int) (variant * 3.0);
        int leanDir = variant < 0.5 ? 1 : -1;
        for (int dy = 0; dy < trunkH; dy++) {
            int ox = dy >= 3 ? leanDir : 0;
            tree.log(x + ox, baseY + dy, z, trunk);
        }
        tree.log(x, baseY + 3, z, branchX);
        // Horizontal spreading cherry boughs
        int topY = baseY + trunkH - 1;
        for (int b = 1; b <= 2; b++) {
            tree.log(x + leanDir + b, topY, z, branchX);
            tree.log(x + leanDir - b, topY - 1, z, branchX);
            tree.log(x + leanDir, topY, z + b * leanDir, branchZ);
        }

        // Dual flat-umbrella pink cherry blossom canopy clusters + drooping petal tips
        placeCherryCanopyPad(tree, x + leanDir + 1, topY + 1, z, 3, leaves);
        placeCherryCanopyPad(tree, x - 1, topY, z - leanDir, 2, leaves);
    }

    private static void placeCherryCanopyPad(
            TreePlan tree,
            int cx,
            int cy,
            int cz,
            int radius,
            BlockState leaves
    ) {
        for (int dy = -1; dy <= 1; dy++) {
            int r = dy == 0 ? radius : Math.max(1, radius - 1);
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > r * r + 1) continue;
                    tree.leaf(cx + dx, cy + dy, cz + dz, leaves);
                }
            }
        }
    }

    private static void placeMossyBoulderFast(
            ServerLevel level,
            int x,
            int groundY,
            int z,
            int minSegX,
            int maxSegX,
            double variant
    ) {
        int r = variant > 0.5 ? 2 : 1;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = 0; dy <= r; dy++) {
                    if (dx * dx + dz * dz + dy * dy > r * r + 1) continue;
                    Block rock = ((dx + dz + dy) & 1) == 0 ? Blocks.MOSSY_COBBLESTONE : Blocks.ANDESITE;
                    setWorldBounded(level, x + dx, groundY + dy, z + dz, minSegX, maxSegX, rock.defaultBlockState());
                }
            }
        }
        if (getWorldFast(level, x, groundY + r + 1, z).isAir()) {
            setWorldBounded(level, x, groundY + r + 1, z, minSegX, maxSegX, Blocks.MOSS_CARPET.defaultBlockState());
        }
    }

    private static void placeMeadowHaystackFast(
            ServerLevel level,
            int x,
            int baseY,
            int z,
            int minSegX,
            int maxSegX
    ) {
        BlockState hayY = Blocks.HAY_BLOCK.defaultBlockState();
        BlockState hayX = Blocks.HAY_BLOCK.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        setWorldBounded(level, x, baseY, z, minSegX, maxSegX, hayY);
        setWorldBounded(level, x + 1, baseY, z, minSegX, maxSegX, hayX);
        setWorldBounded(level, x, baseY, z + 1, minSegX, maxSegX, hayY);
        setWorldBounded(level, x, baseY + 1, z, minSegX, maxSegX, hayY);
    }

    public record PlacedSiteMask(int minX, int minZ, int maxX, int maxZ) {
        public boolean containsXZ(int x, int z, int margin) {
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin;
        }
    }

    private static void setWorldBounded(
            ServerLevel level,
            int worldX,
            int worldY,
            int worldZ,
            int minSegX,
            int maxSegX,
            BlockState state
    ) {
        if (worldX < minSegX || worldX > maxSegX) return;
        int minZ = -ScenerySegmentKind.HALF_CHUNKS_Z * 16;
        int maxZ = (ScenerySegmentKind.HALF_CHUNKS_Z + 1) * 16 - 1;
        if (worldZ < minZ || worldZ > maxZ) return;
        LevelChunk chunk = level.getChunk(worldX >> 4, worldZ >> 4);
        setFast(chunk, worldX & 15, worldY, worldZ & 15, state);
    }

    private static BlockState getWorldFast(ServerLevel level, int worldX, int worldY, int worldZ) {
        if (worldY < level.getMinBuildHeight() || worldY >= level.getMaxBuildHeight()) {
            return Blocks.AIR.defaultBlockState();
        }
        int minZ = -ScenerySegmentKind.HALF_CHUNKS_Z * 16;
        int maxZ = (ScenerySegmentKind.HALF_CHUNKS_Z + 1) * 16 - 1;
        if (worldZ < minZ || worldZ > maxZ) {
            return Blocks.AIR.defaultBlockState();
        }
        LevelChunk chunk = level.getChunk(worldX >> 4, worldZ >> 4);
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(worldY));
        if (section.hasOnlyAir()) {
            return Blocks.AIR.defaultBlockState();
        }
        return section.getBlockState(worldX & 15, worldY & 15, worldZ & 15);
    }

    static void setFast(LevelChunk chunk, int lx, int worldY, int lz, BlockState state) {
        if (worldY < chunk.getMinBuildHeight() || worldY >= chunk.getMaxBuildHeight()) {
            return;
        }
        int sectionIndex = chunk.getSectionIndex(worldY);
        LevelChunkSection section = chunk.getSection(sectionIndex);
        section.setBlockState(lx & 15, worldY & 15, lz & 15, state, false);
    }
}
