package com.mike5321.appletrain.scenery;

import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.train.CarInstance;
import com.mike5321.appletrain.train.TrainBox;
import com.mike5321.appletrain.train.TrainData;
import com.mike5321.appletrain.train.TrainPlan;
import com.mike5321.appletrain.train.TrainTemplate;
import com.mike5321.appletrain.train.TrainView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Exact geometric clearance and centerline profile of the active train and its optional
 * parallel passing-train (会车) corridor.
 *
 * <p>All relative Y coordinates are measured from {@link #railY()} (where {@code relY = 0} is the
 * top block of the rail/track layer directly beneath the train's lowest wheel/hull block, so every
 * block of the train body lies strictly at {@code relY >= 1}). All relative Z coordinates are
 * measured from {@link #centerZ()} (the train's longitudinal centerline along the X axis).
 */
public record TrainEnvelope(
        BlockPos origin,
        int railY,
        int centerZ,
        int trainLength,
        int minTrainRelZ,
        int maxTrainRelZ,
        int trainHeight,
        boolean dualTrack,
        int parallelTrackRelZ,
        int minCorridorRelZ,
        int maxCorridorRelZ,
        int clearanceHeight
) {
    /** Canonical rail Y inside {@code appletrain:scenery} chunks. */
    public static final int SCENERY_RAIL_Y = 96;
    /** Canonical train centerline Z inside {@code appletrain:scenery} (middle of chunk Z=0). */
    public static final int SCENERY_CENTER_Z = 8;

    private static final int LATERAL_MARGIN = 2;
    private static final int VERTICAL_MARGIN = 3;
    private static final int DEFAULT_BRIDGE_GAP = 3;

    public TrainEnvelope {
        trainLength = Math.max(16, trainLength);
        trainHeight = Math.max(1, trainHeight);
        clearanceHeight = Math.max(trainHeight + VERTICAL_MARGIN, clearanceHeight);
    }

    public int trainWidth() {
        return maxTrainRelZ - minTrainRelZ + 1;
    }

    /** Maximum reserved width, including the optional passing loop. */
    public int corridorWidth() {
        return maxCorridorRelZ - minCorridorRelZ + 1;
    }

    /** Only the main train needs permanent clearance. The larger envelope bounds a potential siding. */
    public int mainMinZ() {
        return minTrainRelZ - LATERAL_MARGIN;
    }

    public int mainMaxZ() {
        return maxTrainRelZ + LATERAL_MARGIN;
    }

    /** Wider trains get a deeper arch above the rectangular clearance, never through its corners. */
    public int archRise() {
        return Math.clamp((mainMaxZ() - mainMinZ() + 4) / 5, 2, 8);
    }

    public int tunnelCeiling(int relZ) {
        double center = (mainMinZ() + mainMaxZ()) * 0.5;
        double radius = (mainMaxZ() - mainMinZ()) * 0.5 + 1;
        double t = (relZ - center) / radius;
        return clearanceHeight + (int) Math.round(archRise() * Math.max(0, 1 - t * t));
    }

    /** Leave enough room for both masonry walls and the rock above the portal crown. */
    public boolean fitsTunnel() {
        int edge = ScenerySegmentKind.VISIBLE_HALF_Z * 16 + SCENERY_CENTER_Z;
        return mainMinZ() - 3 >= -edge && mainMaxZ() + 3 < edge
                && SCENERY_RAIL_Y + clearanceHeight + archRise() + 12 <= SceneryTerrainBuilder.MAX_BUILD_Y;
    }

    /** Permanent clearance. A passing loop adds local space in {@link RailwayProfile.Section}. */
    public boolean inClearance(int relY, int relZ) {
        return relY >= 0 && relY <= clearanceHeight
                && relZ >= mainMinZ() && relZ <= mainMaxZ();
    }

    /** Computes envelope from a modular {@link TrainPlan} before dispatch so terrain can be pre-generated. */
    public static TrainEnvelope fromPlan(TrainData data, TrainPlan plan, boolean enableDualTrack) {
        BlockPos origin = plan.origin();
        int minWorldY = Integer.MAX_VALUE;
        int maxWorldY = Integer.MIN_VALUE;
        int minWorldZ = Integer.MAX_VALUE;
        int maxWorldZ = Integer.MIN_VALUE;
        int totalMaxLength = 0;
        int northSidePorts = 0;
        int southSidePorts = 0;
        boolean foundAny = false;

        for (TrainPlan.Slot slot : plan.slots()) {
            int slotLen = 0;
            for (String candidate : slot.candidates()) {
                TrainTemplate car = data.findTemplate(candidate, true);
                if (car == null) continue;
                foundAny = true;
                TrainBox box = car.box();
                int baseline = car.anchor() != null ? car.anchor().getY() : 0;
                TrainBox placed = box.at(origin.east(totalMaxLength), baseline, box.width() / 2);
                minWorldY = Math.min(minWorldY, placed.min().getY());
                maxWorldY = Math.max(maxWorldY, placed.max().getY());
                minWorldZ = Math.min(minWorldZ, placed.min().getZ());
                maxWorldZ = Math.max(maxWorldZ, placed.max().getZ());
                slotLen = Math.max(slotLen, box.length());
                for (TrainTemplate.Marker marker : car.markers()) {
                    if (marker.purpose() == TrainTemplate.Purpose.SIDE) {
                        if (marker.facing() == Direction.NORTH) northSidePorts++;
                        else if (marker.facing() == Direction.SOUTH) southSidePorts++;
                    }
                }
            }
            totalMaxLength += slotLen;
        }

        if (!foundAny) {
            return defaultAt(origin, enableDualTrack);
        }

        int preferredParallelSide = southSidePorts > northSidePorts ? 1 : -1;
        return build(origin, minWorldY, maxWorldY, minWorldZ, maxWorldZ, Math.max(16, totalMaxLength),
                enableDualTrack, preferredParallelSide);
    }

    /** Computes envelope from live assembled {@link CarInstance}s or {@link TrainView}. */
    public static TrainEnvelope fromCars(BlockPos origin, List<CarInstance> cars, boolean enableDualTrack) {
        return fromCars(origin, cars, enableDualTrack, null);
    }

    public static TrainEnvelope fromCars(BlockPos origin, List<CarInstance> cars, boolean enableDualTrack,
                                         @Nullable TrainBox occupied) {
        if (cars.isEmpty()) {
            return defaultAt(origin, enableDualTrack);
        }
        int minWorldY = Integer.MAX_VALUE;
        int maxWorldY = Integer.MIN_VALUE;
        int minWorldZ = Integer.MAX_VALUE;
        int maxWorldZ = Integer.MIN_VALUE;
        int maxWorldX = origin.getX() + 16;
        int northPorts = 0;
        int southPorts = 0;

        for (CarInstance car : cars) {
            TrainBox box = car.box();
            minWorldY = Math.min(minWorldY, box.min().getY());
            maxWorldY = Math.max(maxWorldY, box.max().getY());
            minWorldZ = Math.min(minWorldZ, box.min().getZ());
            maxWorldZ = Math.max(maxWorldZ, box.max().getZ());
            maxWorldX = Math.max(maxWorldX, box.max().getX() + 1);
            for (TrainTemplate.Marker marker : car.markers()) {
                if (marker.purpose() == TrainTemplate.Purpose.SIDE) {
                    if (marker.facing() == Direction.NORTH) northPorts++;
                    else if (marker.facing() == Direction.SOUTH) southPorts++;
                }
            }
        }
        // Keep the original X anchor and train length, but exclude empty selection padding on Y and Z.
        if (occupied != null) {
            minWorldY = occupied.min().getY();
            maxWorldY = occupied.max().getY();
            minWorldZ = occupied.min().getZ();
            maxWorldZ = occupied.max().getZ();
        }
        int side = southPorts > northPorts ? 1 : -1;
        return build(origin, minWorldY, maxWorldY, minWorldZ, maxWorldZ,
                maxWorldX - origin.getX(), enableDualTrack, side);
    }

    public static TrainEnvelope fromView(TrainView view, boolean enableDualTrack) {
        return fromCars(view.origin(), view.cars(), enableDualTrack);
    }

    /** A legacy train's pasted template is generally much smaller than its padded play area. */
    public static TrainEnvelope fromLegacyMap(MapVariablesState map, boolean enableDualTrack) {
        var offset = map.getResetPasteOffset();
        AABB train = map.getResetTemplateArea().move(offset.getX(), offset.getY(), offset.getZ());
        BlockPos min = BlockPos.containing(train.minX, train.minY, train.minZ);
        BlockPos max = BlockPos.containing(train.maxX, train.maxY, train.maxZ);
        AABB play = map.getPlayArea();
        if (play.contains(min.getCenter()) && play.contains(max.getCenter())
                && max.getZ() - min.getZ() < 160 && max.getY() - min.getY() < 128
                && max.getX() > min.getX() && max.getY() > min.getY() && max.getZ() > min.getZ()) {
            BlockPos origin = new BlockPos(min.getX(), min.getY() + 2, (min.getZ() + max.getZ()) / 2);
            return build(origin, min.getY(), max.getY(), min.getZ(), max.getZ(),
                    max.getX() - min.getX() + 1, enableDualTrack, 1);
        }
        return fromLegacyPlayArea(play, enableDualTrack);
    }

    /** Computes envelope from a legacy map's playArea AABB (Harpy Express / non-modular rounds). */
    public static TrainEnvelope fromLegacyPlayArea(AABB playArea, boolean enableDualTrack) {
        if (playArea == null || playArea.getXsize() <= 1 || playArea.getZsize() <= 1) {
            return defaultAt(new BlockPos(0, 66, 0), enableDualTrack);
        }
        int minX = (int) Math.floor(playArea.minX);
        int maxX = (int) Math.ceil(playArea.maxX) - 1;
        int minY = Math.max(-60, (int) Math.floor(playArea.minY));
        int maxY = Math.min(minY + 18, (int) Math.ceil(playArea.maxY) - 1);
        int rawMinZ = (int) Math.floor(playArea.minZ);
        int rawMaxZ = (int) Math.ceil(playArea.maxZ) - 1;
        int midZ = (rawMinZ + rawMaxZ) / 2;
        // Clamp generous arena padding to realistic coach width while respecting actual centerline.
        int halfW = Math.clamp((rawMaxZ - rawMinZ) / 2, 4, 9);
        BlockPos origin = new BlockPos(minX, minY + 2, midZ);
        return build(origin, minY, Math.max(minY + 6, maxY), midZ - halfW, midZ + halfW,
                Math.clamp(maxX - minX + 1, 16, 256), enableDualTrack, 1);
    }

    public static TrainEnvelope defaultAt(BlockPos origin, boolean enableDualTrack) {
        return build(origin, origin.getY() - 2, origin.getY() + 5,
                origin.getZ() - 4, origin.getZ() + 4, 80, enableDualTrack, 1);
    }

    private static TrainEnvelope build(
            BlockPos origin,
            int minWorldY,
            int maxWorldY,
            int minWorldZ,
            int maxWorldZ,
            int length,
            boolean enableDualTrack,
            int parallelSide
    ) {
        // Match Assembly.carAt for even widths on either side of Z=0.
        int centerZ = minWorldZ + (maxWorldZ - minWorldZ + 1) / 2;
        // Place rail top 1 block below the lowest wheel/hull block so rails never clip into the car body.
        int railY = minWorldY - 1;
        int minTrainRelZ = minWorldZ - centerZ;
        int maxTrainRelZ = maxWorldZ - centerZ;
        int trainWidth = Math.max(3, maxTrainRelZ - minTrainRelZ + 1);
        int trainHeight = maxWorldY - railY;

        int parallelRelZ = 0;
        int minCorridorRelZ = minTrainRelZ - LATERAL_MARGIN;
        int maxCorridorRelZ = maxTrainRelZ + LATERAL_MARGIN;

        if (enableDualTrack) {
            int dir = parallelSide >= 0 ? 1 : -1;
            int offset = dir * (trainWidth + DEFAULT_BRIDGE_GAP);
            // Never truncate the main train to make room for a siding. Leave space on both banks.
            if (minCorridorRelZ + offset >= -36 && maxCorridorRelZ + offset <= 36) {
                parallelRelZ = offset;
                minCorridorRelZ += Math.min(0, offset);
                maxCorridorRelZ += Math.max(0, offset);
            }
        }

        return new TrainEnvelope(
                origin,
                railY,
                centerZ,
                length,
                minTrainRelZ,
                maxTrainRelZ,
                trainHeight,
                parallelRelZ != 0,
                parallelRelZ,
                minCorridorRelZ,
                maxCorridorRelZ,
                trainHeight + VERTICAL_MARGIN
        );
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Origin", origin.asLong());
        tag.putInt("RailY", railY);
        tag.putInt("CenterZ", centerZ);
        tag.putInt("Length", trainLength);
        tag.putInt("MinTrainZ", minTrainRelZ);
        tag.putInt("MaxTrainZ", maxTrainRelZ);
        tag.putInt("TrainH", trainHeight);
        tag.putBoolean("Dual", dualTrack);
        tag.putInt("ParallelZ", parallelTrackRelZ);
        tag.putInt("MinCorrZ", minCorridorRelZ);
        tag.putInt("MaxCorrZ", maxCorridorRelZ);
        tag.putInt("ClearH", clearanceHeight);
        return tag;
    }

    public static TrainEnvelope load(CompoundTag tag) {
        return new TrainEnvelope(
                BlockPos.of(tag.getLong("Origin")),
                tag.getInt("RailY"),
                tag.getInt("CenterZ"),
                tag.getInt("Length"),
                tag.getInt("MinTrainZ"),
                tag.getInt("MaxTrainZ"),
                tag.getInt("TrainH"),
                tag.getBoolean("Dual"),
                tag.getInt("ParallelZ"),
                tag.getInt("MinCorrZ"),
                tag.getInt("MaxCorrZ"),
                tag.getInt("ClearH")
        );
    }
}
