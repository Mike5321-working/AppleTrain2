package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Public train data only. No plan draft, source locations, assignments, inventories or random seed. */
public record TrainView(UUID run, UUID vehicle, Journey.Mode mode, Journey.Phase phase,
                        BlockPos origin, List<CarInstance> cars, long tick, long units, int speed, long limit, long terminus,
                        String route, int segment, long lap, String station, long stationEnd,
                        @Nullable TrainBox platform, Set<BlockPos> openDoors, long sequence) {
    public TrainView {
        cars = List.copyOf(cars);
        openDoors = Set.copyOf(openDoors);
    }

    public boolean contains(BlockPos pos) {
        return cars.stream().anyMatch(car -> car.box().contains(pos));
    }

    public boolean nearby(Vec3 point, int margin) {
        if (cars.isEmpty()) return false;
        return point.x >= origin.getX() - margin && point.x <= cars.getLast().box().max().getX() + margin + 1
                && Math.abs(point.y - origin.getY()) < margin + 32 && Math.abs(point.z - origin.getZ()) < margin + 32;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Run", run);
        tag.putUUID("Vehicle", vehicle);
        tag.putString("Mode", mode.name());
        tag.putString("Phase", phase.name());
        tag.putLong("Origin", origin.asLong());
        tag.put("Cars", TrainTags.write(cars, CarInstance::summary));
        tag.putLong("Tick", tick);
        tag.putLong("Units", units);
        tag.putInt("Speed", speed);
        tag.putLong("Limit", limit);
        tag.putLong("Terminus", terminus);
        tag.putString("Route", route);
        tag.putInt("Segment", segment);
        tag.putLong("Lap", lap);
        tag.putString("Station", station);
        tag.putLong("StationEnd", stationEnd);
        if (platform != null) tag.put("Platform", platform.save());
        tag.putLongArray("Doors", openDoors.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putLong("Sequence", sequence);
        return tag;
    }

    public static TrainView load(CompoundTag tag) {
        return new TrainView(tag.getUUID("Run"), tag.getUUID("Vehicle"),
                Journey.Mode.valueOf(tag.getString("Mode")), Journey.Phase.valueOf(tag.getString("Phase")),
                BlockPos.of(tag.getLong("Origin")), TrainTags.read(tag, "Cars", CarInstance::load),
                tag.getLong("Tick"), tag.getLong("Units"), tag.getInt("Speed"), tag.getLong("Limit"), tag.getLong("Terminus"),
                tag.getString("Route"), tag.getInt("Segment"), tag.getLong("Lap"), tag.getString("Station"),
                tag.getLong("StationEnd"), tag.contains("Platform") ? TrainBox.load(tag.getCompound("Platform")) : null,
                java.util.Arrays.stream(tag.getLongArray("Doors")).mapToObj(BlockPos::of).collect(Collectors.toSet()),
                tag.getLong("Sequence"));
    }
}
