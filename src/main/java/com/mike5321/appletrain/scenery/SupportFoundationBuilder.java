package com.mike5321.appletrain.scenery;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

import java.util.ArrayList;
import java.util.List;

/**
 * Places any analyzed {@link StructureSupportAnalyzer.BuildingBlueprint} onto uneven mountain,
 * cliff, riverside, or trackside terrain and automatically constructs civil-engineered foundations:
 * <ul>
 *   <li><b>Hillside Excavation &amp; Stepped Retaining Wall</b> when rear terrain rises above floor level.</li>
 *   <li><b>Exact-Footprint Masonry Plinth</b> where terrain drop is shallow ({@code 0..4} blocks).</li>
 *   <li><b>Corbelled Sub-Deck + Auto-Support-Point Pillars &amp; Girder Knee-Braces</b> on medium slopes ({@code 5..13} blocks).</li>
 *   <li><b>Tapered Bridge Piers &amp; Horizontal Cross-Bracing Frames</b> over deep gorges or water ({@code > 13} blocks).</li>
 * </ul>
 */
public final class SupportFoundationBuilder {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    public record BuiltFoundation(
            BlockPos minWorldPos,
            Vec3i rotatedSize,
            int floorWorldY,
            int supportPillarsBuilt,
            int maxDropHeight,
            int foundationBlocksPlaced
    ) {}

    private SupportFoundationBuilder() {
    }

    /**
     * Places {@code blueprint} with its rotated bounding-box minimum corner at
     * {@code (minWorldX, floorWorldY, minWorldZ)} and builds adaptive supports down to solid rock.
     */
    public static BuiltFoundation placeWithSupports(
            ServerLevel level,
            StructureSupportAnalyzer.BuildingBlueprint blueprint,
            int minWorldX,
            int floorWorldY,
            int minWorldZ,
            Rotation rotation,
            RandomSource random
    ) {
        var foundation = buildFoundation(level, blueprint, minWorldX, floorWorldY, minWorldZ, rotation);
        placeTemplate(level, blueprint, minWorldX, floorWorldY, minWorldZ, rotation, random);
        return foundation;
    }

