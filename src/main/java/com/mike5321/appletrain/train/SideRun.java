package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Absolute route coordinates are stored in 1/72 m. The boxes are poses at zero door error. */
final class SideRun {
    enum Phase { APPROACH, MATCHED, BUILDING, WAITING, OPEN, EVACUATING, REMOVING, DEPARTING, AWAY, BLOCKED }
    static final int GAP = 3;
    static final int START = 50 * 72;
    static final int DELTA = 30;

    record Port(int number, String name, BlockPos position, Direction facing) {
        static TrainTemplate.Marker find(List<TrainTemplate.Marker> markers, String name) {
            TrainTemplate.Marker point = markers.stream().filter(m -> name.equals(m.name()) && m.purpose() == TrainTemplate.Purpose.SIDE)
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("没有侧门接点 " + name));
            if (point.width() != 1 || point.height() != 2 || point.clearance() < GAP) {
                throw new IllegalArgumentException("侧门须为 1×2，外部净空至少 " + GAP + " 格");
            }
            return point;
        }

        static Port of(List<CarInstance> cars, int number, String name) {
            if (number < 1 || number > cars.size()) throw new IllegalArgumentException("没有车厢 #" + number);
            CarInstance car = cars.get(number - 1);
            TrainTemplate.Marker point = find(car.markers(), name);
            BlockPos pos = car.position(point);
            if (car.box().contains(pos.relative(point.facing()))) throw new IllegalArgumentException("侧门标记必须位于外墙 " + name);
            return new Port(number, name, pos, point.facing());
        }

        VehicleState.Address address(VehicleState vehicle) {
            CarInstance car = vehicle.cars().stream().filter(c -> c.number() == number).findFirst().orElseThrow();
            return vehicle.address(car.id(), car.box().local(position));
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("Number", number);
            tag.putString("Name", name);
            tag.putLong("Pos", position.asLong());
            tag.putString("Facing", facing.name());
            return tag;
        }

