package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** The same manifest, hull and address space survive manoeuvres, docking attempts and restarts. */
final class AirRun {
    enum Phase { PREPARING, FLYING, HOLD, OPEN, EVACUATING, AWAY }
    enum Target {
        MATCH(0, 0), PASS(-16, 3), TRAIL(18, 4), CLIMB(0, 10), EXIT(28, 8);
        final int x, y;
        Target(int x, int y) { this.x = x; this.y = y; }
    }

    final BlockPos roof, berth;
    final TrainBox lane, bridge;
    final VehicleState vehicle;
    final CarInstance gondola;
    final Set<UUID> aboard = new HashSet<>();
    BlockJournal deck = new BlockJournal();
    final BlockJournal windows = new BlockJournal();
    Phase phase = Phase.PREPARING;
    Target target = Target.MATCH;
    UUID ship;
    BlockPos plot;
    FlightFrame frame;
    boolean delivered, departing;
    String warning = "";

    // Handles are reacquired by UUID, never serialized. No external registry entry in the train save.
    Object body, lock;
    int stable, elapsed;
    long lastWarning;

    AirRun(TrainRun run, BlockPos roof) {
        this(roof, new VehicleState(run.id, UUID.randomUUID(), List.of(new CarInstance(UUID.randomUUID(), 1,
                "aerostat", 1, AirHull.bounds(BlockPos.ZERO), List.of(), List.of(),
                List.of(new TrainTemplate.Marker("hatch", TrainTemplate.Purpose.SIDE, AirHull.HATCH.subtract(AirHull.MIN),
                        net.minecraft.core.Direction.NORTH, 1, 2, 2))))));
    }

    private AirRun(BlockPos roof, VehicleState vehicle) {
        this.roof = roof;
        berth = roof.south(6);
        bridge = new TrainBox(roof.offset(-1, 0, 1), roof.offset(1, 3, 2));
        lane = new TrainBox(berth.offset(-23, -1, -3), berth.offset(35, 23, 3));
        this.vehicle = vehicle;
        this.gondola = vehicle.cars().iterator().next();
        frame = FlightFrame.world(point(Target.EXIT), new Quaterniond(), Vec3.ZERO);
    }

    Vec3 point(Target p) { return Vec3.atCenterOf(berth.offset(p.x, p.y, 0)); }
    Vec3 destination() { return point(target); }
    boolean open() { return phase == Phase.OPEN || phase == Phase.EVACUATING; }
    boolean present() { return phase != Phase.AWAY && ship != null; }

    boolean contains(BlockPos pos) {
        return phase != Phase.AWAY && (bridge.contains(pos) || roof.equals(pos)
                || plot != null && AirHull.bounds(plot).contains(pos));
    }

    AABB bounds() {
        Vec3 origin = frame.keel();
        return new AABB(-6.5, -.5, -3.5, 6.5, 14.5, 3.5).move(origin);
    }

    boolean overlaps(AABB area) {
        return present() && (bounds().intersects(area) || bridge.bounds().intersects(area)
                || plot != null && AirHull.bounds(plot).bounds().inflate(0, 2, 0).intersects(area));
    }

    void indexWindows(net.minecraft.server.level.ServerLevel level) {
        AirHull.build().forEach((pos, state) -> {
            if (state.is(net.minecraft.world.level.block.Blocks.GLASS)) windows.window(level, plot.offset(pos));
        });
    }

    void state(Phase next) {
        phase = next;
        elapsed = 0;
        warning = "";
    }

    String status() {
        if (phase == Phase.AWAY) return "空邮 AWAY · 已离场 · " + (delivered ? "货物已交接" : "未取货") + " · " + ship;
        Vec3 offset = frame.keel().subtract(point(Target.MATCH));
        return String.format(Locale.ROOT, "空邮 %s %s · 相对世界 Δ(%.3f, %.3f, %.3f) · %.3f m/s · 锁定 %d · 货物%s · %s %s",
                phase, target, offset.x, offset.y, offset.z, frame.velocity().length() * 20, stable,
                delivered ? "已交接" : "待取", ship == null ? "" : ship, warning);
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putLong("Roof", roof.asLong());
        t.put("Vehicle", vehicle.save());
        t.put("Deck", deck.save());
        t.putString("Phase", phase.name());
        t.putString("Target", target.name());
        if (ship != null) t.putUUID("Ship", ship);
        if (plot != null) t.putLong("Plot", plot.asLong());
        t.putBoolean("Delivered", delivered);
        t.putBoolean("Departing", departing);
        t.putDouble("X", frame.keel().x);
        t.putDouble("Y", frame.keel().y);
        t.putDouble("Z", frame.keel().z);
        return t;
    }

    static AirRun load(TrainRun run, CompoundTag t) {
        var a = new AirRun(BlockPos.of(t.getLong("Roof")), VehicleState.load(t.getCompound("Vehicle")));
        if (!a.vehicle.run().equals(run.id) || run.carAt(a.roof) == null) throw new IllegalArgumentException("空邮行程或接点不符");
        a.deck = BlockJournal.load(t.getCompound("Deck"));
        a.phase = Phase.valueOf(t.getString("Phase"));
        a.target = Target.valueOf(t.getString("Target"));
        if (t.hasUUID("Ship")) a.ship = t.getUUID("Ship");
        if (t.contains("Plot")) a.plot = BlockPos.of(t.getLong("Plot"));
        a.delivered = t.getBoolean("Delivered");
        a.departing = t.getBoolean("Departing");
        a.frame = FlightFrame.world(new Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z")), new Quaterniond(), Vec3.ZERO);
        return a;
    }
}
