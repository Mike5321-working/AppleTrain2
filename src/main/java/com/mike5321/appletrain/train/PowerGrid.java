package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static com.mike5321.appletrain.train.PowerDispatch.*;

/** Per vehicle, per trip. No mutable power data lives on a template or a shared plan. */
final class PowerGrid {
    record Node(CarInstance car, TrainTemplate.Marker marker, Type type) {
        BlockPos pos() { return car.position(marker); }
        VehicleState.Address address(VehicleState vehicle) { return vehicle.address(car.id(), marker.pos()); }
    }

    final VehicleState vehicle;
    final List<Node> nodes;
    final int capacity;
    final Set<Integer> faults = new HashSet<>();
    final Set<Integer> missing = new HashSet<>();
    List<Device> devices = List.of();
    int[] allocation;
    Result result;
    long revision = 1;
    int requested;
    int stored;
    boolean discharge;
    boolean passengers;
    boolean outage;
    long moved;
    String hoist = "";

    private static Type type(TrainTemplate.Marker marker, boolean last) {
        if (marker.purpose() != TrainTemplate.Purpose.DEVICE) return null;
        String name = marker.name();
        if (name.startsWith("tail_")) {
            if (!last) return null;
            name = name.substring(5);
        }
        return switch (name.split("_", 2)[0]) {
            case "generator" -> Type.GENERATOR;
            case "alternator" -> Type.ALTERNATOR;
            case "battery" -> Type.BATTERY;
            case "drive" -> Type.DRIVE;
            case "lamp" -> Type.LAMP;
            case "camera" -> Type.CAMERA;
            case "medical" -> Type.MEDICAL;
            case "heat" -> Type.HEAT;
            case "crane" -> Type.CRANE;
            default -> null;
        };
    }

    PowerGrid(VehicleState vehicle, int requested) {
        this.vehicle = vehicle;
        this.requested = requested;
        List<Node> all = new ArrayList<>();
        Set<BlockPos> locations = new HashSet<>();
        for (CarInstance car : vehicle.cars()) {
            for (var m : car.markers()) {
                Type t = type(m, car.number() == vehicle.cars().size());
                if (t == null) continue;
                if (!locations.add(car.position(m))) throw new IllegalArgumentException("重复设备 @" + car.position(m).toShortString());
                if (all.size() >= MAX_DEVICES) throw new IllegalArgumentException("每列最多 " + MAX_DEVICES + " 台设备");
                all.add(new Node(car, m, t));
            }
        }
        all.sort(Comparator.comparing(Node::type).thenComparingInt(n -> n.car.number()).thenComparing(n -> n.marker.name()));
        nodes = List.copyOf(all);
        capacity = (int) all.stream().filter(n -> n.type == Type.BATTERY).count() * 2400;
        allocation = new int[nodes.size()];
        refresh(false, missing::contains);
        int[] start = preset(devices, "travel");
        allocation = solve(devices, start, 0, false).shortage() == 0 ? start : new int[nodes.size()];
        calculate();
    }

    boolean fitted() {
        return nodes.stream().anyMatch(n -> n.type.source()) && nodes.stream().anyMatch(n -> n.type == Type.DRIVE);
    }

    int index(int car, String name) {
        for (int i = 0; i < nodes.size(); i++) {
            Node n = nodes.get(i);
            if (car == n.car.number() && name.equals(n.marker.name())) return i;
        }
        throw new IllegalArgumentException("找不到设备 #" + car + " " + name);
    }