    static BuiltFoundation buildFoundation(ServerLevel level, StructureSupportAnalyzer.BuildingBlueprint blueprint,
                                           int minWorldX, int floorWorldY, int minWorldZ, Rotation rotation) {
        Vec3i rSize = blueprint.rotatedSize(rotation);
        int rxLen = rSize.getX();
        int ryLen = rSize.getY();
        int rzLen = rSize.getZ();
        StructureSupportAnalyzer.FoundationStyle style = blueprint.style();

        Block plinth = style.plinthBlock();
        Block pillar = style.pillarBlock();
        Block footing = style.footingBlock();
        Block beam = style.beamBlock();

        int foundationBlocks = 0;
        int maxDrop = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        // 1. Hillside cut & stepped Create masonry retaining wall around a 1-block drainage apron
        for (int dx = -1; dx <= rxLen; dx++) {
            for (int dz = -1; dz <= rzLen; dz++) {
                int wx = minWorldX + dx;
                int wz = minWorldZ + dz;
                boolean insideBox = dx >= 0 && dx < rxLen && dz >= 0 && dz < rzLen;
                boolean apronRing = !insideBox;

                int solidTop = findSolidTerrainY(level, wx, floorWorldY + ryLen + 6, wz);
                if (insideBox) {
                    // Clear air volume for the building itself so cliff ledges/snow never poke indoors
                    for (int y = floorWorldY; y <= floorWorldY + ryLen + 2; y++) {
                        cursor.set(wx, y, wz);
                        if (!level.getBlockState(cursor).isAir()) {
                            level.setBlock(cursor, Blocks.AIR.defaultBlockState(), FLAGS);
                        }
                    }
                } else if (apronRing && solidTop > floorWorldY) {
                    // Stepped retaining wall holding back higher hillside behind/beside the building
                    int retainTop = Math.min(solidTop, floorWorldY + Math.min(6, ryLen - 1));
                    for (int y = floorWorldY; y <= retainTop; y++) {
                        Block wallBlock = (y == retainTop) ? footing : plinth;
                        level.setBlock(cursor.set(wx, y, wz), wallBlock.defaultBlockState(), FLAGS);
                        foundationBlocks++;
                    }
                    for (int y = retainTop + 1; y <= solidTop + 2; y++) {
                        cursor.set(wx, y, wz);
                        if (!level.getBlockState(cursor).isAir()) {
                            level.setBlock(cursor, Blocks.AIR.defaultBlockState(), FLAGS);
                        }
                    }
                }
            }
        }

        // Pre-sample natural load-bearing ground elevation before placing sub-deck blocks at floorWorldY - 1
        int[][] groundGrid = new int[rxLen][rzLen];
        for (int rx = 0; rx < rxLen; rx++) {
            for (int rz = 0; rz < rzLen; rz++) {
                groundGrid[rx][rz] = findSolidTerrainY(level, minWorldX + rx, floorWorldY - 1, minWorldZ + rz);
            }
        }

        // 2. Exact-shape sub-floor plinth (for shallow drops) or engineered structural deck beam (for deep drops)
        for (int rx = 0; rx < rxLen; rx++) {
            for (int rz = 0; rz < rzLen; rz++) {
                if (!blueprint.isSolidFootprintRotated(rx, rz, rotation)) {
                    continue;
                }
                int wx = minWorldX + rx;
                int wz = minWorldZ + rz;
                int groundY = groundGrid[rx][rz];
                int drop = (floorWorldY - 1) - groundY;
                maxDrop = Math.max(maxDrop, Math.max(0, drop));

                if (drop <= 4) {
                    // Solid masonry plinth extending 2 blocks into solid ground
                    for (int y = groundY - 1; y <= floorWorldY - 1; y++) {
                        Block b = (y == floorWorldY - 1) ? footing : plinth;
                        level.setBlock(cursor.set(wx, y, wz), b.defaultBlockState(), FLAGS);
                        foundationBlocks++;
                    }
                } else {
                    // Engineered structural sub-deck platform above stilted/pier supports
                    boolean perimeter = rx == 0 || rx == rxLen - 1 || rz == 0 || rz == rzLen - 1
                            || !blueprint.isSolidFootprintRotated(rx - 1, rz, rotation)
                            || !blueprint.isSolidFootprintRotated(rx + 1, rz, rotation)
                            || !blueprint.isSolidFootprintRotated(rx, rz - 1, rotation)
                            || !blueprint.isSolidFootprintRotated(rx, rz + 1, rotation);
                    level.setBlock(cursor.set(wx, floorWorldY - 1, wz),
                            (perimeter ? beam : plinth).defaultBlockState(), FLAGS);
                    foundationBlocks++;
                    if (perimeter) {
                        Direction.Axis girderAxis = (rx == 0 || rx == rxLen - 1) ? Direction.Axis.Z : Direction.Axis.X;
                        level.setBlock(cursor.set(wx, floorWorldY - 2, wz),
                                CreateBlocks.girderAxis(girderAxis), FLAGS);
                        foundationBlocks++;
                    }
                }
            }
        }

        // 3. Load-bearing columns, knee-braces, and tapered deep-gorge piers at every auto-detected SupportAnchor!
        List<ResolvedPillar> deepPillars = new ArrayList<>();
        int pillarsBuilt = 0;

        for (StructureSupportAnalyzer.SupportAnchor anchor : blueprint.supportPoints()) {
            BlockPos rotLocal = anchor.rotate(blueprint.size(), rotation);
            int rxAnchor = rotLocal.getX();
            int rzAnchor = rotLocal.getZ();
            int wx = minWorldX + rxAnchor;
            int wz = minWorldZ + rzAnchor;
            int groundY = (rxAnchor >= 0 && rxAnchor < rxLen && rzAnchor >= 0 && rzAnchor < rzLen)
                    ? groundGrid[rxAnchor][rzAnchor]
                    : findSolidTerrainY(level, wx, floorWorldY - 1, wz);
            int drop = (floorWorldY - 1) - groundY;

            if (drop < 2) {
                // Anchor key block right beneath floor corner even on flat ground
                level.setBlock(cursor.set(wx, floorWorldY - 1, wz),
                        CreateBlocks.axisState(pillar, Direction.Axis.Y), FLAGS);
                continue;
            }

            pillarsBuilt++;
            int embedBottom = Math.max(level.getMinBuildHeight() + 1, groundY - 2);
            BlockState verticalPillar = CreateBlocks.axisState(pillar, Direction.Axis.Y);

            // Main vertical structural shaft from embedBottom up to floorWorldY - 1
            for (int y = embedBottom; y <= floorWorldY - 1; y++) {
                boolean band = (floorWorldY - 1 - y) > 0 && (floorWorldY - 1 - y) % 6 == 0;
                BlockState shaftState = band ? CreateBlocks.andesiteCasing().defaultBlockState() : verticalPillar;
                level.setBlock(cursor.set(wx, y, wz), shaftState, FLAGS);
                foundationBlocks++;
            }

            // Widened masonry footing pad anchored at ground/riverbed base
            int footingHeight = drop > 12 ? 3 : 2;
            for (int fx = -1; fx <= 1; fx++) {
                for (int fz = -1; fz <= 1; fz++) {
                    if (Math.abs(fx) == 1 && Math.abs(fz) == 1 && drop <= 12) continue;
                    int px = wx + fx;
                    int pz = wz + fz;
                    int prx = px - minWorldX;
                    int prz = pz - minWorldZ;
                    int localGround = (prx >= 0 && prx < rxLen && prz >= 0 && prz < rzLen)
                            ? groundGrid[prx][prz]
                            : findSolidTerrainY(level, px, groundY + 3, pz);
                    int padTop = Math.min(floorWorldY - 2, Math.max(groundY, localGround) + footingHeight - 1);
                    for (int y = Math.max(level.getMinBuildHeight() + 1, localGround - 1); y <= padTop; y++) {
                        cursor.set(px, y, pz);
                        if (fx == 0 && fz == 0 && y > groundY) continue;
                        level.setBlock(cursor, footing.defaultBlockState(), FLAGS);
                        foundationBlocks++;
                    }
                }
            }

            // Upper corbel / knee-braces supporting the sub-deck beam around the column capital
            if (drop >= 5) {
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    int bx = wx + dir.getStepX();
                    int bz = wz + dir.getStepZ();
                    int rx = bx - minWorldX;
                    int rz = bz - minWorldZ;
                    if (rx >= 0 && rx < rxLen && rz >= 0 && rz < rzLen
                            && blueprint.isSolidFootprintRotated(rx, rz, rotation)) {
                        cursor.set(bx, floorWorldY - 2, bz);
                        level.setBlock(cursor, CreateBlocks.girderAxis(dir.getAxis()), FLAGS);
                        cursor.set(bx, floorWorldY - 3, bz);
                        if (level.getBlockState(cursor).isAir() || !level.getFluidState(cursor).isEmpty()) {
                            level.setBlock(cursor, CreateBlocks.girderAxis(dir.getAxis()), FLAGS);
                        }
                        foundationBlocks += 2;
                    }
                }
            }

            if (drop >= 8) {
                deepPillars.add(new ResolvedPillar(wx, wz, groundY, anchor.kind()));
            }
        }

