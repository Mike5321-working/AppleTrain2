package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The sole owner of the live copy. Never consult the mutable catalogue to update or remove a run. */
public final class TrainRun {
    public enum Station { NONE, BUILDING, WAITING, OPEN, BLOCKED, LEAVING }

    final UUID id;
    final Journey.Mode mode;
    final @Nullable UUID game;
    final TrainPlan plan;
    final long seed;
    final List<CarInstance> cars;
    Itinerary route;
    final Map<String, TemplateSnapshot> scenes;
    final VehicleState vehicle;
    final Journey journey;
    @Nullable SideRun side;
    @Nullable AirRun air;
    @Nullable PowerGrid grid;
    @Nullable CreateDrive drive;
    // An uncommitted installation is scoped to this live trip. Never persist a claim on an empty site.
    @Nullable CreateDrive.Installation pendingDrive;
    DamageBook damage = new DamageBook();
    final Set<UUID> players = new LinkedHashSet<>();
    final Map<UUID, GameType> spectators = new LinkedHashMap<>();
    final Set<UUID> offline = new LinkedHashSet<>();
    // A save can happen while the passenger is still online. Only the next server treats
    // these UUIDs as disconnected, so saving never locks the doors on the live server.
    final Set<UUID> savedOccupants = new LinkedHashSet<>();
    final Map<UUID, String> keys = new LinkedHashMap<>();
    final Set<BlockPos> doors = new LinkedHashSet<>();
    final Set<UUID> platformReady = new LinkedHashSet<>();
    final Set<BlockPos> pendingBreaks = new LinkedHashSet<>();
    // The envelope is fixed at dispatch. Damage and partial recycling must never move the rail datum.
    @Nullable TrainBox sceneryBounds;
    BlockJournal body = new BlockJournal();
    BlockJournal platform = new BlockJournal();
    Station station = Station.NONE;
    String stationId = "";
    long stationEnd = -1;
    @Nullable TrainBox stationBox;
    int resumeSpeed;
    int cruiseSpeed = 72;
    boolean ended;
    String problem = "";

    TrainRun(Journey.Mode mode, TrainPlan plan, long seed, List<CarInstance> cars,
             Itinerary route, Map<String, TemplateSnapshot> scenes) {
        this(UUID.randomUUID(), mode, mode == Journey.Mode.GAME ? UUID.randomUUID() : null, plan,
                seed, new Journey(), null, cars, route, scenes);
    }

    private TrainRun(UUID id, Journey.Mode mode, UUID game, TrainPlan plan, long seed, Journey journey,
                     VehicleState vehicle, List<CarInstance> cars, Itinerary route, Map<String, TemplateSnapshot> scenes) {
        this.id = id;
        this.mode = mode;
        this.game = game;
        this.plan = plan;
        this.seed = seed;
        this.journey = journey;
        this.cars = List.copyOf(cars);
        this.vehicle = vehicle != null ? vehicle : new VehicleState(id, UUID.randomUUID(), cars);
        this.route = route;
        this.scenes = Map.copyOf(scenes);
    }

    public UUID id() { return id; }
    public Journey.Mode mode() { return mode; }
    public @Nullable UUID game() { return game; }
    public VehicleState vehicle() { return vehicle; }
    public Itinerary route() { return route; }
    public boolean ended() { return ended; }
    public double distance() { return journey.distance(); }
    public int speed() { return journey.speed(); }
    public Journey.Phase phase() { return journey.phase(); }
    public VehicleState.Pose pose() { return VehicleState.Pose.train(journey); }
    public String stationId() { return stationId; }
    public boolean mayExitAt(BlockPos lowerDoor) {
        return journey.accessible() && (station == Station.OPEN && doors.contains(lowerDoor)
                || side != null && side.open() && side.isPort(lowerDoor));
    }
    public Station station() { return station; }
    public boolean observer(UUID player) { return spectators.containsKey(player); }
    public boolean participant(UUID player) { return players.contains(player) || spectators.containsKey(player); }
    public List<CarInstance> cars() { return cars; }
    public @Nullable TrainBox sceneryBounds() { return sceneryBounds; }
    public void forEachBodyBlock(java.util.function.Consumer<BlockPos> action) { body.forEach(action); }

