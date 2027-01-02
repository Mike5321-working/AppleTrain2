package com.mike5321.appletrain.scenery;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LevelSimulatedReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * High-throughput real-chunk generator for the Apocalyptic Glacial railway world
 * (末日冰川、冰封湖泊、全雪覆盖、冰刺、枯萎树梢与破败废墟), writing directly into
 * {@code LevelChunkSection} palettes in {@code ServerLevel(appletrain:scenery)}.
 */
public final class SceneryTerrainBuilder {
    /** Lowest solid sub-crust Y generated in scenery chunks (eliminates 104 invisible underground layers). */
    public static final int MIN_SOLID_WORLD_Y = 40;
    static final int MAX_BUILD_Y = 256;

    private static final BlockState[] SNOW_LAYERS = new BlockState[9];

    static {
        SNOW_LAYERS[0] = Blocks.AIR.defaultBlockState();
        for (int layers = 1; layers <= 8; layers++) {
            SNOW_LAYERS[layers] = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers);
        }
    }

    private final SeamlessTerrainField field;
    private final TrainEnvelope env;
    private final BlockState[][] strata = new BlockState[SeamlessTerrainField.BiomeZone.values().length][18];
    private final BlockState layeredDeepslate = CreateBlocks.layeredDeepslate().defaultBlockState();

    public SceneryTerrainBuilder(SeamlessTerrainField field) {
        this.field = field;
        this.env = field.envelope();
        for (var zone : SeamlessTerrainField.BiomeZone.values()) {
            var palette = strata[zone.ordinal()];
            for (int band = 0; band < palette.length; band++) {
                palette[band] = stratumMaterial(zone, band).defaultBlockState();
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
            RailwayProfile profile
    ) {
        int totalChunksX = segment.totalGeneratedChunksX();
        int clampedStart = Math.max(0, relChunkXStart);
        int clampedEnd = Math.min(totalChunksX, relChunkXEndExclusive);
        if (clampedStart >= clampedEnd) return;

        for (int cx = clampedStart; cx < clampedEnd; cx++) {
            for (int cz = -ScenerySegmentKind.HALF_CHUNKS_Z; cz <= ScenerySegmentKind.HALF_CHUNKS_Z; cz++) {
                buildChunk(sceneryLevel, sceneryLevel.getChunk(regionStartChunkX + cx, cz), segment, cx, cz, profile);
            }
        }
    }

    void buildChunk(ServerLevel level, LevelChunk chunk, ScenerySegmentKind segment, int cx, int cz,
                    RailwayProfile profile) {
        resetChunkInstant(level, chunk, level.registryAccess().registryOrThrow(Registries.BIOME),
                level.getChunkSource().getLightEngine());
        populateChunkTerrain(chunk, segment, cx, cz, segment.totalGeneratedChunksX() * 16,
                ScenerySegmentKind.TOTAL_CHUNKS_Z * 16, -ScenerySegmentKind.HALF_CHUNKS_Z * 16, profile);
        populateTrackTurnBlockEntities(level, chunk, cx, profile);
        chunk.setUnsaved(true);
    }

    private static void populateTrackTurnBlockEntities(
            ServerLevel level,
            LevelChunk chunk,
            int relChunkX,
            RailwayProfile profile
    ) {
        if (profile.turnEndpoints().isEmpty()) return;
        int minGx = relChunkX * 16;
        int minWorldX = chunk.getPos().getMinBlockX();
        int minWorldZ = chunk.getPos().getMinBlockZ();
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        for (RailwayProfile.TurnEndpoint endpoint : profile.turnEndpoints()) {
            int lx = endpoint.gx() - minGx;
            if (lx < 0 || lx >= 16) continue;
            int worldZ = TrainEnvelope.SCENERY_CENTER_Z + endpoint.relZ();
            int lz = worldZ - minWorldZ;
            if (lz < 0 || lz >= 16) continue;
            BlockPos worldPos = new BlockPos(minWorldX + lx, railY, worldZ);
            BlockState state = chunk.getBlockState(worldPos);
            if (state.getBlock() instanceof EntityBlock entityBlock) {
                BlockEntity be = entityBlock.newBlockEntity(worldPos, state);
                if (be != null) {
                    // Attach ServerLevel before loadWithComponents so Create's client-dist WorldAttached
                    // hooks never see a null LevelAccessor on an integrated singleplayer server.
                    be.setLevel(level);
                    be.loadWithComponents(endpoint.toBlockEntityTag(), level.registryAccess());
                    chunk.setBlockEntity(be);
                }
            }
        }
    }

    /** Full single-call segment terrain builder (used by synchronous immediate generation & GameTests). */
    public void buildSegmentTerrain(
            ServerLevel sceneryLevel,
            ScenerySegmentKind segment,
            int regionStartChunkX,
            RailwayProfile profile
    ) {
        buildSegmentTerrainSlice(
                sceneryLevel,
                segment,
                regionStartChunkX,
                0,
                segment.totalGeneratedChunksX(),
                profile
        );
    }

    /**
     * O(1) section reset + BlockEntity purge + snowy biome assignment + LightEngine section reset
     * so every scenery chunk renders with Vanilla snowy_plains atmosphere and clean skylight.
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
            RailwayProfile profile
    ) {
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int lakeIceWorldY = railY + SeamlessTerrainField.WATER_REL_Y;
        int snowPondIceWorldY = railY + SeamlessTerrainField.SNOW_POND_REL_Y;
        var sampleGrid = profile.terrain();

        for (int lx = 0; lx < 16; lx++) {
            int gx = relChunkX * 16 + lx;
            int localX = gx - ScenerySegmentKind.HALO_CHUNKS_X * 16;
            int canonicalS = SeamlessTerrainField.surfaceCoordinate(segment, localX);
            RailwayProfile.Section section = profile.sections()[gx];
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

                boolean perchedSnowPond = !col.tunnelRoofed()
                        && col.biome() == SeamlessTerrainField.BiomeZone.SNOWY_WASTELAND
                        && !col.viaductZone()
                        && topWorldY < snowPondIceWorldY
                        && section.distanceOutside(relZ) > 8;
                int localIceLevel = perchedSnowPond ? snowPondIceWorldY : lakeIceWorldY;

                // 1. Cold Vanilla geological strata, glacier ice beds & full snow-block mantle
                for (int y = bottomWorldY; y <= topWorldY; y++) {
                    int relY = y - railY;
                    BlockState state = pickStratumBlock(y, bottomWorldY, relY, topRelY, slope, localIceLevel, col);
                    setFast(chunk, lx, y, lz, state);
                }

                // 2. 3D natural ice-and-crag overhangs on distant glacial ridges (capped with snow)
                int highestPlacedY = topWorldY;
                if (!col.tunnelRoofed() && slope >= 3) {
                    boolean belowSolid = true;
                    int highestNeighbor = Math.max(Math.max(sx0, sx1), Math.max(sz0, sz1));
                    for (int dy = 1; dy <= 6 && topWorldY + dy <= MAX_BUILD_Y; dy++) {
                        int relY = topRelY + dy;
                        if (!belowSolid && relY > highestNeighbor) break;
                        belowSolid = field.hasCliffOverhang(segment, localX, relY, relZ, col);
                        if (belowSolid) {
                            BlockState ledge = dy >= 4 ? Blocks.SNOW_BLOCK.defaultBlockState() : selectCliffStratum(relY, col);
                            setFast(chunk, lx, topWorldY + dy, lz, ledge);
                            highestPlacedY = topWorldY + dy;
                        }
                    }
                }

                // 3. Frozen Lakes, Cracked Pack-Ice Bays, Tundra Ice Ponds & 3-Tier Frozen Glacial Icefalls!
                if (!col.tunnelRoofed()) {
                    if (topWorldY < localIceLevel) {
                        populateFrozenWaterColumn(chunk, lx, lz, canonicalS, relZ, topWorldY, localIceLevel,
                                section.distanceOutside(relZ), col);
                    }

                    // 3-Tier Frozen Glacial Icefall (冰川冰瀑: PACKED_ICE + BLUE_ICE + ICE + SNOW_BLOCK)
                    if (section.distanceOutside(relZ) > 2 && col.icefallChannel() && col.icefallTopRelY() > topRelY) {
                        int icfTopWorld = Math.min(MAX_BUILD_Y - 2, railY + col.icefallTopRelY());
                        int icfStart = Math.max(lakeIceWorldY + 1, topWorldY + 1);
                        for (int y = icfStart; y <= icfTopWorld; y++) {
                            Block iceMat;
                            if (y == icfTopWorld && ((canonicalS + relZ) & 3) == 0) {
                                iceMat = Blocks.SNOW_BLOCK;
                            } else if (((y + canonicalS) & 3) == 0 || col.iceSheetMix() > 0.70) {
                                iceMat = Blocks.BLUE_ICE;
                            } else if (((y + relZ) & 3) == 1) {
                                iceMat = Blocks.ICE;
                            } else {
                                iceMat = Blocks.PACKED_ICE;
                            }
                            setFast(chunk, lx, y, lz, iceMat.defaultBlockState());
                        }
                        if (icfTopWorld + 1 < MAX_BUILD_Y) {
                            setFast(chunk, lx, icfTopWorld + 1, lz, SNOW_LAYERS[Math.min(4, col.snowLayers())]);
                        }
                    }

                    // Frozen ice-rime mounds & icicle shards at the base of frozen icefall tiers
                    if (section.distanceOutside(relZ) > 2 && col.icefallFrost() > 0.44) {
                        int frostBaseY = col.icefallChannel()
                                ? Math.max(lakeIceWorldY, Math.min(MAX_BUILD_Y - 4, railY + col.icefallTopRelY()))
                                : Math.max(lakeIceWorldY, highestPlacedY);
                        double frostRoll = field.hashUnit(canonicalS * 4933L + relZ * 8191L + 37L);
                        if (frostRoll < col.icefallFrost() * 0.78) {
                            Block rimeLow = frostRoll < 0.40 ? Blocks.PACKED_ICE
                                    : frostRoll < 0.68 ? Blocks.BLUE_ICE
                                    : Blocks.SNOW_BLOCK;
                            setFast(chunk, lx, frostBaseY, lz, rimeLow.defaultBlockState());
                            if (col.icefallFrost() > 0.74 && frostRoll < 0.42) {
                                Block rimeMid = frostRoll < 0.22 ? Blocks.LIGHT_BLUE_STAINED_GLASS_PANE : Blocks.PACKED_ICE;
                                setFast(chunk, lx, frostBaseY + 1, lz, rimeMid.defaultBlockState());
                                if (rimeMid == Blocks.PACKED_ICE) {
                                    setFast(chunk, lx, frostBaseY + 2, lz, SNOW_LAYERS[2]);
                                }
                            } else {
                                setFast(chunk, lx, frostBaseY + 1, lz, SNOW_LAYERS[2]);
                            }
                        }
                    }
                }

                // 4. Universal Multi-Layer Vanilla Snow Blanket & Sparse Withered Permafrost Shrubs
                if (!col.tunnelRoofed() && highestPlacedY >= localIceLevel + 1 && slope <= 3
                        && section.distanceOutside(relZ) > 3
                        && !col.icefallChannel() && col.icefallFrost() < 0.25) {
                    decorateSnowCover(chunk, lx, lz, canonicalS, relZ, highestPlacedY, slope,
                            section.distanceOutside(relZ), col);
                }

                // 5. Cold Weathered Railway Engineering: Frozen-Collar Steel Warren-Truss Bridges,
                //    Weathered Stone-Arch Viaducts, Catenary Portal Gantries & Lit Mountain Tunnels!
                buildRailwayEngineeringColumn(chunk, segment, lx, lz, localX, relZ, highestPlacedY, lakeIceWorldY, col, section);
            }
        }
    }

    /**
     * Builds realistic frozen lakes, shattered pack-ice bays, and tundra ponds:
     * cold sub-ice water beneath a solid cracked surface sheet of {@link Blocks#ICE},
     * {@link Blocks#PACKED_ICE}, {@link Blocks#BLUE_ICE} pressure fractures, snow-drifted floes,
     * and occasional protruding ice pressure ridges.
     */
    private void populateFrozenWaterColumn(
            LevelChunk chunk,
            int lx,
            int lz,
            int canonicalS,
            int relZ,
            int bedWorldY,
            int iceWorldY,
            int distanceOutsideCorridor,
            SeamlessTerrainField.ColumnSample col
    ) {
        int waterDepth = iceWorldY - bedWorldY;
        double mix = col.iceSheetMix();
        int soil = col.soilMix();
        double floeRoll = field.hashUnit(canonicalS * 6151L + relZ * 3571L + 113L);

        // Thick pack/blue ice floes freeze 2 blocks deep; clear translucent lake ice sits 1 block over dark sub-ice water
        boolean blueFracture = mix > 0.77 || (waterDepth >= 5 && soil == 0 && mix > 0.66);
        boolean packedFloe = !blueFracture && (mix > 0.46 || waterDepth == 1);
        boolean snowShelf = waterDepth == 1 && soil >= 5;

        int iceThickness = (waterDepth <= 1) ? 1 : ((blueFracture || packedFloe) ? Math.min(2, waterDepth) : 1);
        int waterTop = iceWorldY - iceThickness;

        for (int y = bedWorldY + 1; y <= waterTop; y++) {
            setFast(chunk, lx, y, lz, Blocks.WATER.defaultBlockState());
        }

        Block surfaceIce = snowShelf ? Blocks.SNOW_BLOCK
                : blueFracture ? Blocks.BLUE_ICE
                : packedFloe ? Blocks.PACKED_ICE
                : Blocks.ICE;
        for (int y = waterTop + 1; y <= iceWorldY; y++) {
            Block layerMat = (y < iceWorldY && surfaceIce == Blocks.SNOW_BLOCK) ? Blocks.PACKED_ICE : surfaceIce;
            setFast(chunk, lx, y, lz, layerMat.defaultBlockState());
        }

        // Wind-blown snow patches & occasional heaved pack-ice pressure ridges out on the frozen lake
        if (distanceOutsideCorridor > 6) {
            if (snowShelf) {
                setFast(chunk, lx, iceWorldY + 1, lz, SNOW_LAYERS[Math.min(3, col.snowLayers())]);
            } else if (packedFloe && mix > 0.54 && mix < 0.66) {
                setFast(chunk, lx, iceWorldY + 1, lz, SNOW_LAYERS[1 + (soil & 1)]);
            } else if (blueFracture && waterDepth >= 4 && distanceOutsideCorridor > 14 && floeRoll < 0.032) {
                // Protruding shattered pressure-ridge ice hummock on the frozen lake!
                Block ridgeIce = floeRoll < 0.012 ? Blocks.BLUE_ICE : Blocks.PACKED_ICE;
                setFast(chunk, lx, iceWorldY + 1, lz, ridgeIce.defaultBlockState());
                setFast(chunk, lx, iceWorldY + 2, lz, SNOW_LAYERS[1]);
            }
        }
    }

    private BlockState pickStratumBlock(
            int worldY,
            int bottomWorldY,
            int relY,
            int topRelY,
            int slope,
            int localIceLevel,
            SeamlessTerrainField.ColumnSample col
    ) {
        if (worldY <= bottomWorldY) {
            return Blocks.DEEPSLATE.defaultBlockState();
        }
        int depth = topRelY - relY;
        int surfaceWorldY = TrainEnvelope.SCENERY_RAIL_Y + topRelY;
        boolean underIce = surfaceWorldY < localIceLevel;
        int mix = col.soilMix();

        if (depth == 0) {
            if (underIce) {
                int waterDepth = localIceLevel - surfaceWorldY;
                if (waterDepth <= 2) {
                    return (mix < 2 ? Blocks.PACKED_ICE : mix < 6 ? Blocks.GRAVEL : Blocks.COBBLESTONE).defaultBlockState();
                }
                return (mix == 0 ? Blocks.BLUE_ICE
                        : mix < 3 ? Blocks.PACKED_ICE
                        : mix < 5 ? Blocks.CLAY
                        : Blocks.GRAVEL).defaultBlockState();
            }

            // Frozen rime cliff halo around glacial icefalls
            if (col.icefallRimeZone()) {
                if (slope >= 3) {
                    return (mix < 2 ? Blocks.BLUE_ICE
                            : mix < 5 ? Blocks.PACKED_ICE
                            : Blocks.CALCITE).defaultBlockState();
                }
                return (mix < 3 ? Blocks.PACKED_ICE : Blocks.SNOW_BLOCK).defaultBlockState();
            }

            // Steep Vanilla frozen_peaks / jagged_peaks rock & ice cliff faces (slope >= 4)
            if (slope >= 4) {
                if (col.biome() == SeamlessTerrainField.BiomeZone.GLACIER_ICE_FIELD && mix < 4) {
                    return (mix == 0 ? Blocks.BLUE_ICE : Blocks.PACKED_ICE).defaultBlockState();
                }
                return selectCliffStratum(relY, col);
            }

            // Glacier ice-field ribbons & high jagged glacier blue/packed ice streaks
            if (col.biome() == SeamlessTerrainField.BiomeZone.GLACIER_ICE_FIELD) {
                if (mix == 0) return Blocks.BLUE_ICE.defaultBlockState();
                if (mix <= 2) return Blocks.PACKED_ICE.defaultBlockState();
                if (slope <= 1 && mix == 7) return Blocks.POWDER_SNOW.defaultBlockState();
                return Blocks.SNOW_BLOCK.defaultBlockState();
            }

            if (col.biome() == SeamlessTerrainField.BiomeZone.JAGGED_GLACIER_PEAKS && relY > 28) {
                if (mix == 0) return Blocks.BLUE_ICE.defaultBlockState();
                if (mix <= 2) return Blocks.PACKED_ICE.defaultBlockState();
                if (slope == 3 && mix == 6) return Blocks.CALCITE.defaultBlockState();
                return Blocks.SNOW_BLOCK.defaultBlockState();
            }

            // Wind-scoured rocky shoulder accents (still topped by snow layers in decorateSnowCover!)
            if (slope == 3 && mix >= 6) {
                return (mix == 6 ? Blocks.CALCITE : Blocks.STONE).defaultBlockState();
            }

            // Frozen lake shoreline frost crust
            if (surfaceWorldY == localIceLevel + 1 && slope <= 1 && mix == 0) {
                return Blocks.PACKED_ICE.defaultBlockState();
            }

            // Deep powder-snow drift pockets across the snow wasteland
            if (slope <= 1 && mix == 7 && relY >= -4) {
                return Blocks.POWDER_SNOW.defaultBlockState();
            }

            return Blocks.SNOW_BLOCK.defaultBlockState();
        }

        if (depth <= 3 && slope < 4) {
            if (col.biome() == SeamlessTerrainField.BiomeZone.GLACIER_ICE_FIELD
                    || (col.biome() == SeamlessTerrainField.BiomeZone.JAGGED_GLACIER_PEAKS && relY > 24)) {
                return (mix < 3 ? Blocks.PACKED_ICE : Blocks.CALCITE).defaultBlockState();
            }
            if (depth == 1) {
                return (mix < 5 ? Blocks.SNOW_BLOCK : Blocks.COARSE_DIRT).defaultBlockState();
            }
            return (mix < 3 ? Blocks.COARSE_DIRT : mix < 6 ? Blocks.GRAVEL : Blocks.TUFF).defaultBlockState();
        }

        return selectCliffStratum(relY, col);
    }

    private BlockState selectCliffStratum(int relY, SeamlessTerrainField.ColumnSample col) {
        int layer = relY + col.stratumShift();
        if (relY < -26) return (layer & 7) == 0 ? layeredDeepslate : Blocks.DEEPSLATE.defaultBlockState();
        var palette = strata[col.biome().ordinal()];
        return palette[Math.floorMod(layer, palette.length)];
    }

    /** Vanilla-authentic cold alpine/glacial rock & ice strata (no lush green or warm desert rocks). */
    private static Block stratumMaterial(SeamlessTerrainField.BiomeZone biome, int band) {
        return switch (biome) {
            case GLACIER_ICE_FIELD -> {
                if (band < 4) yield Blocks.PACKED_ICE;
                if (band < 6) yield Blocks.BLUE_ICE;
                if (band < 10) yield Blocks.CALCITE;
                if (band < 14) yield CreateBlocks.layeredCalcite();
                yield Blocks.STONE;
            }
            case JAGGED_GLACIER_PEAKS -> {
                if (band < 4) yield Blocks.CALCITE;
                if (band < 7) yield CreateBlocks.layeredCalcite();
                if (band < 10) yield Blocks.PACKED_ICE;
                if (band < 14) yield Blocks.ANDESITE;
                yield Blocks.STONE;
            }
            case FROZEN_CREVASSE -> {
                if (band < 3) yield Blocks.DEEPSLATE;
                if (band < 6) yield CreateBlocks.layeredTuff();
                if (band < 9) yield Blocks.PACKED_ICE;
                if (band < 13) yield Blocks.ANDESITE;
                yield Blocks.TUFF;
            }
            case FROZEN_LAKE, SNOWY_WASTELAND -> {
                if (band < 5) yield Blocks.STONE;
                if (band < 9) yield Blocks.ANDESITE;
                if (band < 12) yield Blocks.CALCITE;
                if (band < 15) yield Blocks.TUFF;
                yield Blocks.COBBLESTONE;
            }
        };
    }

    private void decorateSnowCover(
            LevelChunk chunk,
            int lx,
            int lz,
            int canonicalS,
            int relZ,
            int topWorldY,
            int slope,
            int distanceOutside,
            SeamlessTerrainField.ColumnSample col
    ) {
        if (topWorldY + 1 >= MAX_BUILD_Y) return;
        double roll = field.hashUnit(canonicalS * 7349L + relZ * 9157L);

        // Sparse withered dead shrub poking through wind-scoured permafrost on the open wasteland
        if (slope <= 1 && distanceOutside > 9 && roll < 0.0085
                && (col.biome() == SeamlessTerrainField.BiomeZone.SNOWY_WASTELAND
                || col.biome() == SeamlessTerrainField.BiomeZone.FROZEN_LAKE)) {
            setFast(chunk, lx, topWorldY, lz, Blocks.COARSE_DIRT.defaultBlockState());
            setFast(chunk, lx, topWorldY + 1, lz, Blocks.DEAD_BUSH.defaultBlockState());
            return;
        }

        int layers = slope >= 3 ? 1 : col.snowLayers();
        setFast(chunk, lx, topWorldY + 1, lz, SNOW_LAYERS[Mth.clamp(layers, 1, 5)]);
    }

    /**
     * Builds cold, weathered railway civil engineering strictly respecting {@link TrainEnvelope}:
     * <ul>
     *   <li><b>Ice-Bound Steel Warren-Truss Bridge</b> across vast Frozen Lakes &amp; Snowfield Basins.</li>
     *   <li><b>Weathered Stone &amp; Deepslate Multi-Arch Viaduct</b> across Frozen Crevasse Gorges.</li>
     *   <li><b>Overhead Electrified Catenary Portal Gantries</b> spanning cleanly above {@code clearanceHeight + 2}.</li>
     *   <li><b>Frosted Retaining Walls</b> &amp; <b>Lit Mountain Railway Tunnels</b>.</li>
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
            int iceWorldY,
            SeamlessTerrainField.ColumnSample col,
            RailwayProfile.Section section
    ) {
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int minCorr = section.minZ();
        int maxCorr = section.maxZ();
        int deckMinZ = minCorr - 1;
        int deckMaxZ = maxCorr + 1;
        if (col.tunnelRoofed()) {
            buildTunnelVaultColumn(chunk, segment, lx, lz, localX, relZ, railY, minCorr, maxCorr);
            return;
        }

        int outside = section.distanceOutside(relZ);
        if (outside > 2) return;
        // Clear any snow layers or embankment shoulder inside the active track cut
        for (int y = railY; y <= Math.min(MAX_BUILD_Y - 1, naturalTopWorldY + 2); y++) {
            setFast(chunk, lx, y, lz, Blocks.AIR.defaultBlockState());
        }

        boolean onBridge = section.bridge() != SeamlessTerrainField.BridgeStyle.EMBANKMENT;
        if (outside == 2) {
            if (col.portalCutWeight() > 0.20 || (!onBridge && col.naturalRelY() >= 3)) {
                double cut = Math.min(1.0, (col.naturalRelY() - 2.0) / (env.trainHeight() + 3));
                buildArchedRetainingWallColumn(chunk, lx, lz, localX, railY, Math.max(cut, col.portalCutWeight()));
            } else if (onBridge) {
                buildOuterBridgeBalconyOrGuardrail(chunk, lx, lz, localX, railY, section.bridge());
            }
        } else {
            boolean curb = outside == 1;
            boolean sleeper = section.sleeperAt(relZ);
            switch (section.bridge()) {
                case STEEL_TRUSS -> buildSteelWarrenTrussColumn(chunk, lx, lz, localX, relZ, railY,
                        deckMinZ, deckMaxZ, minCorr, maxCorr, naturalTopWorldY, iceWorldY, curb, sleeper);
                case STONE_ARCH_VIADUCT -> buildGrandStoneArchViaductColumn(chunk, lx, lz, localX, relZ, railY,
                        deckMinZ, deckMaxZ, minCorr, maxCorr, naturalTopWorldY, iceWorldY, curb, sleeper);
                case EMBANKMENT -> buildBallastedEmbankmentColumn(chunk, lx, lz, localX, relZ, railY,
                        naturalTopWorldY, curb, sleeper);
            }
            if (section.trackAt(relZ)) {
                boolean onBranch = relZ != 0;
                int slope = onBranch ? section.slope() : 0;
                boolean turn = onBranch ? section.branchTurn() : section.junction();
                setFast(chunk, lx, railY, lz, CreateBlocks.track(slope, turn));
            } else if (curb && Math.floorMod(localX + relZ * 3, 5) != 0) {
                // Light frost/snow dusting along the outer railway deck curb (strictly outside track & train body!)
                setFast(chunk, lx, railY, lz, SNOW_LAYERS[1]);
            }
        }

        if (Math.floorMod(localX, 32) == 16 && col.portalCutWeight() <= 0.20) {
            buildCatenaryPortalGantryColumn(chunk, lx, lz, relZ, railY, section, naturalTopWorldY);
        }
    }

    /** Create Industrial Steel Warren-Truss Bridge with ice-encrusted caisson piers locked in the frozen lake. */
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
            int iceWorldY,
            boolean isEdgeCurb,
            boolean underRail
    ) {
        int mod32 = Math.floorMod(localX, 32);
        int distFromCaisson = Math.min(mod32, 32 - mod32); // 0..16
        int mod8 = Math.floorMod(localX, 8);

        Block subDeck = (mod8 == 0) ? CreateBlocks.industrialIron() : CreateBlocks.railwayCasing();
        setFast(chunk, lx, railY - 2, lz, subDeck.defaultBlockState());

        if (isEdgeCurb) {
            setFast(chunk, lx, railY - 1, lz, CreateBlocks.industrialIron().defaultBlockState());
        } else {
            Block sleeper = (underRail && (localX & 1) == 0)
                    ? CreateBlocks.railwayCasing()
                    : ((localX & 3) == 0 ? CreateBlocks.girderAxis(Direction.Axis.Z).getBlock() : Blocks.GRAVEL);
            setFast(chunk, lx, railY - 1, lz,
                    sleeper == CreateBlocks.metalGirder() ? CreateBlocks.girderAxis(Direction.Axis.Z) : sleeper.defaultBlockState());
            if ((mod8 & 3) == 0) {
                setFast(chunk, lx, railY - 3, lz, CreateBlocks.girderAxis(Direction.Axis.Z));
            }
        }

        if (isEdgeCurb && distFromCaisson > 2) {
            int trussTopY = railY - 3;
            int trussBotY = railY - 8;
            setFast(chunk, lx, trussTopY, lz, CreateBlocks.girderAxis(Direction.Axis.X));
            setFast(chunk, lx, trussBotY, lz, CreateBlocks.industrialIron().defaultBlockState());

            int dyDiag = (mod8 <= 4) ? mod8 : (8 - mod8);
            int diagWorldY = trussTopY - dyDiag;
            for (int y = trussBotY + 1; y < trussTopY; y++) {
                if (mod8 == 0 || mod8 == 4) {
                    BlockState post = (y == trussTopY - 1 || y == trussBotY + 1)
                            ? CreateBlocks.andesiteCasing().defaultBlockState()
                            : CreateBlocks.girderAxis(Direction.Axis.Y);
                    setFast(chunk, lx, y, lz, post);
                } else if (Math.abs(y - diagWorldY) <= 0) {
                    setFast(chunk, lx, y, lz, CreateBlocks.weatheredIron().defaultBlockState());
                }
            }
        } else if (!isEdgeCurb && mod8 == 4 && distFromCaisson > 2) {
            setFast(chunk, lx, railY - 8, lz, CreateBlocks.girderAxis(Direction.Axis.Z));
        }

        // Ice-locked masonry caisson piers every 32m
        boolean inPierZ = (relZ >= deckMinZ && relZ <= deckMinZ + 3)
                || (relZ >= deckMaxZ - 3 && relZ <= deckMaxZ)
                || (maxCorr - minCorr + 1 >= 16 && Math.abs(relZ - (minCorr + maxCorr) / 2) <= 1);
        if (distFromCaisson <= 2 && inPierZ) {
            int footingBottom = Math.max(MIN_SOLID_WORLD_Y + 1, naturalTopWorldY - 2);
            for (int y = footingBottom; y <= railY - 3; y++) {
                Block pierMat;
                if (y == railY - 3) {
                    pierMat = CreateBlocks.industrialIron();
                } else if (y >= iceWorldY - 1 && y <= iceWorldY + 1 && distFromCaisson == 2) {
                    // Frozen ice collar gripping the bridge caisson at the lake surface!
                    pierMat = Blocks.PACKED_ICE;
                } else if (distFromCaisson == 2) {
                    pierMat = (y <= Math.max(naturalTopWorldY + 4, iceWorldY + 2))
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

    /** Weathered Cold Stone & Deepslate Multi-Arch Viaduct spanning Frozen Crevasse Gorges. */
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
            int iceWorldY,
            boolean isEdgeCurb,
            boolean underRail
    ) {
        int periodicX = Math.floorMod(localX, 16);
        int distFromPier = Math.min(periodicX, 16 - periodicX); // 0..8

        setFast(chunk, lx, railY - 2, lz, CreateBlocks.polishedCutAndesite().defaultBlockState());
        if (isEdgeCurb) {
            Block cornice = (distFromPier == 8) ? CreateBlocks.industrialIron() : CreateBlocks.andesiteCasing();
            setFast(chunk, lx, railY - 1, lz, cornice.defaultBlockState());
        } else {
            Block sleeper = (underRail && (localX & 1) == 0)
                    ? CreateBlocks.railwayCasing()
                    : (((localX + relZ) & 1) == 0 ? Blocks.GRAVEL : Blocks.TUFF);
            setFast(chunk, lx, railY - 1, lz, sleeper.defaultBlockState());
        }

        double u = (8.0 - distFromPier) / 7.0;
        int archBottomY = railY - 4 - (int) Math.round(u * u * 6.0);
        boolean openSpandrelWindow = (distFromPier == 3 || distFromPier == 4);

        for (int y = archBottomY; y <= railY - 3; y++) {
            if (isEdgeCurb || y == railY - 3 || y == archBottomY) {
                if (openSpandrelWindow && (y == railY - 5 || y == railY - 4) && y > archBottomY + 1) {
                    continue;
                }
                Block mat;
                if (y == archBottomY) {
                    mat = CreateBlocks.andesiteCasing();
                } else {
                    mat = ((localX + y) & 3) == 0 ? Blocks.CRACKED_STONE_BRICKS : Blocks.STONE_BRICKS;
                }
                setFast(chunk, lx, y, lz, mat.defaultBlockState());
            }
        }

        if (naturalTopWorldY < railY - 20 && distFromPier > 1 && isEdgeCurb) {
            int lowerArchTop = railY - 17;
            int lowerArchBot = lowerArchTop - (int) Math.round(u * u * 3.5);
            for (int y = lowerArchBot; y <= lowerArchTop; y++) {
                Block lowerMat = (y == lowerArchTop)
                        ? CreateBlocks.andesiteCasing()
                        : CreateBlocks.smallDeepslateBricks();
                setFast(chunk, lx, y, lz, lowerMat.defaultBlockState());
            }
        }

        boolean inPierZ = (relZ >= deckMinZ && relZ <= deckMinZ + 3)
                || (relZ >= deckMaxZ - 3 && relZ <= deckMaxZ)
                || (maxCorr - minCorr + 1 >= 16 && Math.abs(relZ - (minCorr + maxCorr) / 2) <= 1);
        if (distFromPier <= 1 && inPierZ) {
            int footingBottom = Math.max(MIN_SOLID_WORLD_Y + 1, naturalTopWorldY - 2);
            for (int y = footingBottom; y <= railY - 3; y++) {
                int depthBelowRail = railY - y;
                Block pierBlock;
                if (depthBelowRail % 8 == 0) {
                    pierBlock = CreateBlocks.andesiteCasing();
                } else if (depthBelowRail > 16) {
                    pierBlock = distFromPier == 1 ? CreateBlocks.deepslatePillar() : CreateBlocks.smallDeepslateBricks();
                } else {
                    pierBlock = distFromPier == 1 ? CreateBlocks.andesitePillar()
                            : (((y + relZ) & 3) == 0 ? Blocks.CRACKED_STONE_BRICKS : Blocks.STONE_BRICKS);
                }
                setFast(chunk, lx, y, lz, pierBlock.defaultBlockState());
            }
            if (distFromPier == 0 && naturalTopWorldY < railY - 18) {
                setFast(chunk, lx, railY - 17, lz, CreateBlocks.girderAxis(Direction.Axis.Z));
            }
        } else if (distFromPier == 2 && inPierZ) {
            int footingTop = Math.max(naturalTopWorldY + 4, iceWorldY + 2);
            if (footingTop < railY - 7) {
                for (int y = Math.max(MIN_SOLID_WORLD_Y + 1, naturalTopWorldY - 2); y <= footingTop; y++) {
                    Block plinth = (y == iceWorldY || y == iceWorldY + 1)
                            ? Blocks.PACKED_ICE
                            : CreateBlocks.polishedCutDeepslate();
                    setFast(chunk, lx, y, lz, plinth.defaultBlockState());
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
            boolean isEdgeCurb,
            boolean underRail
    ) {
        setFast(chunk, lx, railY - 2, lz, CreateBlocks.polishedCutAndesite().defaultBlockState());
        if (isEdgeCurb) {
            setFast(chunk, lx, railY - 1, lz, CreateBlocks.andesiteCasing().defaultBlockState());
        } else {
            Block ballast = ((localX + relZ) & 1) == 0 ? Blocks.GRAVEL : Blocks.TUFF;
            if (underRail && (localX & 1) == 0) ballast = CreateBlocks.railwayCasing();
            setFast(chunk, lx, railY - 1, lz, ballast.defaultBlockState());
        }
        for (int y = Math.min(naturalTopWorldY, railY - 3); y <= railY - 3; y++) {
            Block fill = ((localX + y) & 3) == 0 ? Blocks.COBBLESTONE : CreateBlocks.smallAndesiteBricks();
            setFast(chunk, lx, y, lz, fill.defaultBlockState());
        }
    }

    /** Frosted cantilevered pier refuges & low non-obstructing bridge guardrails strictly outside clearance. */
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
            }
        } else {
            int distFromPier = Math.min(Math.floorMod(localX, 16), 16 - Math.floorMod(localX, 16));
            if (distFromPier <= 1) {
                setFast(chunk, lx, railY - 3, lz, CreateBlocks.polishedCutAndesite().defaultBlockState());
                setFast(chunk, lx, railY - 2, lz, Blocks.STONE_BRICKS.defaultBlockState());
                setFast(chunk, lx, railY - 1, lz, CreateBlocks.andesiteCasing().defaultBlockState());
                if (distFromPier == 0) {
                    setFast(chunk, lx, railY, lz, Blocks.COBBLESTONE_WALL.defaultBlockState());
                } else {
                    setFast(chunk, lx, railY, lz, SNOW_LAYERS[2]);
                }
            }
        }
    }

    /** Weathered stone & deepslate retaining wall capped with snow along portal approaches. */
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
                b = (ry <= 0) ? Blocks.CRACKED_STONE_BRICKS : CreateBlocks.smallDeepslateBricks();
            }
            setFast(chunk, lx, railY + ry, lz, b.defaultBlockState());
        }
        setFast(chunk, lx, railY + wallHeight + 1, lz, SNOW_LAYERS[2]);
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
            RailwayProfile.Section section,
            int naturalTopWorldY
    ) {
        int northMastZ = section.minZ() - 2;
        int southMastZ = section.maxZ() + 2;
        int beamWorldY = railY + env.clearanceHeight() + 2;

        if (relZ == northMastZ || relZ == southMastZ) {
            int mastBase = section.bridge() == SeamlessTerrainField.BridgeStyle.EMBANKMENT
                    ? Math.min(naturalTopWorldY, railY - 1) : railY - 1;
            for (int y = mastBase; y <= railY - 1; y++) {
                setFast(chunk, lx, y, lz, CreateBlocks.andesiteCasing().defaultBlockState());
            }
            for (int y = railY; y < beamWorldY; y++) {
                setFast(chunk, lx, y, lz, CreateBlocks.girderAxis(Direction.Axis.Y));
            }
            setFast(chunk, lx, beamWorldY, lz, CreateBlocks.andesiteCasing().defaultBlockState());
            setFast(chunk, lx, beamWorldY + 1, lz, SNOW_LAYERS[1]);
        } else if (relZ > northMastZ && relZ < southMastZ) {
            setFast(chunk, lx, beamWorldY, lz, CreateBlocks.girderAxis(Direction.Axis.Z));
            // Overhead contact-wire insulator dropper strictly at clearanceHeight + 1 above each track!
            if (section.catenaryAt(relZ)) {
                setFast(chunk, lx, beamWorldY - 1, lz, Blocks.CHAIN.defaultBlockState());
            } else if ((relZ & 1) == 0) {
                setFast(chunk, lx, beamWorldY + 1, lz, SNOW_LAYERS[1]);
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
        int ceilingRelY = env.tunnelCeiling(relZ);
        int roofShellTopRelY = env.clearanceHeight() + env.archRise() + 2;

        setFast(chunk, lx, railY - 2, lz, CreateBlocks.smallDeepslateBricks().defaultBlockState());
        Block ballast = relZ == 0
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

        // Emergency cold-weather tunnel wall lamps & weathered conduit pipes outside train clearance
        int nicheZNorth = minCorr - 1;
        int nicheZSouth = maxCorr + 1;
        if (relZ == nicheZNorth || relZ == nicheZSouth) {
            if (Math.floorMod(localX, 12) == 4) {
                int lampY = railY + Math.clamp(env.trainHeight() - 1, 2, 4);
                setFast(chunk, lx, lampY - 1, lz, CreateBlocks.industrialIron().defaultBlockState());
                setFast(chunk, lx, lampY, lz, Blocks.SEA_LANTERN.defaultBlockState());
                setFast(chunk, lx, lampY + 1, lz, CreateBlocks.girderAxis(Direction.Axis.Y));
            } else {
                setFast(chunk, lx, railY + 1, lz, CreateBlocks.weatheredIron().defaultBlockState());
            }
        }

        if (relZ == 0) setFast(chunk, lx, railY, lz, CreateBlocks.eastWestTrack());

        // Frosted Stone & Iron Portal Headwall Facade
        boolean isPortalFace = (segment == ScenerySegmentKind.TUNNEL_ENTER && (localX == 24 || localX == 25))
                || (segment == ScenerySegmentKind.TUNNEL_EXIT && (localX == 71 || localX == 72));
        if (isPortalFace) {
            for (int ry = roofShellTopRelY + 1; ry <= roofShellTopRelY + 7; ry++) {
                Block crown = ry == roofShellTopRelY + 7 ? CreateBlocks.industrialIron()
                        : ry == roofShellTopRelY + 6 ? CreateBlocks.andesiteCasing()
                        : (relZ == wallMinZ || relZ == wallMaxZ) ? CreateBlocks.deepslatePillar()
                        : CreateBlocks.polishedCutDeepslate();
                setFast(chunk, lx, railY + ry, lz, crown.defaultBlockState());
            }
            setFast(chunk, lx, railY + roofShellTopRelY + 8, lz, SNOW_LAYERS[3]);
        }
    }

    /**
     * Populates apocalyptic glacial surface features directly into {@link LevelChunkSection}s:
     * <ul>
     *   <li><b>Withered Bare Treetops &amp; Skeletal Dead Trees</b> (forked dead oak/dark-oak limbs,
     *       snapped conifer snags, fence-twig crowns, snow-buried fallen logs &amp; stumps).</li>
     *   <li><b>Sparse Snow-Laden Hardy Conifers</b> (bonemealed Vanilla {@link TreeFeatures#SPRUCE}
     *       &amp; {@link TreeFeatures#PINE} blanketed in snow).</li>
     *   <li><b>Vanilla-Style Tapering Glacial Ice Spikes / Seracs</b> ({@code PACKED_ICE} + {@code BLUE_ICE}).</li>
     *   <li><b>Small Snow-Buried Ruined House Wall Corners &amp; Frosted Erratic Boulders</b>.</li>
     * </ul>
     */
    public void populateVegetation(
            ServerLevel sceneryLevel,
            ScenerySegmentKind segment,
            int regionStartChunkX,
            RailwayProfile profile,
            List<PlacedSiteMask> buildingMasks
    ) {
        populateVegetationSlice(sceneryLevel, segment, regionStartChunkX, profile, buildingMasks, 0, segment.lengthBlocks());
    }

    void populateVegetationSlice(ServerLevel sceneryLevel, ScenerySegmentKind segment, int regionStartChunkX,
                                 RailwayProfile profile, List<PlacedSiteMask> buildingMasks, int start, int end) {
        if (segment == ScenerySegmentKind.TUNNEL_BODY) {
            return;
        }
        int totalChunksX = segment.totalGeneratedChunksX();
        int widthZ = ScenerySegmentKind.TOTAL_CHUNKS_Z * 16;
        int minBlockX = regionStartChunkX * 16;
        int minBlockZ = -ScenerySegmentKind.HALF_CHUNKS_Z * 16;
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        int lakeIceWorldY = railY + SeamlessTerrainField.WATER_REL_Y;
        var sampleGrid = profile.terrain();
        Registry<ConfiguredFeature<?, ?>> configuredFeatures =
                sceneryLevel.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE);

        int firstX = ScenerySegmentKind.HALO_CHUNKS_X * 16;
        int lastX = firstX + segment.lengthBlocks() - 1;
        int firstZ = (ScenerySegmentKind.HALF_CHUNKS_Z - ScenerySegmentKind.VISIBLE_HALF_Z) * 16;
        int lastZ = widthZ - firstZ - 1;
        TreeGrowContext growContext = new TreeGrowContext(
                sceneryLevel,
                configuredFeatures,
                profile,
                buildingMasks,
                minBlockX,
                minBlockX + firstX,
                minBlockX + lastX,
                minBlockZ + firstZ,
                minBlockZ + lastZ
        );

        // Airy 6-block lattice so trees and spikes punctuate the snowplain without blocking the wide horizon
        for (int gx = firstX + 3; gx <= lastX && gx < firstX + end; gx += 6) {
            if (gx < firstX + start) continue;
            for (int gz = firstZ + 5; gz <= lastZ; gz += 6) {
                int localX = gx - ScenerySegmentKind.HALO_CHUNKS_X * 16;
                int canonicalS = SeamlessTerrainField.surfaceCoordinate(segment, localX);
                int jitterDx = (int) (field.hashUnit(canonicalS * 311L + gz * 977L + 1) * 4) - 2;
                int jitterDz = (int) (field.hashUnit(canonicalS * 613L + gz * 431L + 2) * 4) - 2;
                int jitterX = gx + jitterDx;
                int jitterZ = gz + jitterDz;
                int margin = Math.min(Math.min(jitterX - firstX, lastX - jitterX),
                        Math.min(jitterZ - firstZ, lastZ - jitterZ));
                if (margin < 3) continue;

                int treeS = SeamlessTerrainField.surfaceCoordinate(segment, jitterX - ScenerySegmentKind.HALO_CHUNKS_X * 16);
                int worldX = minBlockX + jitterX;
                int worldZ = minBlockZ + jitterZ;
                int relZ = worldZ - TrainEnvelope.SCENERY_CENTER_Z;
                if (profile.sections()[jitterX].distanceOutside(relZ) <= 9) continue;

                SeamlessTerrainField.ColumnSample col = sampleGrid[jitterX][jitterZ];
                if (col.tunnelRoofed() || col.icefallChannel()) continue;

                int groundY = railY + col.surfaceRelY();
                int localIceLevel = (col.biome() == SeamlessTerrainField.BiomeZone.SNOWY_WASTELAND
                        && !col.viaductZone() && groundY < railY + SeamlessTerrainField.SNOW_POND_REL_Y)
                        ? (railY + SeamlessTerrainField.SNOW_POND_REL_Y)
                        : lakeIceWorldY;
                if (groundY <= localIceLevel || groundY > railY + 58) continue;

                int slope = 0;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        var neighbor = sampleGrid[jitterX + dx][jitterZ + dz];
                        int dy = Math.abs(col.surfaceRelY() - neighbor.surfaceRelY());
                        slope = Math.max(slope, neighbor.tunnelRoofed() || neighbor.icefallChannel() ? 10 : dy);
                    }
                }
                if (slope > 3) continue;

                boolean nearBuilding = false;
                for (PlacedSiteMask mask : buildingMasks) {
                    if (mask.containsXZ(worldX, worldZ, 5)) {
                        nearBuilding = true;
                        break;
                    }
                }
                if (nearBuilding) continue;

                double densityRoll = field.hashUnit(treeS * 1301L + relZ * 2089L + 79L);
                double variant = field.hashUnit(treeS * 4099L + relZ * 5171L + 9);
                long featureSeed = field.seed()
                        ^ (treeS * 0x9E3779B97F4A7C15L)
                        ^ (relZ * 0xBF58476D1CE4E5B9L)
                        ^ (segment.ordinal() * 0x94D049BB133111EBL);
                RandomSource random = RandomSource.create(featureSeed);

                // 1. Vanilla-style Glacial Ice Spikes / Seracs in Glacier Ice Fields & Frozen Crevasse rims
                if (col.biome() == SeamlessTerrainField.BiomeZone.GLACIER_ICE_FIELD && densityRoll < 0.22 && margin >= 4) {
                    placeGlacialIceSpike(growContext, worldX, groundY, worldZ, variant, random);
                    continue;
                }
                if (col.biome() == SeamlessTerrainField.BiomeZone.FROZEN_CREVASSE
                        && slope <= 2 && densityRoll < 0.10 && margin >= 4) {
                    placeGlacialIceSpike(growContext, worldX, groundY, worldZ, variant * 0.7, random);
                    continue;
                }

                if (slope > 2) continue;

                // 2. Sparse Withered Dead Trees / Bare Treetops (~76%) + Hardy Snow-Blanketed Conifers (~24%)
                double treeThreshold = switch (col.biome()) {
                    case SNOWY_WASTELAND -> 0.18;
                    case FROZEN_LAKE -> 0.22; // island & shoreline dead pines
                    case GLACIER_ICE_FIELD -> 0.30; // densityRoll >= 0.22 already, so ~0.08 net
                    case FROZEN_CREVASSE -> 0.24;
                    case JAGGED_GLACIER_PEAKS -> (col.surfaceRelY() < 34 ? 0.14 : 0.04);
                };

                if (densityRoll <= treeThreshold) {
                    if (variant < 0.36) {
                        // Tall withered bare conifer snag & skeletal treetop
                        placeWitheredConiferSnag(growContext, worldX, groundY + 1, worldZ, random);
                    } else if (variant < 0.64 && margin >= 4) {
                        // Gnarled forked withered oak / dark-oak skeleton with bare snow-dusted branches
                        placeWitheredForkedTree(growContext, worldX, groundY + 1, worldZ, random);
                    } else if (variant < 0.76 && margin >= 4) {
                        // Broken dead tree stump + snow-buried fallen trunk
                        placeFallenFrozenLogAndStump(growContext, worldX, groundY + 1, worldZ, random);
                    } else if (margin >= 4) {
                        // Lone hardy snow-covered Vanilla Pine / Spruce
                        growSnowyVanillaConifer(growContext, worldX, groundY + 1, worldZ, variant, random);
                    }
                } else if (col.biome() == SeamlessTerrainField.BiomeZone.SNOWY_WASTELAND
                        && densityRoll > 0.965 && slope <= 1 && margin >= 5
                        && profile.sections()[jitterX].distanceOutside(relZ) > 14) {
                    // Small half-buried collapsed stone-brick wall & chimney ruin out in the snowfield
                    placeSnowBuriedWallRuin(growContext, worldX, groundY, worldZ, random);
                } else if (densityRoll > 0.92 && densityRoll <= 0.955 && slope <= 1 && margin >= 3) {
                    // Frosted glacial erratic boulder half-buried in snow
                    placeFrostedGlacialBoulder(growContext, worldX, groundY, worldZ, variant);
                }
            }
        }
    }

    /**
     * Tall withered conifer snag (枯死针叶树干与树梢): bare {@code SPRUCE_LOG} trunk tapering to a
     * splintered {@code SPRUCE_FENCE} dead spire with short skeletal branch stubs dusted in snow.
     */
    private static void placeWitheredConiferSnag(TreeGrowContext ctx, int x, int baseY, int z, RandomSource random) {
        if (!isTreeGround(getWorldFast(ctx.level, x, baseY - 1, z).getBlock())) return;
        int trunkHeight = 4 + random.nextInt(5); // 4..8 blocks of log
        int spireFences = 1 + random.nextInt(3); // 1..3 blocks of bare fence treetop spire
        if (baseY + trunkHeight + spireFences + 2 >= MAX_BUILD_Y) return;

        for (int dy = 0; dy < trunkHeight + spireFences; dy++) {
            if (ctx.isBlockedZone(x, baseY + dy, z)) return;
            BlockState cur = getWorldFast(ctx.level, x, baseY + dy, z);
            if (!cur.isAir() && !isReplaceableGroundCover(cur)) return;
        }

        // Trunk logs
        for (int dy = 0; dy < trunkHeight; dy++) {
            writeSafe(ctx, x, baseY + dy, z, Blocks.SPRUCE_LOG.defaultBlockState());
        }
        // Bare withered treetop spire
        for (int f = 0; f < spireFences; f++) {
            writeSafe(ctx, x, baseY + trunkHeight + f, z, Blocks.SPRUCE_FENCE.defaultBlockState());
        }

        // Withered horizontal branch stubs & fence twigs near the upper half of the trunk
        Direction[] dirs = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        for (int dy = Math.max(2, trunkHeight - 4); dy < trunkHeight; dy++) {
            for (Direction dir : dirs) {
                if (random.nextFloat() < 0.42F) {
                    int bx = x + dir.getStepX();
                    int bz = z + dir.getStepZ();
                    int by = baseY + dy;
                    if (ctx.isBlockedZone(bx, by, bz)) continue;
                    BlockState existing = getWorldFast(ctx.level, bx, by, bz);
                    if (!existing.isAir() && !isReplaceableGroundCover(existing)) continue;

                    if (dy < trunkHeight - 1 && random.nextFloat() < 0.45F) {
                        BlockState limb = Blocks.SPRUCE_LOG.defaultBlockState()
                                .setValue(RotatedPillarBlock.AXIS, dir.getAxis());
                        writeSafe(ctx, bx, by, bz, limb);
                        placeSnowOnTopIfAir(ctx, bx, by + 1, bz, 1);
                        // Optional outer dead twig tip
                        int tx = bx + dir.getStepX();
                        int tz = bz + dir.getStepZ();
                        if (random.nextBoolean() && isAirOrSnowCover(ctx, tx, by, tz)) {
                            writeConnectedFence(ctx, tx, by, tz, Blocks.SPRUCE_FENCE, dir.getOpposite());
                        }
                    } else {
                        writeConnectedFence(ctx, bx, by, bz, Blocks.SPRUCE_FENCE, dir.getOpposite());
                    }
                }
            }
        }
    }

    /**
     * Vanilla-style gnarled forked withered tree (分叉枯树与枯萎树梢): crooked dark-oak or oak trunk
     * splitting into 2–4 bare reaching wooden limbs tipped with skeletal fence twigs and snow layers.
     */
    private static void placeWitheredForkedTree(TreeGrowContext ctx, int x, int baseY, int z, RandomSource random) {
        if (!isTreeGround(getWorldFast(ctx.level, x, baseY - 1, z).getBlock())) return;
        boolean darkWood = random.nextFloat() < 0.65F;
        Block logBlock = darkWood ? Blocks.DARK_OAK_LOG : Blocks.OAK_LOG;
        Block fenceBlock = darkWood ? Blocks.DARK_OAK_FENCE : Blocks.SPRUCE_FENCE;

        int stemHeight = 3 + random.nextInt(3); // 3..5
        if (baseY + stemHeight + 6 >= MAX_BUILD_Y) return;
        for (int dy = 0; dy <= stemHeight + 3; dy++) {
            if (ctx.isBlockedZone(x, baseY + dy, z)) return;
            BlockState cur = getWorldFast(ctx.level, x, baseY + dy, z);
            if (!cur.isAir() && !isReplaceableGroundCover(cur)) return;
        }

        for (int dy = 0; dy < stemHeight; dy++) {
            writeSafe(ctx, x, baseY + dy, z, logBlock.defaultBlockState());
        }

        // Fork 2..3 bare skeletal limbs reaching outward & upward into the cold sky
        Direction[] horizontal = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        int startIdx = random.nextInt(4);
        int branchCount = 2 + random.nextInt(2);
        for (int b = 0; b < branchCount; b++) {
            Direction dir = horizontal[(startIdx + b + (b == 2 ? 1 : 0)) & 3];
            Direction sideDrift = dir.getClockWise();
            int cx = x;
            int cy = baseY + stemHeight - 1;
            int cz = z;
            int limbSteps = 2 + random.nextInt(2); // 2..3 steps
            for (int step = 0; step < limbSteps; step++) {
                cx += dir.getStepX();
                cz += dir.getStepZ();
                if (step == 1 && random.nextFloat() < 0.35F) {
                    cx += sideDrift.getStepX();
                    cz += sideDrift.getStepZ();
                }
                cy += 1;
                if (!isAirOrSnowCover(ctx, cx, cy, cz)) break;
                BlockState limbLog = logBlock.defaultBlockState()
                        .setValue(RotatedPillarBlock.AXIS, step == limbSteps - 1 ? Direction.Axis.Y : dir.getAxis());
                writeSafe(ctx, cx, cy, cz, limbLog);
                if (step < limbSteps - 1) {
                    placeSnowOnTopIfAir(ctx, cx, cy + 1, cz, 1);
                } else {
                    // Bare withered twig spire at the very tip of the treetop!
                    if (isAirOrSnowCover(ctx, cx, cy + 1, cz)) {
                        writeSafe(ctx, cx, cy + 1, cz, fenceBlock.defaultBlockState());
                    } else {
                        placeSnowOnTopIfAir(ctx, cx, cy + 1, cz, 1);
                    }
                    // Side fork twig
                    int fx = cx + dir.getStepX();
                    int fz = cz + dir.getStepZ();
                    if (random.nextBoolean() && isAirOrSnowCover(ctx, fx, cy, fz)) {
                        writeConnectedFence(ctx, fx, cy, fz, fenceBlock, dir.getOpposite());
                    }
                }
            }
        }
        placeSnowOnTopIfAir(ctx, x, baseY + stemHeight, z, 1);
    }

    /** Broken dead tree stump + snow-drifted fallen trunk (Vanilla fallen-tree motif). */
    private static void placeFallenFrozenLogAndStump(TreeGrowContext ctx, int x, int baseY, int z, RandomSource random) {
        if (!isTreeGround(getWorldFast(ctx.level, x, baseY - 1, z).getBlock())) return;
        int stumpH = 1 + random.nextInt(2);
        for (int dy = 0; dy < stumpH; dy++) {
            if (!isAirOrSnowCover(ctx, x, baseY + dy, z)) return;
        }
        for (int dy = 0; dy < stumpH; dy++) {
            writeSafe(ctx, x, baseY + dy, z, Blocks.SPRUCE_LOG.defaultBlockState());
        }
        placeSnowOnTopIfAir(ctx, x, baseY + stumpH, z, 2);

        Direction fallDir = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        BlockState horizontalLog = Blocks.SPRUCE_LOG.defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, fallDir.getAxis());
        int len = 3 + random.nextInt(2);
        for (int step = 2; step < 2 + len; step++) {
            int lx = x + fallDir.getStepX() * step;
            int lz = z + fallDir.getStepZ() * step;
            if (ctx.isBlockedZone(lx, baseY, lz)) break;
            // Settle onto actual terrain height at (lx, lz)
            int localY = baseY;
            while (localY > baseY - 3 && isAirOrSnowCover(ctx, lx, localY - 1, lz)) {
                localY--;
            }
            if (!isTreeGround(getWorldFast(ctx.level, lx, localY - 1, lz).getBlock())) break;
            if (!isAirOrSnowCover(ctx, lx, localY, lz)) break;
            writeSafe(ctx, lx, localY, lz, horizontalLog);
            placeSnowOnTopIfAir(ctx, lx, localY + 1, lz, 1 + random.nextInt(2));
        }
    }

    /**
     * Vanilla-inspired tapering glacial ice spike / serac ({@code PACKED_ICE} + {@code BLUE_ICE})
     * rising out of glacier ice fields and frozen lakeshores.
     */
    private static void placeGlacialIceSpike(
            TreeGrowContext ctx,
            int x,
            int groundY,
            int z,
            double variant,
            RandomSource random
    ) {
        int height = variant > 0.80 ? (10 + random.nextInt(5)) : (5 + random.nextInt(5)); // 5..14 blocks
        if (groundY + height + 2 >= MAX_BUILD_Y) return;
        int leanDirX = random.nextFloat() < 0.35F ? (random.nextBoolean() ? 1 : -1) : 0;
        int leanDirZ = (leanDirX == 0 && random.nextFloat() < 0.35F) ? (random.nextBoolean() ? 1 : -1) : 0;

        // Verify centerline clearance first
        for (int dy = 1; dy <= height; dy++) {
            int sx = x + (dy * leanDirX) / 5;
            int sz = z + (dy * leanDirZ) / 5;
            if (ctx.isBlockedZone(sx, groundY + dy, sz)) return;
        }

        for (int dy = -1; dy <= height; dy++) {
            double progress = Math.max(0.0, dy) / (double) height;
            int cx = x + (Math.max(0, dy) * leanDirX) / 5;
            int cz = z + (Math.max(0, dy) * leanDirZ) / 5;
            int radius = progress < 0.25 ? 2 : (progress < 0.68 ? 1 : 0);

            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (radius == 2 && Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
                    if (radius == 2 && (Math.abs(dx) + Math.abs(dz) >= 3) && progress > 0.12) continue;
                    if (radius == 1 && Math.abs(dx) == 1 && Math.abs(dz) == 1 && progress > 0.46) continue;

                    int px = cx + dx;
                    int py = groundY + dy;
                    int pz = cz + dz;
                    if (ctx.isBlockedZone(px, py, pz)) continue;
                    BlockState existing = getWorldFast(ctx.level, px, py, pz);
                    if (existing.is(BlockTags.LOGS) || existing.is(BlockTags.LEAVES)) continue;
                    if (dy >= 1 && !existing.isAir() && !isReplaceableGroundCover(existing)
                            && !existing.is(Blocks.SNOW_BLOCK) && !existing.is(Blocks.PACKED_ICE)) {
                        continue;
                    }

                    boolean coreBlue = (dx == 0 && dz == 0 && progress < 0.55) || (dy <= 1 && ((dx + dz) & 1) == 0);
                    Block ice = coreBlue ? Blocks.BLUE_ICE
                            : (dy == height ? Blocks.ICE : Blocks.PACKED_ICE);
                    writeSafe(ctx, px, py, pz, ice.defaultBlockState());

                    // Snow collar banking around the lower base of the ice spike
                    if (dy == 0 && radius >= 1 && (Math.abs(dx) == radius || Math.abs(dz) == radius)) {
                        placeSnowOnTopIfAir(ctx, px, py + 1, pz, 2);
                    }
                }
            }
        }
    }

    /**
     * Small snow-buried ruined stone-brick house corner + broken chimney scattered in the open wasteland
     * to complement the larger {@code .nbt} ruined buildings.
     */
    private static void placeSnowBuriedWallRuin(TreeGrowContext ctx, int x, int groundY, int z, RandomSource random) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (ctx.isBlockedZone(x + dx, groundY + 1, z + dz)) return;
            }
        }

        // L-shaped broken stone-brick & cobblestone wall (height jaggedly decaying from 3 down to 1)
        int[][] wallPlan = {
                {-2, -1, 3}, {-1, -1, 2}, {0, -1, 2}, {1, -1, 1},
                {-2, 0, 2}, {-2, 1, 1}, {-2, -2, 4} // (-2, -2) is the lone standing broken chimney stack!
        };
        for (int[] cell : wallPlan) {
            int wx = x + cell[0];
            int wz = z + cell[1];
            int wallH = cell[2];
            // Seat foundation 1 block into ground so no corner ever floats on a 1-block slope
            for (int dy = -1; dy <= wallH; dy++) {
                int wy = groundY + dy;
                if (ctx.isBlockedZone(wx, wy, wz)) continue;
                Block mat = (dy <= 0) ? Blocks.COBBLESTONE
                        : (random.nextFloat() < 0.45F ? Blocks.CRACKED_STONE_BRICKS
                        : (random.nextFloat() < 0.25F ? Blocks.COBBLESTONE : Blocks.STONE_BRICKS));
                writeSafe(ctx, wx, wy, wz, mat.defaultBlockState());
            }
            placeSnowOnTopIfAir(ctx, wx, groundY + wallH + 1, wz, 1 + random.nextInt(2));
        }

        // Collapsed timber rafter & snowdrift banked inside the ruined corner
        if (isAirOrSnowCover(ctx, x - 1, groundY + 1, z)) {
            writeSafe(ctx, x - 1, groundY + 1, z, Blocks.SNOW_BLOCK.defaultBlockState());
            placeSnowOnTopIfAir(ctx, x - 1, groundY + 2, z, 2);
        }
        if (isAirOrSnowCover(ctx, x, groundY + 1, z)) {
            writeSafe(ctx, x, groundY + 1, z,
                    Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
            placeSnowOnTopIfAir(ctx, x, groundY + 2, z, 1);
        }
    }

    private static void placeFrostedGlacialBoulder(
            TreeGrowContext ctx,
            int x,
            int groundY,
            int z,
            double variant
    ) {
        int r = variant > 0.94 ? 2 : 1;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = 0; dy <= r; dy++) {
                    if (dx * dx + dz * dz + dy * dy > r * r + 1) continue;
                    int px = x + dx, py = groundY + dy, pz = z + dz;
                    if (ctx.isBlockedZone(px, py, pz)) continue;
                    BlockState existing = getWorldFast(ctx.level, px, py, pz);
                    if (existing.is(BlockTags.LOGS) || existing.is(BlockTags.LEAVES)) continue;
                    Block rock = ((dx + dz + dy) & 3) == 0 ? Blocks.PACKED_ICE
                            : (((dx + dz) & 1) == 0 ? Blocks.ANDESITE : Blocks.COBBLESTONE);
                    writeSafe(ctx, px, py, pz, rock.defaultBlockState());
                }
            }
        }
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int topY = groundY + r;
                while (topY >= groundY && isAirOrSnowCover(ctx, x + dx, topY, z + dz)) {
                    topY--;
                }
                if (topY >= groundY) {
                    placeSnowOnTopIfAir(ctx, x + dx, topY + 1, z + dz, 2);
                }
            }
        }
    }

    private static void writeConnectedFence(TreeGrowContext ctx, int x, int y, int z, Block fenceBlock, Direction attachTo) {
        BlockState state = fenceBlock.defaultBlockState();
        state = switch (attachTo) {
            case NORTH -> state.setValue(FenceBlock.NORTH, true);
            case SOUTH -> state.setValue(FenceBlock.SOUTH, true);
            case EAST -> state.setValue(FenceBlock.EAST, true);
            case WEST -> state.setValue(FenceBlock.WEST, true);
            default -> state;
        };
        writeSafe(ctx, x, y, z, state);
    }

    private static boolean isAirOrSnowCover(TreeGrowContext ctx, int x, int y, int z) {
        if (ctx.isBlockedZone(x, y, z)) return false;
        BlockState state = getWorldFast(ctx.level, x, y, z);
        return state.isAir() || isReplaceableGroundCover(state);
    }

    private static void placeSnowOnTopIfAir(TreeGrowContext ctx, int x, int y, int z, int layers) {
        if (ctx.isBlockedZone(x, y, z)) return;
        if (getWorldFast(ctx.level, x, y, z).isAir()) {
            writeSafe(ctx, x, y, z, SNOW_LAYERS[Mth.clamp(layers, 1, 4)]);
        }
    }

    private static void writeSafe(TreeGrowContext ctx, int x, int y, int z, BlockState state) {
        if (ctx.isBlockedZone(x, y, z)) return;
        setFast(ctx.level.getChunk(x >> 4, z >> 4), x & 15, y, z & 15, state);
    }

    private record TreeGrowContext(
            ServerLevel level,
            Registry<ConfiguredFeature<?, ?>> configuredFeatures,
            RailwayProfile profile,
            List<PlacedSiteMask> buildingMasks,
            int minBlockX,
            int visibleMinX,
            int visibleMaxX,
            int visibleMinZ,
            int visibleMaxZ
    ) {
        boolean isBlockedZone(int x, int y, int z) {
            if (y < level.getMinBuildHeight() || y >= level.getMaxBuildHeight()) return true;
            if (x < visibleMinX || x > visibleMaxX || z < visibleMinZ || z > visibleMaxZ) return true;
            int gx = x - minBlockX;
            int relZ = z - TrainEnvelope.SCENERY_CENTER_Z;
            if (profile.sections()[gx].distanceOutside(relZ) <= 3) return true;
            for (PlacedSiteMask mask : buildingMasks) {
                if (mask.containsXZ(x, z, 1)) return true;
            }
            return false;
        }
    }

    /**
     * Stages a single vanilla {@link TreeConfiguration} growth attempt into memory, enforcing visible
     * segment bounds, railway clearance, building footprints, and strict 6-face leaf connectivity,
     * then blankets the entire conifer canopy in {@link Blocks#SNOW}.
     */
    private static final class TreePlan implements LevelSimulatedReader, LevelReader {
        private static final Direction[] FACES = Direction.values();
        private static final BlockState BLOCKED = Blocks.BEDROCK.defaultBlockState();
        private static final BlockState AIR = Blocks.AIR.defaultBlockState();

        private final TreeGrowContext ctx;
        private final Long2ObjectOpenHashMap<BlockState> dirt = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<BlockState> wood = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<BlockState> leaves = new Long2ObjectOpenHashMap<>();

        private TreePlan(TreeGrowContext ctx) {
            this.ctx = ctx;
        }

        void acceptTrunkOrDirt(BlockPos pos, BlockState state) {
            if (ctx.isBlockedZone(pos.getX(), pos.getY(), pos.getZ())) return;
            long key = pos.asLong();
            if (state.is(BlockTags.LOGS)) {
                wood.put(key, state);
                leaves.remove(key);
            } else {
                dirt.put(key, state);
            }
        }

        void acceptLeaf(BlockPos pos, BlockState state) {
            if (ctx.isBlockedZone(pos.getX(), pos.getY(), pos.getZ())) return;
            long key = pos.asLong();
            if (wood.containsKey(key)) return;
            if (state.hasProperty(LeavesBlock.PERSISTENT)) {
                state = state.setValue(LeavesBlock.PERSISTENT, true);
            }
            leaves.put(key, state);
        }

        boolean hasLeaf(BlockPos pos) {
            return leaves.containsKey(pos.asLong());
        }

        @Override
        public boolean isStateAtPosition(BlockPos pos, Predicate<BlockState> predicate) {
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            if (ctx.isBlockedZone(x, y, z)) {
                return predicate.test(BLOCKED);
            }
            long key = pos.asLong();
            BlockState staged = wood.get(key);
            if (staged == null) staged = dirt.get(key);
            if (staged == null) staged = leaves.get(key);
            if (staged != null) {
                return predicate.test(staged);
            }
            BlockState existing = getWorldFast(ctx.level, x, y, z);
            if (!existing.getFluidState().isEmpty() || existing.is(BlockTags.LOGS)) {
                return predicate.test(BLOCKED);
            }
            if (isReplaceableGroundCover(existing)) {
                return predicate.test(AIR);
            }
            return predicate.test(existing);
        }

        @Override
        public boolean isFluidAtPosition(BlockPos pos, Predicate<FluidState> predicate) {
            BlockState existing = getWorldFast(ctx.level, pos.getX(), pos.getY(), pos.getZ());
            return predicate.test(existing.getFluidState());
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public <T extends BlockEntity> Optional<T> getBlockEntity(BlockPos pos, BlockEntityType<T> type) {
            return Optional.empty();
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            long key = pos.asLong();
            BlockState staged = wood.get(key);
            if (staged == null) staged = dirt.get(key);
            if (staged == null) staged = leaves.get(key);
            if (staged != null) return staged;
            return getWorldFast(ctx.level, pos.getX(), pos.getY(), pos.getZ());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public BlockPos getHeightmapPos(Heightmap.Types type, BlockPos pos) {
            return pos;
        }

        @Override
        public @Nullable ChunkAccess getChunk(int x, int z, ChunkStatus chunkStatus, boolean requireChunk) {
            return ctx.level.getChunk(x, z, chunkStatus, requireChunk);
        }

        @Override
        @SuppressWarnings("deprecation")
        public boolean hasChunk(int chunkX, int chunkZ) {
            return ctx.level.hasChunk(chunkX, chunkZ);
        }

        @Override
        public int getHeight(Heightmap.Types heightmapType, int x, int z) {
            return ctx.level.getHeight(heightmapType, x, z);
        }

        @Override
        public int getSkyDarken() {
            return ctx.level.getSkyDarken();
        }

        @Override
        public BiomeManager getBiomeManager() {
            return ctx.level.getBiomeManager();
        }

        @Override
        public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) {
            return ctx.level.getUncachedNoiseBiome(x, y, z);
        }

        @Override
        public boolean isClientSide() {
            return false;
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getSeaLevel() {
            return ctx.level.getSeaLevel();
        }

        @Override
        public DimensionType dimensionType() {
            return ctx.level.dimensionType();
        }

        @Override
        public RegistryAccess registryAccess() {
            return ctx.level.registryAccess();
        }

        @Override
        public FeatureFlagSet enabledFeatures() {
            return ctx.level.enabledFeatures();
        }

        @Override
        public float getShade(Direction direction, boolean shade) {
            return ctx.level.getShade(direction, shade);
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return ctx.level.getLightEngine();
        }

        @Override
        public WorldBorder getWorldBorder() {
            return ctx.level.getWorldBorder();
        }

        @Override
        public List<VoxelShape> getEntityCollisions(@Nullable Entity entity, AABB collisionBox) {
            return List.of();
        }

        boolean place(BlockPos origin, boolean snowy) {
            if (wood.isEmpty() || leaves.isEmpty()) return false;
            long originKey = origin.asLong();
            if (!wood.containsKey(originKey)) return false;

            Long2ObjectOpenHashMap<BlockState> connectedWood = new Long2ObjectOpenHashMap<>(wood.size());
            LongArrayFIFOQueue woodQueue = new LongArrayFIFOQueue();
            connectedWood.put(originKey, wood.get(originKey));
            woodQueue.enqueue(originKey);
            while (!woodQueue.isEmpty()) {
                long p = woodQueue.dequeueLong();
                int px = BlockPos.getX(p), py = BlockPos.getY(p), pz = BlockPos.getZ(p);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            if (dx == 0 && dy == 0 && dz == 0) continue;
                            long next = BlockPos.asLong(px + dx, py + dy, pz + dz);
                            if (connectedWood.containsKey(next)) continue;
                            BlockState log = wood.get(next);
                            if (log != null) {
                                connectedWood.put(next, log);
                                woodQueue.enqueue(next);
                            }
                        }
                    }
                }
            }
            if (connectedWood.size() != wood.size()) return false;

            LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
            for (long p : connectedWood.keySet()) {
                int px = BlockPos.getX(p), py = BlockPos.getY(p), pz = BlockPos.getZ(p);
                if (ctx.isBlockedZone(px, py, pz)) return false;
                BlockState existing = getWorldFast(ctx.level, px, py, pz);
                if (!existing.getFluidState().isEmpty()) return false;
                if (!existing.isAir() && !existing.is(BlockTags.LEAVES) && !isReplaceableGroundCover(existing)) {
                    return false;
                }
                queue.enqueue(p);
            }

            int planned = leaves.size();
            Long2ObjectOpenHashMap<BlockState> canopy = new Long2ObjectOpenHashMap<>();
            while (!queue.isEmpty()) {
                long p = queue.dequeueLong();
                for (Direction face : FACES) {
                    long next = BlockPos.offset(p, face);
                    BlockState leaf = leaves.remove(next);
                    if (leaf == null) continue;
                    int nx = BlockPos.getX(next), ny = BlockPos.getY(next), nz = BlockPos.getZ(next);
                    if (ctx.isBlockedZone(nx, ny, nz)) continue;
                    BlockState existing = getWorldFast(ctx.level, nx, ny, nz);
                    if (existing.isAir() || isReplaceableGroundCover(existing)) {
                        canopy.put(next, leaf);
                        queue.enqueue(next);
                    } else if (existing.is(BlockTags.LEAVES)) {
                        queue.enqueue(next);
                    }
                }
            }
            if (canopy.size() < Math.max(8, planned / 2)) return false;

            dirt.long2ObjectEntrySet().fastForEach(entry -> {
                long p = entry.getLongKey();
                Block existingGround = getWorldFast(ctx.level, BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p)).getBlock();
                if (isTreeGround(existingGround)) {
                    write(ctx.level, p, Blocks.SNOW_BLOCK.defaultBlockState());
                }
            });
            connectedWood.long2ObjectEntrySet().fastForEach(entry -> write(ctx.level, entry.getLongKey(), entry.getValue()));
            canopy.long2ObjectEntrySet().fastForEach(entry -> write(ctx.level, entry.getLongKey(), entry.getValue()));
            if (snowy) {
                for (long p : canopy.keySet()) {
                    long above = BlockPos.offset(p, Direction.UP);
                    int ax = BlockPos.getX(above), ay = BlockPos.getY(above), az = BlockPos.getZ(above);
                    if (!ctx.isBlockedZone(ax, ay, az) && getWorldFast(ctx.level, ax, ay, az).isAir()) {
                        write(ctx.level, above, SNOW_LAYERS[1]);
                    }
                }
            }
            return true;
        }

        private static void write(ServerLevel level, long pos, BlockState state) {
            int x = BlockPos.getX(pos), z = BlockPos.getZ(pos);
            setFast(level.getChunk(x >> 4, z >> 4), x & 15, BlockPos.getY(pos), z & 15, state);
        }
    }

    private static void growSnowyVanillaConifer(
            TreeGrowContext ctx,
            int x,
            int baseY,
            int z,
            double variant,
            RandomSource random
    ) {
        if (!isTreeGround(getWorldFast(ctx.level, x, baseY - 1, z).getBlock())) {
            return;
        }
        BlockPos origin = new BlockPos(x, baseY, z);
        // Pine has a tall bare trunk with a high sparse crown (very wintry & open sightlines!); mix with Spruce
        ResourceKey<ConfiguredFeature<?, ?>> primary = variant > 0.88 ? TreeFeatures.PINE : TreeFeatures.SPRUCE;
        if (!tryGrowConfiguredTree(ctx, primary, origin, random, true) && primary != TreeFeatures.SPRUCE) {
            tryGrowConfiguredTree(ctx, TreeFeatures.SPRUCE, origin, random, true);
        }
    }

    private static boolean tryGrowConfiguredTree(
            TreeGrowContext ctx,
            ResourceKey<ConfiguredFeature<?, ?>> featureKey,
            BlockPos origin,
            RandomSource random,
            boolean snowy
    ) {
        ConfiguredFeature<?, ?> configured = ctx.configuredFeatures.get(featureKey);
        if (configured == null || !(configured.config() instanceof TreeConfiguration config)) {
            return false;
        }

        int treeHeight = config.trunkPlacer.getTreeHeight(random);
        int foliageHeight = config.foliagePlacer.foliageHeight(random, treeHeight, config);
        int trunkTopOffset = treeHeight - foliageHeight;
        int foliageRadius = config.foliagePlacer.foliageRadius(random, trunkTopOffset);
        BlockPos trunkOrigin = config.rootPlacer.map(rp -> rp.getTrunkOrigin(origin, random)).orElse(origin);
        int minY = Math.min(origin.getY(), trunkOrigin.getY());
        int maxY = Math.max(origin.getY(), trunkOrigin.getY()) + treeHeight + 1;
        if (minY < ctx.level.getMinBuildHeight() + 1 || maxY > ctx.level.getMaxBuildHeight()) {
            return false;
        }

        TreePlan plan = new TreePlan(ctx);
        OptionalInt minClipped = config.minimumSize.minClippedHeight();
        int freeHeight = getMaxFreeTreeHeight(plan, treeHeight, trunkOrigin, config);
        if (freeHeight < treeHeight && (minClipped.isEmpty() || freeHeight < minClipped.getAsInt())) {
            return false;
        }

        BiConsumer<BlockPos, BlockState> trunkSetter = plan::acceptTrunkOrDirt;
        if (config.rootPlacer.isPresent()
                && !config.rootPlacer.get().placeRoots(plan, trunkSetter, random, origin, trunkOrigin, config)) {
            return false;
        }

        List<FoliagePlacer.FoliageAttachment> attachments =
                config.trunkPlacer.placeTrunk(plan, trunkSetter, random, freeHeight, trunkOrigin, config);
        FoliagePlacer.FoliageSetter foliageSetter = new FoliagePlacer.FoliageSetter() {
            @Override
            public void set(BlockPos pos, BlockState state) {
                plan.acceptLeaf(pos, state);
            }

            @Override
            public boolean isSet(BlockPos pos) {
                return plan.hasLeaf(pos);
            }
        };
        for (FoliagePlacer.FoliageAttachment attachment : attachments) {
            config.foliagePlacer.createFoliage(plan, foliageSetter, random, config, freeHeight, attachment,
                    foliageHeight, foliageRadius);
        }

        return plan.place(trunkOrigin, snowy);
    }

    private static int getMaxFreeTreeHeight(
            LevelSimulatedReader reader,
            int maxHeight,
            BlockPos pos,
            TreeConfiguration config
    ) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = 0; y <= maxHeight + 1; y++) {
            int radius = config.minimumSize.getSizeAtHeight(maxHeight, y);
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    cursor.setWithOffset(pos, dx, y, dz);
                    if (!config.trunkPlacer.isFree(reader, cursor)
                            || (!config.ignoreVines && reader.isStateAtPosition(cursor, s -> s.is(Blocks.VINE)))) {
                        return y - 2;
                    }
                }
            }
        }
        return maxHeight;
    }

    private static boolean isTreeGround(Block ground) {
        return ground == Blocks.SNOW_BLOCK
                || ground == Blocks.POWDER_SNOW
                || ground == Blocks.COARSE_DIRT
                || ground == Blocks.DIRT
                || ground == Blocks.PODZOL
                || ground == Blocks.GRAVEL
                || ground == Blocks.STONE
                || ground == Blocks.CALCITE
                || ground == Blocks.PACKED_ICE;
    }

    private static boolean isReplaceableGroundCover(BlockState state) {
        return state.is(Blocks.SNOW)
                || state.is(Blocks.DEAD_BUSH)
                || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.FERN);
    }

    public record PlacedSiteMask(int minX, int minZ, int maxX, int maxZ) {
        public boolean containsXZ(int x, int z, int margin) {
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin;
        }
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
        section.setBlockState(lx & 15, worldY & 15, worldZOrLocal(lz), state, false);
    }

    private static int worldZOrLocal(int lz) {
        return lz & 15;
    }
}
