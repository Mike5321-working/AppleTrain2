package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Run-scoped integration boundary. Contains no dependencies on Create, physics or energy mods.
 * An external adapter reports its pose in route coordinates, never camera coordinates.
 */
public final class VehicleState {
    public record Pose(Vec3 routePosition, Vec3 velocity) {
        public Pose relativeTo(Pose main) {
            return new Pose(routePosition.subtract(main.routePosition), velocity.subtract(main.velocity));
        }

        public static Pose train(Journey travel) {
            return new Pose(new Vec3(-travel.distance(), 0, 0), new Vec3(-travel.speed() / 72.0, 0, 0));
        }
    }

    public enum Representation { MODEL, WORLD }
    public record Access(Representation representation, boolean targetable, boolean locked, boolean collisionReady) {
        public boolean mayBoard() { return representation == Representation.WORLD && locked && collisionReady; }
        public boolean ownsInventory() { return representation == Representation.WORLD; }
    }

    @FunctionalInterface
    public interface Traction {
        int permittedSpeed(UUID vehicle, int requestedKmh);
        Traction MANUAL = (vehicle, requested) -> requested;
    }

    public enum Change { DISCONNECT, RECONNECT, REMOVE, RESTORE, DOCK_FAILED, DOCK_OPEN, DOCK_CLOSED, LAP, ARRIVE, DEPART, TERMINUS }

    public record Address(UUID run, UUID vehicle, UUID car, BlockPos local) {
        public Address { local = local.immutable(); }
    }

    /** A docking controller supplies the error at the mating surfaces, in blocks and blocks/tick. */
    public record Alignment(Vec3 offset, Vec3 relativeVelocity, boolean facing, boolean clearance) {
        public boolean safe() {
            return facing && clearance && offset.lengthSqr() < 1e-6 && relativeVelocity.lengthSqr() < 1e-6;
        }
    }
    public record Event(Address address, String component, long sequence, Change change) {}
    // A device named "block" can be both disconnected and damaged at the same local position.
    private enum Category { DEVICE, PORT, DAMAGE, TRAVEL }
    private record Key(UUID car, BlockPos pos, String component, Category category) {
        static Key of(Address address, String component, Change change) {
            Category category = switch (change) {
                case DISCONNECT, RECONNECT -> Category.DEVICE;
                case DOCK_FAILED, DOCK_OPEN, DOCK_CLOSED -> Category.PORT;
                case REMOVE, RESTORE -> Category.DAMAGE;
                case LAP, ARRIVE, DEPART, TERMINUS -> Category.TRAVEL;
            };
            return new Key(address.car, address.local, component, category);
        }
    }

    private final UUID run;
    private final UUID vehicle;
    private final Map<UUID, CarInstance> cars = new LinkedHashMap<>();
    private final Map<Key, Event> latest = new LinkedHashMap<>();
    private long sequence;
    private Runnable onChange = () -> {};

    public VehicleState(UUID run, UUID vehicle, Collection<CarInstance> instances) {
        this.run = run;
        this.vehicle = vehicle;
        for (CarInstance car : instances) {
            if (cars.putIfAbsent(car.id(), car) != null) throw new IllegalArgumentException("重复车厢实例 " + car.id());
        }
    }

    // Events and damage addresses are car-local. A new approach changes only the world boxes.
    VehicleState shifted(BlockPos delta) {
        var moved = cars.values().stream().map(c -> new CarInstance(c.id(), c.number(), c.template(), c.version(),
                new TrainBox(c.box().min().offset(delta), c.box().max().offset(delta)),
                c.spawns(), c.rooms(), c.markers())).toList();
        var result = new VehicleState(run, vehicle, moved);
        result.latest.putAll(latest);
        result.sequence = sequence;
        return result;
    }

    void onChange(Runnable listener) { onChange = listener; }
    public UUID id() { return vehicle; }
    public UUID run() { return run; }
    public List<Event> changes() {
        return latest.values().stream().sorted(Comparator.comparingLong(Event::sequence)).toList();
    }
    public Event dock(Address port, String name, Alignment alignment, Access target) {
        return record(port, name, alignment.safe() && target.mayBoard() ? Change.DOCK_OPEN : Change.DOCK_FAILED);
    }
    public long sequence() { return sequence; }
    public Collection<CarInstance> cars() { return java.util.Collections.unmodifiableCollection(cars.values()); }

    public Address address(UUID car, BlockPos local) {
        CarInstance owner = cars.get(car);
        if (owner == null || !owner.box().contains(owner.box().world(local))) {
            throw new IllegalArgumentException("无效车厢或局部坐标 " + car + " " + local.toShortString());
        }
        return new Address(run, vehicle, car, local.immutable());
    }

    public Event record(Address address, String component, Change change) {
        Event event = new Event(address, component, sequence + 1, change);
        if (!apply(event)) throw new IllegalArgumentException("事件不属于本列车或接点无效 " + event);
        return event;
    }

    /** Reject foreign, duplicate, stale or unregistered device/port notifications. */
    public boolean apply(Event event) {
        Address a = event.address;
        CarInstance owner = cars.get(a.car);
        if (!run.equals(a.run) || !vehicle.equals(a.vehicle) || owner == null || event.sequence <= 0
                || event.component.isBlank() || event.component.length() > 128
                || !owner.box().contains(owner.box().world(a.local))) return false;
        switch (event.change) {
            case DISCONNECT, RECONNECT, DOCK_OPEN, DOCK_FAILED, DOCK_CLOSED -> {
                boolean device = event.change == Change.DISCONNECT || event.change == Change.RECONNECT;
                if (owner.markers().stream().noneMatch(m -> m.pos().equals(a.local) && m.name().equals(event.component)
                        && (device ? m.purpose() == TrainTemplate.Purpose.DEVICE
                        : m.purpose() == TrainTemplate.Purpose.SIDE || m.purpose() == TrainTemplate.Purpose.ROOF))) return false;
            }
            default -> { }
        }
        Key key = Key.of(a, event.component, event.change);
        Event old = latest.get(key);
        if (old != null && event.sequence <= old.sequence) return false;
        latest.put(key, event);
        sequence = Math.max(sequence, event.sequence);
        onChange.run();
        return true;
    }

    public boolean has(Address address, String component, Change change) {
        Event event = latest.get(Key.of(address, component, change));
        return event != null && event.address.equals(address) && event.change == change;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Vehicle", vehicle);
        tag.putUUID("Run", run);
        tag.put("Cars", TrainTags.write(cars.values(), CarInstance::save));
        tag.put("Events", TrainTags.write(latest.values(), event -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Car", event.address.car);
            entry.putLong("Local", event.address.local.asLong());
            entry.putString("Component", event.component);
            entry.putLong("Sequence", event.sequence);
            entry.putString("Change", event.change.name());
            return entry;
        }));
        return tag;
    }

    public static VehicleState load(CompoundTag tag) {
        VehicleState result = new VehicleState(tag.getUUID("Run"), tag.getUUID("Vehicle"),
                TrainTags.read(tag, "Cars", CarInstance::load));
        for (CompoundTag entry : TrainTags.read(tag, "Events", t -> t)) {
            Address a = result.address(entry.getUUID("Car"), BlockPos.of(entry.getLong("Local")));
            if (!result.apply(new Event(a, entry.getString("Component"), entry.getLong("Sequence"),
                    Change.valueOf(entry.getString("Change"))))) throw new IllegalArgumentException("无效载具事件");
        }
        return result;
    }
}