    public @Nullable CarInstance carAt(BlockPos pos) {
        for (CarInstance car : cars) if (car.box().contains(pos)) return car;
        return null;
    }

    public boolean contains(BlockPos pos) {
        return carAt(pos) != null || stationBox != null && stationBox.contains(pos) || side != null && side.contains(pos)
                || air != null && air.contains(pos);
    }

    /** Include the top of a normal jump above the roof when reserving support for a passenger. */
    boolean intersects(AABB area) {
        for (CarInstance car : cars) if (car.box().bounds().inflate(0, 2, 0).intersects(area)) return true;
        return stationBox != null && stationBox.bounds().inflate(0, 2, 0).intersects(area) || side != null && side.overlaps(area)
                || air != null && air.overlaps(area);
    }

    /** A player may break a copy. A later replacement at the same coordinate belongs to the builder. */
    void releaseBlock(BlockPos pos) {
        CarInstance car = carAt(pos);
        if (car == null || !body.release(pos)) return;
        vehicle.record(vehicle.address(car.id(), car.box().local(pos)), "block", VehicleState.Change.REMOVE);
    }

    int length() { return cars.getLast().box().max().getX() + 1 - plan.origin().getX(); }

    long limit() {
        Itinerary.Occurrence station = route.nextStation(journey.units());
        return station != null ? station.stop() : route.terminus();
    }

    public TrainView view(ServerLevel level) {
        long distance = journey.units() / 72;
        long lap = route.lap(distance);
        int segment = route.segmentAt(distance);
        boolean real = platform.size() > 0;
        Set<BlockPos> gates = new LinkedHashSet<>();
        if (station == Station.OPEN) gates.addAll(doors);
        if (side != null && side.open()) {
            gates.add(side.main.position());
            gates.add(side.guest.position());
        }
        return new TrainView(id, vehicle.id(), mode, journey.phase(), plan.origin(), cars, level.getGameTime(),
                journey.units(), journey.speed(), limit(), route.terminus(), route.name(), segment, lap, stationId, stationEnd,
                real ? stationBox : null, gates, vehicle.sequence());
    }

    VehicleState.Event event(VehicleState.Change change) {
        CarInstance head = cars.getFirst();
        return vehicle.record(vehicle.address(head.id(), BlockPos.ZERO), "route." + change.name(), change);
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Mode", mode.name());
        if (game != null) tag.putUUID("Game", game);
        tag.put("Plan", plan.save());
        tag.putLong("Seed", seed);
        tag.put("Journey", journey.save());
        tag.put("Combat", damage.save());
        tag.put("Vehicle", vehicle.save());
        if (grid != null) tag.put("Power", grid.save());
        if (drive != null) tag.putLong("Drive", drive.start.asLong());
        if (side != null) tag.put("Side", side.save());
        if (air != null) tag.put("Air", air.save());
        tag.put("Route", route.save());
        tag.put("Scenery", TrainTags.write(scenes.values(), TemplateSnapshot::save));
        tag.put("Body", body.save());
        if (sceneryBounds != null) tag.put("SceneryBounds", sceneryBounds.save());
        tag.put("Platform", platform.save());
        tag.putString("Station", station.name());
        tag.putString("StationId", stationId);
        tag.putLong("StationEnd", stationEnd);
        tag.putInt("Resume", resumeSpeed);
        tag.putInt("Cruise", cruiseSpeed);
        tag.putLongArray("Doors", doors.stream().mapToLong(BlockPos::asLong).toArray());
        if (stationBox != null) tag.put("StationBox", stationBox.save());
        tag.putBoolean("Ended", ended);
        tag.putString("Problem", problem);
        tag.put("Players", TrainTags.write(players, NbtUtils::createUUID));
        tag.put("Spectators", TrainTags.modes(spectators));
        Set<UUID> onDisk = new LinkedHashSet<>(offline);
        onDisk.addAll(savedOccupants);
        tag.put("Offline", TrainTags.write(onDisk, NbtUtils::createUUID));
        CompoundTag assignments = new CompoundTag();
        keys.forEach((user, room) -> assignments.putString(user.toString(), room));
        tag.put("Keys", assignments);
        return tag;
    }

