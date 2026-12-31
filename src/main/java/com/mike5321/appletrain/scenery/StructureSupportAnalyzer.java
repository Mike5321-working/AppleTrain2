package com.mike5321.appletrain.scenery;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Universal zero-config footprint & structural load-bearing support-point analyzer for ANY
 * {@link StructureTemplate} ({@code .nbt} building).
 *
 * <p>Drop any new {@code .nbt} building into {@code data/<namespace>/structure/scenery/*.nbt} and
 * this analyzer automatically:
 * <ol>
 *   <li>Finds the lowest structural floor layer and extracts its exact 2D solid footprint mask.</li>
 *   <li>Detects primary corner support anchors and distributes perimeter & interior load-bearing
 *       column points so no structural span exceeds {@value #MAX_UNSUPPORTED_SPAN} blocks.</li>
 *   <li>Infers a matching Create/masonry foundation material palette and preferred terrain siting role.</li>
 * </ol>
 */
public final class StructureSupportAnalyzer {
    public static final int MAX_UNSUPPORTED_SPAN = 5;

    public enum AnchorKind {
        CORNER,
        PERIMETER_PIER,
        INTERIOR_COLUMN
    }

    public record SupportAnchor(int localX, int localZ, AnchorKind kind) {
        public BlockPos rotate(Vec3i rawSize, Rotation rotation) {
            return switch (rotation) {
                case NONE -> new BlockPos(localX, 0, localZ);
                case CLOCKWISE_180 -> new BlockPos(rawSize.getX() - 1 - localX, 0, rawSize.getZ() - 1 - localZ);
                case CLOCKWISE_90 -> new BlockPos(rawSize.getZ() - 1 - localZ, 0, localX);
                case COUNTERCLOCKWISE_90 -> new BlockPos(localZ, 0, rawSize.getX() - 1 - localX);
            };
        }
    }

    public enum FoundationStyle {
        CREATE_ANDESITE,
        INDUSTRIAL_DEEPSLATE,
        LIMESTONE_ALPINE,
        TIMBER_TRUSS;

        public Block plinthBlock() {
            return switch (this) {
                case CREATE_ANDESITE -> CreateBlocks.smallAndesiteBricks();
                case INDUSTRIAL_DEEPSLATE -> CreateBlocks.smallDeepslateBricks();
                case LIMESTONE_ALPINE -> CreateBlocks.smallLimestoneBricks();
                case TIMBER_TRUSS -> CreateBlocks.polishedCutAndesite();
            };
        }

        public Block pillarBlock() {
            return switch (this) {
                case CREATE_ANDESITE -> CreateBlocks.andesiteCasing();
                case INDUSTRIAL_DEEPSLATE -> CreateBlocks.industrialIron();
                case LIMESTONE_ALPINE -> CreateBlocks.limestonePillar();
                case TIMBER_TRUSS -> Blocks.STRIPPED_SPRUCE_LOG;
            };
        }

        public Block footingBlock() {
            return switch (this) {
                case CREATE_ANDESITE -> CreateBlocks.polishedCutAndesite();
                case INDUSTRIAL_DEEPSLATE -> CreateBlocks.polishedCutDeepslate();
                case LIMESTONE_ALPINE -> CreateBlocks.polishedLimestone();
                case TIMBER_TRUSS -> CreateBlocks.smallAndesiteBricks();
            };
        }

        public Block beamBlock() {
            return switch (this) {
                case CREATE_ANDESITE -> CreateBlocks.andesiteCasing();
                case INDUSTRIAL_DEEPSLATE -> CreateBlocks.brassCasing();
                case LIMESTONE_ALPINE -> CreateBlocks.polishedLimestone();
                case TIMBER_TRUSS -> Blocks.SPRUCE_PLANKS;
            };
        }
    }

    public enum SiteRole {
        WATER_MILL,
        TRACKSIDE_SIGNAL,
        HIGHLAND_WINDMILL,
        ALPINE_LODGE,
        LAKESIDE_BEACON,
        CHERRY_PAVILION,
        GENERAL_BUILDING
    }

    public record BuildingBlueprint(
            ResourceLocation id,
            StructureTemplate template,
            Vec3i size,
            int baseLayerY,
            boolean[][] solidFootprint,
            List<SupportAnchor> supportPoints,
            FoundationStyle style,
            SiteRole role
    ) {
        public Vec3i rotatedSize(Rotation rotation) {
            return switch (rotation) {
                case NONE, CLOCKWISE_180 -> size;
                case CLOCKWISE_90, COUNTERCLOCKWISE_90 -> new Vec3i(size.getZ(), size.getY(), size.getX());
            };
        }

        public boolean isSolidFootprintRotated(int rx, int rz, Rotation rotation) {
            int lx;
            int lz;
            switch (rotation) {
                case NONE -> {
                    lx = rx;
                    lz = rz;
                }
                case CLOCKWISE_180 -> {
                    lx = size.getX() - 1 - rx;
                    lz = size.getZ() - 1 - rz;
                }
                case CLOCKWISE_90 -> {
                    lx = rz;
                    lz = size.getZ() - 1 - rx;
                }
                case COUNTERCLOCKWISE_90 -> {
                    lx = size.getX() - 1 - rz;
                    lz = rx;
                }
                default -> {
                    lx = rx;
                    lz = rz;
                }
            }
            return lx >= 0 && lx < size.getX() && lz >= 0 && lz < size.getZ() && solidFootprint[lx][lz];
        }
    }

    private StructureSupportAnalyzer() {
    }

    public static BuildingBlueprint analyze(ResourceLocation id, StructureTemplate template, HolderGetter<Block> blockLookup) {
        Vec3i size = template.getSize();
        int sx = Math.max(1, size.getX());
        int sy = Math.max(1, size.getY());
        int sz = Math.max(1, size.getZ());

        CompoundTag saved = template.save(new CompoundTag());
        List<BlockState> palette = readPalette(saved, blockLookup);
        ListTag blocksTag = saved.getList(StructureTemplate.BLOCKS_TAG, Tag.TAG_COMPOUND);

        boolean[][][] solid = new boolean[sx][sy][sz];
        int industrialVotes = 0;
        int limestoneVotes = 0;
        int timberVotes = 0;
        int waterWheelVotes = 0;
        int windmillVotes = 0;

        for (int i = 0; i < blocksTag.size(); i++) {
            CompoundTag entry = blocksTag.getCompound(i);
            ListTag posList = entry.getList(StructureTemplate.BLOCK_TAG_POS, Tag.TAG_INT);
            int stateIdx = entry.getInt(StructureTemplate.BLOCK_TAG_STATE);
            if (posList.size() < 3 || stateIdx < 0 || stateIdx >= palette.size()) continue;
            int x = posList.getInt(0);
            int y = posList.getInt(1);
            int z = posList.getInt(2);
            if (x < 0 || x >= sx || y < 0 || y >= sy || z < 0 || z >= sz) continue;

            BlockState state = palette.get(stateIdx);
            if (state.isAir()) continue;

            String blockKey = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            if (!state.getFluidState().isEmpty() || !isStructuralBlock(state)) {
                continue;
            }
            solid[x][y][z] = true;

            if (blockKey.contains("water_wheel")) waterWheelVotes += 12;
            if (blockKey.contains("windmill") || blockKey.contains("_sail")) windmillVotes += 12;
            if (blockKey.contains("industrial_iron") || blockKey.contains("deepslate") || blockKey.contains("brick")) {
                industrialVotes++;
            } else if (blockKey.contains("limestone") || blockKey.contains("calcite")) {
                limestoneVotes++;
            } else if (blockKey.contains("spruce") || blockKey.contains("oak") || blockKey.contains("planks")) {
                timberVotes++;
            }
        }

        // Find lowest structural floor layer containing at least 4 solid blocks (or fallback to y=0)
        int baseY = 0;
        for (int y = 0; y < sy; y++) {
            int count = 0;
            for (int x = 0; x < sx; x++) {
                for (int z = 0; z < sz; z++) {
                    if (solid[x][y][z]) count++;
                }
            }
            if (count >= 4) {
                baseY = y;
                break;
            }
        }

        boolean[][] footprint = new boolean[sx][sz];
        int footprintCells = 0;
        for (int x = 0; x < sx; x++) {
            for (int z = 0; z < sz; z++) {
                // Include baseY or baseY+1 so slightly raised thresholds still register structural support
                boolean hasBase = solid[x][baseY][z] || (baseY + 1 < sy && solid[x][baseY + 1][z]);
                footprint[x][z] = hasBase;
                if (hasBase) footprintCells++;
            }
        }
        if (footprintCells == 0) {
            // Fallback for purely decorative/unusual templates: support the four bounding corners
            footprint[0][0] = footprint[sx - 1][0] = footprint[0][sz - 1] = footprint[sx - 1][sz - 1] = true;
        }

        List<SupportAnchor> anchors = extractSupportPoints(footprint, sx, sz);
        FoundationStyle style = inferStyle(industrialVotes, limestoneVotes, timberVotes);
        SiteRole role = inferRole(id, sx, sz, waterWheelVotes, windmillVotes, limestoneVotes);

        return new BuildingBlueprint(id, template, size, baseY, footprint, List.copyOf(anchors), style, role);
    }

    /**
     * Automatically selects structural support points for arbitrary (even non-rectangular L/T/round)
     * building footprints:
     * <ol>
     *   <li>Locates the solid cells closest to all 4 bounding corners ({@link AnchorKind#CORNER}).</li>
     *   <li>Detects convex/concave structural perimeter corners.</li>
     *   <li>Greedily places {@link AnchorKind#PERIMETER_PIER} and {@link AnchorKind#INTERIOR_COLUMN}
     *       supports until every solid base cell is within {@value #MAX_UNSUPPORTED_SPAN} blocks of
     *       a load-bearing support point.</li>
     * </ol>
     */
    static List<SupportAnchor> extractSupportPoints(boolean[][] footprint, int sx, int sz) {
        List<SupportAnchor> anchors = new ArrayList<>();
        List<int[]> perimeter = new ArrayList<>();
        List<int[]> interior = new ArrayList<>();

        int minX = sx, maxX = -1, minZ = sz, maxZ = -1;
        for (int x = 0; x < sx; x++) {
            for (int z = 0; z < sz; z++) {
                if (!footprint[x][z]) continue;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
                boolean cardinalEdge = x == 0 || x == sx - 1 || z == 0 || z == sz - 1
                        || !footprint[x - 1][z] || !footprint[x + 1][z]
                        || !footprint[x][z - 1] || !footprint[x][z + 1];
                boolean diagonalGap = !cardinalEdge && (
                        !footprint[x - 1][z - 1] || !footprint[x + 1][z - 1]
                        || !footprint[x - 1][z + 1] || !footprint[x + 1][z + 1]
                );
                if (cardinalEdge || diagonalGap) {
                    perimeter.add(new int[]{x, z});
                } else {
                    interior.add(new int[]{x, z});
                }
            }
        }

        if (maxX < minX) {
            anchors.add(new SupportAnchor(0, 0, AnchorKind.CORNER));
            return anchors;
        }

        // 1. Primary 4 extremes / corners of the solid footprint
        int[][] targets = {
                {minX, minZ},
                {maxX, minZ},
                {minX, maxZ},
                {maxX, maxZ}
        };
        for (int[] target : targets) {
            int[] best = nearestCell(perimeter.isEmpty() ? interior : perimeter, target[0], target[1]);
            if (best != null && !hasAnchorNear(anchors, best[0], best[1], 1)) {
                anchors.add(new SupportAnchor(best[0], best[1], AnchorKind.CORNER));
            }
        }

        // 2. Geometric convex & concave (re-entrant) corner turns on L-shaped / T-shaped perimeter walls
        for (int[] cell : perimeter) {
            int x = cell[0], z = cell[1];
            boolean n = z > 0 && footprint[x][z - 1];
            boolean s = z + 1 < sz && footprint[x][z + 1];
            boolean w = x > 0 && footprint[x - 1][z];
            boolean e = x + 1 < sx && footprint[x + 1][z];
            boolean convexCorner = (n != s) && (w != e);
            boolean concaveCorner = n && s && w && e && (
                    !footprint[x - 1][z - 1] || !footprint[x + 1][z - 1]
                    || !footprint[x - 1][z + 1] || !footprint[x + 1][z + 1]
            );
            if ((convexCorner || concaveCorner) && !hasAnchorNear(anchors, x, z, 1)) {
                anchors.add(new SupportAnchor(x, z, AnchorKind.CORNER));
            }
        }

        // 3. Cover all remaining perimeter spans > MAX_UNSUPPORTED_SPAN
        coverUncoveredSpans(anchors, perimeter, AnchorKind.PERIMETER_PIER, MAX_UNSUPPORTED_SPAN);

        // 4. Cover wide interior floor spans > MAX_UNSUPPORTED_SPAN + 1
        coverUncoveredSpans(anchors, interior, AnchorKind.INTERIOR_COLUMN, MAX_UNSUPPORTED_SPAN + 1);

        anchors.sort(Comparator.comparingInt(SupportAnchor::localZ).thenComparingInt(SupportAnchor::localX));
        return anchors;
    }

    private static void coverUncoveredSpans(
            List<SupportAnchor> anchors,
            List<int[]> candidates,
            AnchorKind kind,
            int maxSpan
    ) {
        int maxDistSq = maxSpan * maxSpan;
        while (true) {
            int[] farthest = null;
            int bestMinDistSq = -1;
            for (int[] cell : candidates) {
                int minDistSq = nearestAnchorDistSq(anchors, cell[0], cell[1]);
                if (minDistSq > maxDistSq && minDistSq > bestMinDistSq) {
                    bestMinDistSq = minDistSq;
                    farthest = cell;
                }
            }
            if (farthest == null) {
                break;
            }
            anchors.add(new SupportAnchor(farthest[0], farthest[1], kind));
        }
    }

    private static int[] nearestCell(List<int[]> cells, int tx, int tz) {
        int[] best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int[] c : cells) {
            int dx = c[0] - tx;
            int dz = c[1] - tz;
            int d = dx * dx + dz * dz;
            if (d < bestDist) {
                bestDist = d;
                best = c;
            }
        }
        return best;
    }

    private static boolean hasAnchorNear(List<SupportAnchor> anchors, int x, int z, int radius) {
        return nearestAnchorDistSq(anchors, x, z) <= radius * radius;
    }

    private static int nearestAnchorDistSq(List<SupportAnchor> anchors, int x, int z) {
        int best = Integer.MAX_VALUE;
        for (SupportAnchor a : anchors) {
            int dx = a.localX() - x;
            int dz = a.localZ() - z;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return best;
    }

    private static boolean isStructuralBlock(BlockState state) {
        Block b = state.getBlock();
        return b != Blocks.AIR && b != Blocks.CAVE_AIR && b != Blocks.VOID_AIR
                && b != Blocks.SNOW && b != Blocks.LANTERN && b != Blocks.SOUL_LANTERN
                && b != Blocks.CAMPFIRE && !state.canBeReplaced();
    }

    private static FoundationStyle inferStyle(int industrial, int limestone, int timber) {
        if (industrial > limestone && industrial > timber + 20) {
            return FoundationStyle.INDUSTRIAL_DEEPSLATE;
        }
        if (limestone > industrial && limestone >= timber) {
            return FoundationStyle.LIMESTONE_ALPINE;
        }
        if (timber > industrial * 2 && timber > 60) {
            return FoundationStyle.TIMBER_TRUSS;
        }
        return FoundationStyle.CREATE_ANDESITE;
    }

    private static SiteRole inferRole(
            ResourceLocation id,
            int sx,
            int sz,
            int waterWheelVotes,
            int windmillVotes,
            int limestoneVotes
    ) {
        String name = id.getPath().toLowerCase(Locale.ROOT);
        if (waterWheelVotes > 0 || name.contains("waterwheel") || name.contains("mill") || name.contains("hydro")) {
            return SiteRole.WATER_MILL;
        }
        if (name.contains("lighthouse") || name.contains("beacon") || name.contains("harbor") || name.contains("pier")) {
            return SiteRole.LAKESIDE_BEACON;
        }
        if (name.contains("cherry") || name.contains("pavilion") || name.contains("pagoda")) {
            return SiteRole.CHERRY_PAVILION;
        }
        if (name.contains("signal") || name.contains("water_tower") || (sx <= 10 && sz <= 10 && name.contains("tower"))) {
            return SiteRole.TRACKSIDE_SIGNAL;
        }
        if (windmillVotes > 0 || name.contains("windmill")) {
            return SiteRole.HIGHLAND_WINDMILL;
        }
        if (name.contains("alpine") || name.contains("chalet") || limestoneVotes > 80) {
            return SiteRole.ALPINE_LODGE;
        }
        return SiteRole.GENERAL_BUILDING;
    }

    private static List<BlockState> readPalette(CompoundTag saved, HolderGetter<Block> blockLookup) {
        List<BlockState> result = new ArrayList<>();
        ListTag paletteTag = saved.getList(StructureTemplate.PALETTE_TAG, Tag.TAG_COMPOUND);
        if (paletteTag.isEmpty() && saved.contains(StructureTemplate.PALETTE_LIST_TAG, Tag.TAG_LIST)) {
            ListTag palettes = saved.getList(StructureTemplate.PALETTE_LIST_TAG, Tag.TAG_LIST);
            if (!palettes.isEmpty()) {
                paletteTag = palettes.getList(0);
            }
        }
        for (int i = 0; i < paletteTag.size(); i++) {
            result.add(NbtUtils.readBlockState(blockLookup, paletteTag.getCompound(i)));
        }
        return result;
    }
}
