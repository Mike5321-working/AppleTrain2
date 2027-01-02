package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.AppleTrainMod;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Discovers all {@code .nbt} apocalyptic glacial ruins (built-in snow-covered ruined houses &amp;
 * railway structures under {@code data/appletrain/structure/scenery/*.nbt}, datapack extensions,
 * and programmatically registered structure IDs), analyzes their support points automatically via
 * {@link StructureSupportAnalyzer}, and sites them sparsely across snowfields, frozen lake shores,
 * and trackside points with weathered foundations and drifted snow.
 */
public final class SceneryBuildingPlacer {
    private static final String SCENERY_STRUCTURE_FOLDER = "structure/scenery";
    private static final List<ResourceLocation> BUILTIN_IDS = List.of(
            AppleTrainMod.id("scenery/ruined_spruce_cabin"),
            AppleTrainMod.id("scenery/ruined_stone_cottage"),
            AppleTrainMod.id("scenery/ruined_two_story_house"),
            AppleTrainMod.id("scenery/ruined_frozen_watchtower"),
            AppleTrainMod.id("scenery/ruined_railway_depot"),
            AppleTrainMod.id("scenery/ruined_signal_box"),
            AppleTrainMod.id("scenery/ruined_water_tower"),
            AppleTrainMod.id("scenery/ruined_lakeside_boathouse")
    );

    private static final Set<ResourceLocation> EXTRA_REGISTERED_IDS = new LinkedHashSet<>();

    private final Map<ResourceLocation, StructureSupportAnalyzer.BuildingBlueprint> blueprints = new LinkedHashMap<>();
    private final ArrayDeque<ResourceLocation> pending;

    public SceneryBuildingPlacer(ServerLevel level) {
        this(level, false);
    }

    SceneryBuildingPlacer(ServerLevel level, boolean incremental) {
        pending = new ArrayDeque<>(discoverIds(level));
        if (!incremental) loadBlueprints(level, pending.size());
    }

    boolean loadBlueprints(ServerLevel level, int limit) {
        while (limit-- > 0 && !pending.isEmpty()) {
            ResourceLocation id = pending.removeFirst();
            Optional<StructureTemplate> opt = level.getStructureManager().get(id);
            if (opt.isPresent() && opt.get().getSize().getX() > 0) {
                blueprints.put(id, StructureSupportAnalyzer.analyze(id, opt.get(),
                        level.registryAccess().lookupOrThrow(Registries.BLOCK)));
            }
        }
        return pending.isEmpty();
    }

    /**
     * Public extension hook: any addon or runtime command can register additional {@code StructureTemplate}
     * IDs and they will automatically receive footprint support-point detection, foundations, and snow cover.
     */
    public static void registerExtraStructure(ResourceLocation structureId) {
        synchronized (EXTRA_REGISTERED_IDS) {
            EXTRA_REGISTERED_IDS.add(structureId);
        }
    }

    public Map<ResourceLocation, StructureSupportAnalyzer.BuildingBlueprint> blueprints() {
        return blueprints;
    }

    private static Set<ResourceLocation> discoverIds(ServerLevel level) {
        MinecraftServer server = level.getServer();
        Set<ResourceLocation> candidateIds = new LinkedHashSet<>(BUILTIN_IDS);
        synchronized (EXTRA_REGISTERED_IDS) {
            candidateIds.addAll(EXTRA_REGISTERED_IDS);
        }

        server.getResourceManager().listResources(SCENERY_STRUCTURE_FOLDER, path -> path.getPath().endsWith(".nbt"))
                .keySet()
                .stream()
                .sorted(Comparator.comparing(ResourceLocation::toString))
                .forEach(fileLoc -> {
                    String rawPath = fileLoc.getPath();
                    if (rawPath.startsWith("structure/") && rawPath.endsWith(".nbt")) {
                        String templatePath = rawPath.substring("structure/".length(), rawPath.length() - ".nbt".length());
                        candidateIds.add(ResourceLocation.fromNamespaceAndPath(fileLoc.getNamespace(), templatePath));
                    }
                });

        return candidateIds;
    }

    /**
     * Sites snow-buried ruined houses, watchtowers, boathouses, and derelict railway buildings
     * strictly inside {@code segment}'s active interior away from seam boundaries.
     */
    public List<SceneryTerrainBuilder.PlacedSiteMask> placeSegmentBuildings(
            ServerLevel sceneryLevel,
            SeamlessTerrainField field,
            ScenerySegmentKind segment,
            int regionStartChunkX,
            RailwayProfile profile
    ) {
        var batch = planBuildings(sceneryLevel, field, segment, regionStartChunkX, profile);
        while (!batch.sites.isEmpty()) batch.sites.removeFirst().run();
        return batch.masks;
    }

    static final class BuildingBatch {
        final ArrayDeque<Runnable> sites = new ArrayDeque<>();
        final List<SceneryTerrainBuilder.PlacedSiteMask> masks = new ArrayList<>();
    }

    BuildingBatch planBuildings(ServerLevel sceneryLevel, SeamlessTerrainField field, ScenerySegmentKind segment,
                                int regionStartChunkX, RailwayProfile profile) {
        BuildingBatch batch = new BuildingBatch();
        if (blueprints.isEmpty() || segment == ScenerySegmentKind.TUNNEL_BODY) return batch;

        var sampleGrid = profile.terrain();
        int activeStartMinWorldX = (regionStartChunkX + ScenerySegmentKind.HALO_CHUNKS_X) * 16;
        int segLen = segment.lengthBlocks();
        int minBlockZ = -ScenerySegmentKind.HALF_CHUNKS_Z * 16;
        int railY = TrainEnvelope.SCENERY_RAIL_Y;
        RandomSource random = RandomSource.create(field.seed() ^ (segment.ordinal() * 0x9E3779B97F4A7C15L));

        // 1. Derelict trackside signal box or ruptured frozen water tower near tunnel portals & lonely stretches
        StructureSupportAnalyzer.BuildingBlueprint signal = pickByRole(
                StructureSupportAnalyzer.SiteRole.TRACKSIDE_SIGNAL, segment.ordinal() + 3, field);
        if (signal != null && (segment == ScenerySegmentKind.TUNNEL_ENTER
                || segment == ScenerySegmentKind.A || segment == ScenerySegmentKind.C)) {
            int side = (field.hashUnit(segment.ordinal() * 97L + 5) < 0.5) ? -1 : 1;
            Rotation rot = side < 0 ? Rotation.NONE : Rotation.CLOCKWISE_180;
            Vec3i rSize = signal.rotatedSize(rot);
            int targetLocalX = segment == ScenerySegmentKind.TUNNEL_ENTER
                    ? 46
                    : 26 + (int) (field.hashUnit(segment.ordinal() * 131L + 7) * 92);
            var section = profile.sections()[targetLocalX + ScenerySegmentKind.HALO_CHUNKS_X * 16];
            int targetRelZ = side < 0
                    ? section.minZ() - 8 - rSize.getZ()
                    : section.maxZ() + 8;
            batch.sites.addLast(() -> tryPlaceAt(sceneryLevel, signal, activeStartMinWorldX, minBlockZ, railY,
                    targetLocalX, targetRelZ, rot, profile, batch, random));
        }

        // 2. Sparse abandoned ruined houses, lakeside boathouse ruins & watchtower ruins across the snowfields
        if (!segment.isTunnelRelated()) {
            int desiredCount = 2 + (int) (field.hashUnit(segment.ordinal() * 263L + 19) * 3); // 2..4 lonely ruin sites
            int stride = Math.max(32, (segLen - 28) / desiredCount);
            int sideFlip = field.hashUnit(segment.ordinal() * 277L + 23) < 0.5 ? 0 : 1;
            for (int slot = 0; slot < desiredCount; slot++) {
                int side = (((slot + sideFlip) % 2) == 0) ? 1 : -1;
                if (field.hashUnit(segment.ordinal() * 283L + slot * 41L) < 0.25) {
                    side = -side;
                }
                Rotation rot = side < 0 ? Rotation.NONE : Rotation.CLOCKWISE_180;

                int approxLocalX = 12 + slot * stride
                        + (int) (field.hashUnit(segment.ordinal() * 401L + slot * 53L) * Math.max(10, stride - 14));
                approxLocalX = Math.clamp(approxLocalX, 8, segLen - 16);
                var section = profile.sections()[approxLocalX + ScenerySegmentKind.HALO_CHUNKS_X * 16];
                int corridorEdge = side < 0 ? -section.minZ() : section.maxZ();
                int distOut = corridorEdge + 14 + (int) (field.hashUnit(segment.ordinal() * 607L + slot * 89L) * 34);

                int probeGx = ScenerySegmentKind.HALO_CHUNKS_X * 16 + Math.clamp(approxLocalX, 4, segLen - 4);
                int probeRelZ = side * Math.min(68, distOut);
                int probeGz = Math.clamp((probeRelZ + TrainEnvelope.SCENERY_CENTER_Z) - minBlockZ, 4, sampleGrid[0].length - 5);
                SeamlessTerrainField.ColumnSample probe = sampleGrid[probeGx][probeGz];

                StructureSupportAnalyzer.BuildingBlueprint chosen = chooseContextualBlueprint(probe, segment.ordinal() * 17 + slot, field);
                if (chosen == null) continue;

                Vec3i rSize = chosen.rotatedSize(rot);
                int minRelZ = side < 0 ? (-distOut - rSize.getZ()) : distOut;
                int clampedLocalX = Math.clamp(approxLocalX, 6, segLen - rSize.getX() - 6);

                batch.sites.addLast(() -> tryPlaceAt(sceneryLevel, chosen, activeStartMinWorldX, minBlockZ, railY,
                        clampedLocalX, minRelZ, rot, profile, batch, random));
            }
        }

        return batch;
    }

    private void tryPlaceAt(
            ServerLevel level,
            StructureSupportAnalyzer.BuildingBlueprint bp,
            int activeStartMinWorldX,
            int minBlockZ,
            int railY,
            int localX,
            int minRelZ,
            Rotation rot,
            RailwayProfile profile,
            BuildingBatch batch,
            RandomSource random
    ) {
        Vec3i rSize = bp.rotatedSize(rot);
        var sampleGrid = profile.terrain();
        int segLen = sampleGrid.length - 2 * ScenerySegmentKind.HALO_CHUNKS_X * 16;
        if (localX < 4 || localX + rSize.getX() > segLen - 4) {
            return;
        }
        int maxRelZ = minRelZ + rSize.getZ() - 1;
        if (minRelZ < -74 || maxRelZ > 78) {
            return;
        }

        int worldMinX = activeStartMinWorldX + localX;
        int worldMinZ = TrainEnvelope.SCENERY_CENTER_Z + minRelZ;
        for (SceneryTerrainBuilder.PlacedSiteMask existing : batch.masks) {
            if (existing.containsXZ(worldMinX, worldMinZ, 10)
                    || existing.containsXZ(worldMinX + rSize.getX() - 1, worldMinZ + rSize.getZ() - 1, 10)) {
                return;
            }
        }

        int minSurf = Integer.MAX_VALUE;
        int maxSurf = Integer.MIN_VALUE;
        int sumSurf = 0;
        int count = 0;
        for (int dx = 0; dx < rSize.getX(); dx++) {
            int gx = ScenerySegmentKind.HALO_CHUNKS_X * 16 + localX + dx;
            var section = profile.sections()[gx];
            if (maxRelZ >= section.minZ() - 6 && minRelZ <= section.maxZ() + 6) return;
            for (int dz = 0; dz < rSize.getZ(); dz++) {
                int gz = (worldMinZ + dz) - minBlockZ;
                if (gx < 0 || gx >= sampleGrid.length || gz < 0 || gz >= sampleGrid[0].length) return;
                SeamlessTerrainField.ColumnSample c = sampleGrid[gx][gz];
                if (c.tunnelRoofed() || c.icefallChannel()) return;
                minSurf = Math.min(minSurf, c.surfaceRelY());
                maxSurf = Math.max(maxSurf, c.surfaceRelY());
                sumSurf += c.surfaceRelY();
                count++;
            }
        }
        if (count == 0) return;
        // Prefer gentler snowy plains, lake shores, and low moraines rather than sheer vertical glacier cliffs
        if ((maxSurf - minSurf) > 16 || maxSurf > 28) {
            return;
        }

        int avgSurf = sumSurf / count;
        boolean lakesideCapable = bp.role() == StructureSupportAnalyzer.SiteRole.LAKESIDE_RUIN
                || bp.role() == StructureSupportAnalyzer.SiteRole.WATCHTOWER_RUIN;
        if (!lakesideCapable && avgSurf < SeamlessTerrainField.WATER_REL_Y + 1) {
            return;
        }
        // Lakeside boathouses & watchtower ruins sit on frozen lake shores/islands, not stranded deep mid-lake
        if (lakesideCapable && avgSurf < SeamlessTerrainField.WATER_REL_Y - 3) {
            return;
        }

        int targetFloorRelY;
        if (lakesideCapable && avgSurf <= SeamlessTerrainField.WATER_REL_Y + 1) {
            targetFloorRelY = SeamlessTerrainField.WATER_REL_Y + 1;
        } else if (bp.role() == StructureSupportAnalyzer.SiteRole.TRACKSIDE_SIGNAL) {
            targetFloorRelY = Math.max(-1, maxSurf + 1);
        } else {
            // Embed floor flush with snowfield elevation so ruins feel half-buried in snowdrifts rather than on tall stilts
            targetFloorRelY = Math.max(SeamlessTerrainField.WATER_REL_Y + 1,
                    Math.min(maxSurf + 1, avgSurf + 1));
        }

        int floorWorldY = railY + targetFloorRelY;
        if (floorWorldY + rSize.getY() >= level.getMaxBuildHeight() - 4) {
            return;
        }

        SupportFoundationBuilder.buildFoundation(level, bp, worldMinX, floorWorldY, worldMinZ, rot);
        batch.sites.addFirst(() -> SupportFoundationBuilder.placeTemplate(
                level, bp, worldMinX, floorWorldY, worldMinZ, rot, random));
        batch.masks.add(new SceneryTerrainBuilder.PlacedSiteMask(
                worldMinX, worldMinZ, worldMinX + rSize.getX() - 1, worldMinZ + rSize.getZ() - 1));
    }

    private StructureSupportAnalyzer.BuildingBlueprint pickByRole(
            StructureSupportAnalyzer.SiteRole role,
            int salt,
            SeamlessTerrainField field
    ) {
        List<StructureSupportAnalyzer.BuildingBlueprint> matches = blueprints.values().stream()
                .filter(b -> b.role() == role)
                .toList();
        if (matches.isEmpty()) return null;
        int idx = (int) (field.hashUnit(salt * 911L + 17) * matches.size()) % matches.size();
        return matches.get(idx);
    }

    private StructureSupportAnalyzer.BuildingBlueprint chooseContextualBlueprint(
            SeamlessTerrainField.ColumnSample probe,
            int slotKey,
            SeamlessTerrainField field
    ) {
        if (probe.biome() == SeamlessTerrainField.BiomeZone.FROZEN_LAKE) {
            boolean pickTower = field.hashUnit(slotKey * 571L + 13) < 0.45;
            StructureSupportAnalyzer.BuildingBlueprint lakeside = pickByRole(
                    pickTower ? StructureSupportAnalyzer.SiteRole.WATCHTOWER_RUIN
                            : StructureSupportAnalyzer.SiteRole.LAKESIDE_RUIN,
                    slotKey, field);
            if (lakeside != null) return lakeside;
        }

        List<StructureSupportAnalyzer.BuildingBlueprint> pool = new ArrayList<>();
        for (StructureSupportAnalyzer.BuildingBlueprint bp : blueprints.values()) {
            if (bp.role() == StructureSupportAnalyzer.SiteRole.TRACKSIDE_SIGNAL
                    || bp.role() == StructureSupportAnalyzer.SiteRole.LAKESIDE_RUIN) {
                continue;
            }
            if (bp.role() == StructureSupportAnalyzer.SiteRole.RUINED_HOUSE) {
                // Weight ruined village cabins, cottages & two-story houses highest across the snowfields
                pool.add(bp);
                pool.add(bp);
                pool.add(bp);
            } else {
                pool.add(bp);
            }
        }
        if (pool.isEmpty()) {
            pool.addAll(blueprints.values());
        }
        if (pool.isEmpty()) return null;
        int idx = (int) (field.hashUnit(slotKey * 1777L + 43) * pool.size()) % pool.size();
        return pool.get(idx);
    }
}