        // 4. Horizontal Create metal-girder cross-tie struts connecting adjacent deep pillars every 6 blocks!
        for (int i = 0; i < deepPillars.size(); i++) {
            ResolvedPillar a = deepPillars.get(i);
            for (int j = i + 1; j < deepPillars.size(); j++) {
                ResolvedPillar b = deepPillars.get(j);
                boolean alignedX = a.z == b.z && Math.abs(a.x - b.x) <= StructureSupportAnalyzer.MAX_UNSUPPORTED_SPAN + 2;
                boolean alignedZ = a.x == b.x && Math.abs(a.z - b.z) <= StructureSupportAnalyzer.MAX_UNSUPPORTED_SPAN + 2;
                if (!alignedX && !alignedZ) continue;

                int lowestCommonTop = floorWorldY - 6;
                int highestGround = Math.max(a.groundY, b.groundY) + 2;
                Direction.Axis axis = alignedX ? Direction.Axis.X : Direction.Axis.Z;
                BlockState tie = CreateBlocks.girderAxis(axis);

                for (int y = lowestCommonTop; y >= highestGround; y -= 6) {
                    if (alignedX) {
                        for (int x = Math.min(a.x, b.x) + 1; x < Math.max(a.x, b.x); x++) {
                            level.setBlock(cursor.set(x, y, a.z), tie, FLAGS);
                            foundationBlocks++;
                        }
                    } else {
                        for (int z = Math.min(a.z, b.z) + 1; z < Math.max(a.z, b.z); z++) {
                            level.setBlock(cursor.set(a.x, y, z), tie, FLAGS);
                            foundationBlocks++;
                        }
                    }
                }
            }
        }