    static TrainRun load(CompoundTag tag) {
        Map<String, TemplateSnapshot> scenes = new LinkedHashMap<>();
        for (CompoundTag entry : TrainTags.read(tag, "Scenery", t -> t)) {
            TrainTemplate template = TrainTemplate.load(entry.getCompound("Template"));
            if (!template.isCar() && template.scenery().station()) {
                scenes.put(template.name(), TemplateSnapshot.load(entry));
            }
        }
        var route = Itinerary.load(tag.getCompound("Route"));
        // Preserve the exact odometer, stop lines and visited zones of an interrupted trip.
        var segments = route.segments().stream().map(segment -> new Itinerary.Segment(
                segment.layers().stream().filter(scenes::containsKey).toList(),
                segment.start(), segment.end(), segment.stop())).toList();
        route = segments.isEmpty() ? RoutePlan.AUTOMATIC.resolve(Map.of(), tag.getLong("Seed"))
                : new Itinerary(route.name(), route.mode(), segments, route.zones(), route.visits());
        VehicleState vehicle = VehicleState.load(tag.getCompound("Vehicle"));
        TrainRun result = new TrainRun(tag.getUUID("Id"), Journey.Mode.valueOf(tag.getString("Mode")),
                tag.hasUUID("Game") ? tag.getUUID("Game") : null, TrainPlan.load(tag.getCompound("Plan")),
                tag.getLong("Seed"), Journey.load(tag.getCompound("Journey")), vehicle, new ArrayList<>(vehicle.cars()),
                route, scenes);
        if (tag.contains("Power")) result.grid = PowerGrid.load(vehicle, tag.getCompound("Power"));
        if (result.grid != null && tag.contains("Drive")) {
            var pos = BlockPos.of(tag.getLong("Drive"));
            if (result.cars.getLast().box().contains(pos) && result.cars.getLast().box().contains(pos.east(2))) {
                result.drive = new CreateDrive(pos);
            }
        }
        result.damage = DamageBook.load(tag.getCompound("Combat"));
        result.body = BlockJournal.load(tag.getCompound("Body"));
        if (tag.contains("SceneryBounds")) result.sceneryBounds = TrainBox.load(tag.getCompound("SceneryBounds"));
        if (tag.contains("Side")) {
            result.side = SideRun.load(tag.getCompound("Side"));
            if (!result.side.vehicle.run().equals(result.id)) throw new IllegalArgumentException("副车不属于此行程");
        }
        if (tag.contains("Air")) result.air = AirRun.load(result, tag.getCompound("Air"));
        result.platform = BlockJournal.load(tag.getCompound("Platform"));
        result.station = Station.valueOf(tag.getString("Station"));
        result.stationId = tag.getString("StationId");
        result.stationEnd = tag.getLong("StationEnd");
        result.resumeSpeed = tag.getInt("Resume");
        if (tag.contains("Cruise")) result.cruiseSpeed = Math.clamp(tag.getInt("Cruise"), 1, Journey.MAX_SPEED);
        else if (result.speed() > 0) result.cruiseSpeed = result.speed();
        if (tag.contains("StationBox")) result.stationBox = TrainBox.load(tag.getCompound("StationBox"));
        for (long door : tag.getLongArray("Doors")) result.doors.add(BlockPos.of(door));
        result.ended = tag.getBoolean("Ended");
        result.problem = tag.getString("Problem");
        for (Tag player : tag.getList("Players", Tag.TAG_INT_ARRAY)) result.players.add(NbtUtils.loadUUID(player));
        TrainTags.readModes(tag.getCompound("Spectators"), result.spectators);
        for (Tag player : tag.getList("Offline", Tag.TAG_INT_ARRAY)) result.offline.add(NbtUtils.loadUUID(player));
        CompoundTag keys = tag.getCompound("Keys");
        for (String user : keys.getAllKeys()) result.keys.put(UUID.fromString(user), keys.getString(user));
        return result;
    }
}