        static Port load(CompoundTag tag) {
            return new Port(tag.getInt("Number"), tag.getString("Name"), BlockPos.of(tag.getLong("Pos")),
                    Direction.valueOf(tag.getString("Facing")));
        }
    }

    final String name;
    final VehicleState vehicle;
    PowerGrid grid;
    final List<CarInstance> cars;
    final List<TemplateSnapshot> copies;
    final Port main, guest;
    final TrainBox bridge;
    final TrainBox envelope;
    final Set<UUID> ready = new HashSet<>();
    final Set<UUID> returning = new HashSet<>();
    final Set<UUID> aboard = new HashSet<>();
    final BlockJournal body;
    final BlockJournal deck;
    final UUID crew;
    Phase phase = Phase.APPROACH;
    String warning = "";
    int offset = START;
    int error;
    int speed;
    long units;
    long generation;
    long visual = 1;
    int elapsed;
    int walking;
    int crewSlot;
    Vec3 crewAt = Vec3.ZERO;
    float health = 20;
    boolean committed;
    boolean dockRequested;
    boolean randomPair;

    SideRun(String name, UUID run, List<CarInstance> cars, List<TemplateSnapshot> snapshots, Port main, Port guest, int error) {
        this(name, new VehicleState(run, UUID.randomUUID(), cars), snapshots, main, guest,
                UUID.randomUUID(), new BlockJournal(), new BlockJournal());
        if (Math.abs((long) error) > 8) throw new IllegalArgumentException("试验门位偏差最多 8 格");
        this.error = error * 72;
        crewSlot = guest.number - 1;
        crewAt = Vec3.atBottomCenterOf(copies.get(crewSlot).template.spawns().stream().findFirst()
                .orElseThrow(() -> new IllegalArgumentException("副车接驳厢需要 NPC 出生点")).feet());
    }

    private SideRun(String name, VehicleState vehicle, List<TemplateSnapshot> copies, Port main, Port guest,
                    UUID crew, BlockJournal body, BlockJournal deck) {
        this.name = name;
        this.vehicle = vehicle;
        this.cars = List.copyOf(vehicle.cars());
        this.copies = List.copyOf(copies);
        this.main = main;
        this.guest = guest;
        this.crew = crew;
        this.body = body;
        this.deck = deck;
        if (!main.position.relative(main.facing, GAP + 1).equals(guest.position)
                || main.facing.getOpposite() != guest.facing || cars.size() != copies.size()) {
            throw new IllegalArgumentException("侧门方向或高度不匹配");
        }
        bridge = new TrainBox(main.position.relative(main.facing).below().west(), guest.position.relative(guest.facing).above(2).east());
        AABB union = cars.getFirst().box().bounds();
        for (CarInstance car : cars) union = union.minmax(car.box().bounds());
        envelope = new TrainBox(BlockPos.containing(union.minX, union.minY, union.minZ),
                BlockPos.containing(union.maxX - 1, union.maxY - 1, union.maxZ - 1));
    }

    static SideRun paired(String name, VehicleState vehicle, List<TemplateSnapshot> copies, Port main, Port guest,
                          SideRun previous) {
        BlockPos target = main.position.relative(main.facing, GAP + 1);
        VehicleState shifted = vehicle.shifted(target.subtract(guest.position));
        Port moved = new Port(guest.number, guest.name, target, guest.facing);
        SideRun result = new SideRun(name, shifted, copies, main, moved,
                previous == null ? UUID.randomUUID() : previous.crew, new BlockJournal(), new BlockJournal());
        result.dockRequested = true;
        result.randomPair = true;
        if (previous == null) {
            result.crewSlot = guest.number - 1;
            result.crewAt = Vec3.atBottomCenterOf(copies.get(result.crewSlot).template.spawns().getFirst().feet());
        } else {
            result.crewSlot = previous.crewSlot;
            result.crewAt = previous.crewAt;
            result.walking = previous.walking;
            result.health = previous.health;
            result.generation = previous.generation + 1;
            result.visual = previous.visual + 1;
            if (previous.grid != null) result.grid = PowerGrid.load(shifted, previous.grid.save());
        }
        return result;
    }

    /** Calculate the guest's origin from the actual drawn prefix, baseline and outward normal. */
    static TrainPlan layout(TrainData data, TrainPlan guest, long seed, Port master, int number, String name) {
        List<String> chosen = guest.draw(seed);
        if (number < 1 || number > chosen.size()) throw new IllegalArgumentException("无副车位置 #" + number);
        int prefix = 0;
        long volume = 0;
        List<TrainPlan.Slot> fixed = new ArrayList<>();
        for (String id : chosen) {
            TrainTemplate t = data.template(id, true);
            if (fixed.size() < number - 1) prefix += t.box().length();
            volume += t.box().volume();
            if (volume > 32768 || chosen.size() > 8) throw new IllegalArgumentException("副车最多 8 节、32768 格");
            fixed.add(new TrainPlan.Slot(List.of(id)));
        }
        TrainTemplate t = data.template(chosen.get(number - 1), true);
        var port = Port.find(t.markers(), name);
        if (port.facing() != master.facing.getOpposite() || t.anchor() == null) {
            throw new IllegalArgumentException("两端须相向，副车接驳厢须标记地板基准");
        }
        BlockPos dest = master.position.relative(master.facing, GAP + 1);
        BlockPos origin = dest.offset(-prefix - port.pos().getX(), t.anchor().getY() - port.pos().getY(),
                t.box().width() / 2 - port.pos().getZ());
        return new TrainPlan(guest.name(), guest.revision(), origin, fixed, "");
    }

    boolean model() { return phase == Phase.APPROACH || phase == Phase.MATCHED || phase == Phase.DEPARTING; }
    boolean physical() { return !model() && phase != Phase.AWAY; }
    boolean open() { return phase == Phase.OPEN || phase == Phase.EVACUATING; }
    boolean contains(BlockPos pos) { return physical() && (envelope.contains(pos) || bridge.contains(pos)); }
    boolean overlaps(AABB box) {
        return physical() && (envelope.bounds().inflate(0, 2, 0).intersects(box) || bridge.bounds().inflate(0, 1, 0).intersects(box));
    }
    boolean isPort(BlockPos pos) { return main.position.equals(pos) || guest.position.equals(pos); }
    boolean aligned() { return offset == 0 && phase == Phase.MATCHED; }
    Vec3 crewPosition() {
        return Vec3.atLowerCornerOf(cars.get(crewSlot).box().min()).add(crewAt).add(offset / 72.0, 0, 0);
    }
    void state(Phase value) {
        phase = value;
        elapsed = 0;
        warning = "";
        generation++;
        ready.clear();
    }
    void approach() {
        if (phase != Phase.AWAY) throw new IllegalStateException("副车尚未离场");
        offset = START;
        error = 0;
        dockRequested = false;
        state(Phase.APPROACH);
    }

    /** Offset is main mileage minus guest mileage plus the fixed length of the two door prefixes. */
    void advance(TrainRun run) {
        elapsed++;
        int before = offset;
        if (phase == Phase.APPROACH) {
            int delta = offset - error;
            int step = Math.min(DELTA, Math.max(1, (Math.abs(delta) + 7) / 8));
            offset -= Math.clamp(delta, -step, step);
            if (offset == error && before == offset) state(Phase.MATCHED);
        } else if (phase == Phase.DEPARTING) {
            // The guest overtakes the train and leaves the visible corridor at the front.
            offset -= Math.min(DELTA, elapsed);
            if (offset <= -(envelope.length() + 96) * 72) state(Phase.AWAY);
        }
        speed = run.speed() + before - offset;
        units = run.journey.units() - offset + (long)(run.plan.origin().getX() - cars.getFirst().box().min().getX()) * 72;
    }

    String status() {
        return String.format(Locale.ROOT, "%s · %s · %.2f m / %d km/h · 门差 %.3f m · #%d %s ↔ #%d %s · 乘务员 %.0f/20 · %s",
                name, phase, units / 72.0, speed, offset / 72.0, main.number, main.position.toShortString(),
                guest.number, guest.position.toShortString(), health, warning);
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("Name", name);
        t.put("Vehicle", vehicle.save());
        if (grid != null) t.put("Power", grid.save());
        t.put("Copies", TrainTags.write(copies, TemplateSnapshot::save));
        t.put("Main", main.save());
        t.put("Guest", guest.save());
        t.put("Body", body.save());
        t.put("Deck", deck.save());
        t.putUUID("Crew", crew);
        t.putString("Phase", phase.name());
        t.putString("Warning", warning);
        t.putInt("Offset", offset);
        t.putInt("Error", error);
        t.putLong("Units", units);
        t.putInt("Speed", speed);
        t.putLong("Generation", generation);
        t.putLong("Visual", visual);
        t.putInt("Elapsed", elapsed);
        t.putInt("Walk", walking);
        t.putInt("CrewSlot", crewSlot);
        t.putDouble("X", crewAt.x);
        t.putDouble("Y", crewAt.y);
        t.putDouble("Z", crewAt.z);
        t.putFloat("Health", health);
        t.putBoolean("Committed", committed);
        t.putBoolean("Requested", dockRequested);
        t.putBoolean("RandomPair", randomPair);
        t.put("Aboard", TrainTags.write(aboard, net.minecraft.nbt.NbtUtils::createUUID));
        t.put("Returning", TrainTags.write(returning, net.minecraft.nbt.NbtUtils::createUUID));
        return t;
    }

    static SideRun load(CompoundTag t) {
        SideRun side = new SideRun(t.getString("Name"), VehicleState.load(t.getCompound("Vehicle")),
                TrainTags.read(t, "Copies", TemplateSnapshot::load), Port.load(t.getCompound("Main")),
                Port.load(t.getCompound("Guest")), t.getUUID("Crew"),
                BlockJournal.load(t.getCompound("Body")), BlockJournal.load(t.getCompound("Deck")));
        if (t.contains("Power")) side.grid = PowerGrid.load(side.vehicle, t.getCompound("Power"));
        side.phase = Phase.valueOf(t.getString("Phase"));
        side.warning = t.getString("Warning");
        side.offset = t.getInt("Offset");
        side.error = t.getInt("Error");
        side.units = t.getLong("Units");
        side.speed = t.getInt("Speed");
        side.generation = t.getLong("Generation");
        side.visual = t.getLong("Visual");
        side.elapsed = t.getInt("Elapsed");
        side.walking = t.getInt("Walk");
        side.crewSlot = t.getInt("CrewSlot");
        side.crewAt = new Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z"));
        side.health = t.getFloat("Health");
        side.committed = t.getBoolean("Committed");
        side.dockRequested = t.getBoolean("Requested");
        side.randomPair = t.getBoolean("RandomPair");
        for (var id : t.getList("Aboard", net.minecraft.nbt.Tag.TAG_INT_ARRAY)) side.aboard.add(net.minecraft.nbt.NbtUtils.loadUUID(id));
        for (var id : t.getList("Returning", net.minecraft.nbt.Tag.TAG_INT_ARRAY)) side.returning.add(net.minecraft.nbt.NbtUtils.loadUUID(id));
        return side;
    }
}