    void refresh(boolean blackout, Predicate<Integer> gone) {
        List<Device> list = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            Node n = nodes.get(i);
            Condition state = Condition.OK;
            if (gone.test(i)) {
                state = Condition.GONE;
                allocation[i] = 0;
                missing.add(i);
            } else {
                missing.remove(i);
                if (faults.contains(i)) state = Condition.DAMAGED;
                else if (vehicle.has(n.address(vehicle), n.marker.name(), VehicleState.Change.DISCONNECT)) state = Condition.CUT;
                else if (n.type == Type.LAMP && (outage || blackout)) state = Condition.BLACKOUT;
            }
            list.add(new Device(n.car.number(), n.marker.name(), n.type, state));
        }
        if (!list.equals(devices)) {
            devices = List.copyOf(list);
            revision++;
        }
        calculate();
    }

    void calculate() { result = solve(devices, allocation, stored, discharge); }

    void tickBattery() {
        if (capacity == 0) return;
        int charge = 0, requestedByOnlineDevices = 0;
        for (int i = 0; i < devices.size(); i++) {
            var device = devices.get(i);
            if (!device.available()) continue;
            if (device.type() == Type.BATTERY) charge += 10;
            requestedByOnlineDevices += allocation[i];
        }
        int surplus = result.generation() - result.used();
        // A stalled indivisible load is not spare generation. Feeding its unused share back to
        // the same battery would restart the motor for a few ticks, then stall it again.
        if (surplus > 0 && discharge && requestedByOnlineDevices > result.generation()) return;
        stored = Math.clamp(stored + Math.min(charge, surplus), 0, capacity);
    }

    void check(long expected) {
        if (expected != revision) throw new IllegalStateException("调度冲突，当前 v" + revision + "。已重新加载，请核对后重试");
    }

    void submit(long expected, int[] values) {
        check(expected);
        Result proposal = solve(devices, values, stored, discharge);
        if (proposal.shortage() > 0) throw new IllegalArgumentException("超出供给 " + proposal.shortage() + " 点，保留原分配");
        allocation = values.clone();
        result = proposal;
        revision++;
    }

    void configure(int index, String action) {
        Node n = nodes.get(index);
        switch (action) {
            case "cut", "connect" -> vehicle.record(n.address(vehicle), n.marker.name(),
                    action.equals("cut") ? VehicleState.Change.DISCONNECT : VehicleState.Change.RECONNECT);
            case "fail" -> faults.add(index);
            case "fix" -> faults.remove(index);
            default -> throw new IllegalArgumentException("未知设备操作");
        }
        refresh(false, missing::contains);
    }

    int approach(int current, int permission) {
        int target = Math.min(requested, Math.min(result.speed(), Math.max(0, permission)));
        return current + Math.clamp(target - current, -2, 2);
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putLong("Revision", revision);
        t.putInt("Requested", requested);
        t.putIntArray("Allocation", allocation);
        t.putIntArray("Faults", faults.stream().mapToInt(i -> i).toArray());
        t.putIntArray("Missing", missing.stream().mapToInt(i -> i).toArray());
        t.putBoolean("Passengers", passengers);
        t.putInt("Stored", stored);
        t.putBoolean("Reserve", discharge);
        t.putBoolean("Outage", outage);
        t.putLong("Moved", moved);
        return t;
    }

    static PowerGrid load(VehicleState vehicle, CompoundTag t) {
        PowerGrid grid = new PowerGrid(vehicle, Math.clamp(t.getInt("Requested"), 0, Journey.MAX_SPEED));
        grid.allocation = t.getIntArray("Allocation");
        if (grid.allocation.length != grid.nodes.size()) throw new IllegalArgumentException("能源清单与编组不匹配");
        for (int i : t.getIntArray("Faults")) grid.faults.add(i);
        for (int i : t.getIntArray("Missing")) grid.missing.add(i);
        grid.stored = Math.clamp(t.getInt("Stored"), 0, grid.capacity);
        grid.discharge = t.getBoolean("Reserve");
        grid.passengers = t.getBoolean("Passengers");
        grid.outage = t.getBoolean("Outage");
        grid.moved = t.getLong("Moved");
        grid.refresh(false, grid.missing::contains);
        grid.revision = t.getLong("Revision");
        return grid;
    }
}