        return new BuiltFoundation(
                new BlockPos(minWorldX, floorWorldY, minWorldZ),
                rSize,
                floorWorldY,
                pillarsBuilt,
                maxDrop,
                foundationBlocks
        );
    }

    static void placeTemplate(ServerLevel level, StructureSupportAnalyzer.BuildingBlueprint blueprint,
                              int minWorldX, int floorWorldY, int minWorldZ, Rotation rotation, RandomSource random) {
        BlockPos origin = getTemplatePlacementOrigin(minWorldX, floorWorldY - blueprint.baseLayerY(), minWorldZ,
                blueprint.size(), rotation);
        StructurePlaceSettings settings = new StructurePlaceSettings()
                .setRotation(rotation)
                .setMirror(Mirror.NONE)
                .setIgnoreEntities(false);
        blueprint.template().placeInWorld(level, origin, origin, settings, random, FLAGS);

        // Blanket exposed top surfaces of the ruin & retaining apron in fresh multi-layer snowdrifts
        Vec3i rSize = blueprint.rotatedSize(rotation);
        BlockPos.MutableBlockPos scan = new BlockPos.MutableBlockPos();
        int maxTopY = Math.min(level.getMaxBuildHeight() - 2, floorWorldY + rSize.getY() + 2);
        for (int dx = -1; dx <= rSize.getX(); dx++) {
            for (int dz = -1; dz <= rSize.getZ(); dz++) {
                int wx = minWorldX + dx;
                int wz = minWorldZ + dz;
                for (int y = maxTopY; y >= floorWorldY - 1; y--) {
                    BlockState cur = level.getBlockState(scan.set(wx, y, wz));
                    if (cur.isAir()) continue;
                    if (cur.is(Blocks.SNOW)) break;
                    if (cur.isFaceSturdy(level, scan, Direction.UP)
                            && level.getBlockState(scan.set(wx, y + 1, wz)).isAir()
                            && random.nextFloat() < 0.85F) {
                        int layers = 1 + random.nextInt(3);
                        level.setBlock(scan, Blocks.SNOW.defaultBlockState()
                                .setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, layers), FLAGS);
                    }
                    break;
                }
            }
        }
    }

    /**
     * Computes the exact pivot/start {@link BlockPos} required by {@link net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate#placeInWorld}
     * so the rotated structure's minimum world corner lands at {@code (minWorldX, baseWorldY, minWorldZ)}.
     */
    static BlockPos getTemplatePlacementOrigin(int minWorldX, int baseWorldY, int minWorldZ, Vec3i rawSize, Rotation rotation) {
        return switch (rotation) {
            case NONE -> new BlockPos(minWorldX, baseWorldY, minWorldZ);
            case CLOCKWISE_180 -> new BlockPos(minWorldX + rawSize.getX() - 1, baseWorldY, minWorldZ + rawSize.getZ() - 1);
            case CLOCKWISE_90 -> new BlockPos(minWorldX + rawSize.getZ() - 1, baseWorldY, minWorldZ);
            case COUNTERCLOCKWISE_90 -> new BlockPos(minWorldX, baseWorldY, minWorldZ + rawSize.getX() - 1);
        };
    }

    /** Scans downward ignoring air, water, leaves, snow layers, and plants to find load-bearing rock/soil. */
    public static int findSolidTerrainY(ServerLevel level, int worldX, int startY, int worldZ) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int top = Math.min(level.getMaxBuildHeight() - 1, startY);
        int bottom = level.getMinBuildHeight();
        for (int y = top; y > bottom; y--) {
            BlockState state = level.getBlockState(pos.set(worldX, y, worldZ));
            if (isLoadBearingGround(state)) {
                return y;
            }
        }
        return bottom;
    }

    private static boolean isLoadBearingGround(BlockState state) {
        if (state.isAir() || !state.getFluidState().isEmpty() || state.canBeReplaced()) {
            return false;
        }
        Block b = state.getBlock();
        return !(b instanceof net.minecraft.world.level.block.LeavesBlock)
                && b != Blocks.SNOW
                && b != Blocks.ICE;
    }

    private record ResolvedPillar(int x, int z, int groundY, StructureSupportAnalyzer.AnchorKind kind) {}
}
