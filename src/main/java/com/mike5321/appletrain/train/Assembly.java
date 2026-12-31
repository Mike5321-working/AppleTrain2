package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** A single dispatch transaction. Freeze definitions and the draw before requesting any chunks. */
final class Assembly implements AutoCloseable {
    private static final int MAX_LENGTH = 512;
    private final TrainPlan plan;
    private final Journey.Mode mode;
    private final int seamSlot;
    private final long seed;
    private final List<String> chosen;
    private final Itinerary route;
    private final ServerLevel world;
    private final ServerLevel source;
    private final ChunkLease sources;
    private final ChunkLease destinations;
    private final Map<String, TrainTemplate> definitions = new LinkedHashMap<>();
    private final Map<String, TemplateSnapshot> snapshots = new LinkedHashMap<>();
    private final Map<String, TemplateSnapshot> scenery = new LinkedHashMap<>();
    private final List<String> report = new ArrayList<>();
    private final SiteCheck targets = new SiteCheck();
    private TemplateSnapshot.Capture capture;
    private final List<CarInstance> cars = new ArrayList<>();
    private final Set<BlockPos> endWindows = new LinkedHashSet<>();
    private record End(TemplateSnapshot snapshot, boolean rear) {}
    private final Map<End, Set<BlockPos>> openings = new LinkedHashMap<>();
    private final Placement placement = new Placement();
    private int minLength;
    private int maxLength;
    private int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
    private int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
    private boolean prepared;
    private int verifiedCars;
    private int verifiedCells;

    Assembly(ServerLevel world, ServerLevel source, TrainData data, TrainPlan plan, Journey.Mode mode, long seed) {
        this(world, source, data, plan, mode, seed, plan.route().isEmpty() ? null : data.route(plan.route()), Map.of());
    }

    Assembly(ServerLevel world, ServerLevel source, TrainData data, TrainPlan plan, Journey.Mode mode,
             long seed, @Nullable RoutePlan line, Map<Integer, String> overrides) {
        this(world, source, data, plan, mode, seed, line, overrides, 0);
    }

    /** A scoped workshop check reads no scenery or destination and cannot create a run. */
    static Assembly seams(ServerLevel world, ServerLevel source, TrainData data, TrainPlan plan, int slot) {
        if (slot < 1 || slot > plan.slots().size()) throw new IllegalArgumentException("请选择车号");
        return new Assembly(world, source, data, plan, Journey.Mode.PREVIEW, 0, null, Map.of(), slot);
    }

    private Assembly(ServerLevel world, ServerLevel source, TrainData data, TrainPlan plan, Journey.Mode mode,
                     long seed, @Nullable RoutePlan line, Map<Integer, String> overrides, int seamSlot) {
        this.seamSlot = seamSlot;
        this.plan = plan;
        this.mode = mode;
        this.seed = seed;
        this.world = world;
        this.source = source;
        data.yard.validate(plan);
        this.chosen = new ArrayList<>(plan.draw(seed));
        overrides.forEach((position, name) -> {
            if (position < 1 || position > chosen.size() || !plan.slots().get(position - 1).candidates().contains(name)) {
                throw new IllegalArgumentException("指定预览不在候选中 #" + position + " " + name);
            }
            chosen.set(position - 1, name);
        });
        for (int i = 0; i < plan.slots().size(); i++) {
            if (seamSlot != 0 && Math.abs(i + 1 - seamSlot) > 1) continue;
            for (String id : plan.slots().get(i).candidates()) definitions.put(id, data.template(id, true));
        }
        if (seamSlot != 0) {
            route = Itinerary.EMPTY;
        } else if (!plan.route().isEmpty()) {
            if (line == null || !line.name().equals(plan.route())) throw new IllegalArgumentException("线路不符 " + plan.route());
            route = line.resolve(data.templates, seed);
            for (String id : line.references()) definitions.put(id, data.template(id, false));
        } else {
            route = RoutePlan.AUTOMATIC.resolve(Map.of(), seed);
        }
        if (definitions.size() > 64 || definitions.values().stream().mapToLong(t -> t.box().volume()).sum() > 1_048_576L) {
            throw new IllegalArgumentException(plan.name() + " 超出 64 种模板或 1048576 格读取预算");
        }
        sources = new ChunkLease(source);
        destinations = new ChunkLease(world);
        try {
            for (TrainTemplate t : definitions.values()) {
                var edition = data.yard.editions.get(t.name());
                TemplateSnapshot fixed = edition == null ? data.prototypes.get(t.name()) : edition.snapshot;
                if (fixed == null) sources.include(t.box(), t.name());
                else if (!fixed.template.equals(t)) throw new IllegalStateException("作品版本冲突 " + t.name());
                else {
                    snapshots.put(t.name(), fixed);
                    if (!t.isCar()) scenery.put(t.name(), fixed);
                }
            }
        } catch (RuntimeException e) {
            close();
            throw e;
        }
    }

    Map<String, Long> versions() {
        Map<String, Long> result = new LinkedHashMap<>();
        snapshots.forEach((name, snapshot) -> result.put(name, snapshot.version));
        return result;
    }

    Map<String, Integer> rooms() {
        Map<String, Integer> result = new LinkedHashMap<>();
        snapshots.forEach((name, snapshot) -> result.put(name, snapshot.locks.size()));
        return result;
    }

    /** Only for surveying a future departure. Dispatch always surveys the actual empty site. */
    void surveyAround(@Nullable TrainRun active) { targets.current = active; }

    /** Optional check-only calls never mutate the destination. */
    boolean prepare(Consumer<String> output) {
        return prepare(output, false);
    }

    // Visitor coordinates are relative until a pair has been drawn. SideService surveys the
    // translated envelope and bridge before announcing it, then checks again before placement.
    boolean prepareVisitor() { return prepare(ignored -> {}, true); }

    private boolean prepare(Consumer<String> output, boolean visitor) {
        if (prepared) return true;
        if (!sources.ready()) return false;
        if (snapshots.size() < definitions.size()) {
            int budget = SiteCheck.READ_BUDGET;
            for (TrainTemplate t : definitions.values()) {
                if (snapshots.containsKey(t.name())) continue;
                if (capture == null) capture = new TemplateSnapshot.Capture(source, t);
                budget -= capture.read(source, budget, report);
                if (!capture.done()) return false;
                TemplateSnapshot snap = capture.finish();
                capture = null;
                snapshots.put(t.name(), snap);
                if (!t.isCar()) scenery.put(t.name(), snap);
                if (budget == 0) return false;
            }
        }
        if (seamSlot != 0) {
            int first = Math.max(1, seamSlot - 1);
            int last = Math.min(plan.slots().size(), seamSlot + 1);
            for (int i = first; i < last; i++) checkSeam(i);
            report.forEach(output);
            output.accept(plan.name() + " 已复核 #" + first + " 至 #" + last + " 的车厢与接缝 " + definitions.keySet());
            prepared = true;
            return true;
        }
        if (cars.isEmpty()) {
            planLayout(visitor);
            if (!visitor) checkPlatforms();
        }
        if (!destinations.ready() || !targets.tick(world)) return false;
        report.forEach(output);
        output.accept(plan.name() + " v" + plan.revision() + " 长度 " + minLength + "–" + maxLength
                + "，最长车尾 X=" + (plan.origin().getX() + maxLength - 1)
                + "，抽取 " + chosen + "，种子 " + seed);
        prepared = true;
        return true;
    }

    private void planLayout(boolean visitor) {
        int actual = 0;
        long maxVolume = 0;
        for (int index = 0; index < chosen.size(); index++) {
            TrainPlan.Slot slot = plan.slots().get(index);
            int shortest = Integer.MAX_VALUE, longest = 0;
            long largest = 0;
            int number = index + 1;
            for (String candidate : slot.candidates()) {
                TemplateSnapshot snap = snapshots.get(candidate);
                TrainBox box = snap.template.box();
                shortest = Math.min(shortest, box.length());
                longest = Math.max(longest, box.length());
                largest = Math.max(largest, box.volume());
                TrainBox first = carAt(snap, minLength);
                TrainBox last = carAt(snap, maxLength);
                TrainBox envelope = new TrainBox(first.min(), last.max());
                if (!visitor) envelope.checkWorld(world, candidate);
                if (mode == Journey.Mode.GAME) checkPlayArea(envelope, number, candidate);
                if (!visitor) targets.add(envelope, plan.name() + " #" + number + " " + candidate, destinations);
                minY = Math.min(minY, first.min().getY() - plan.origin().getY());
                maxY = Math.max(maxY, first.max().getY() - plan.origin().getY());
                minZ = Math.min(minZ, first.min().getZ() - plan.origin().getZ());
                maxZ = Math.max(maxZ, first.max().getZ() - plan.origin().getZ());
                report.add("#" + number + " " + candidate + " " + box.dimensions() + " 基准 Y=" + (snap.baseline + box.min().getY())
                        + " 出生 " + snap.template.spawns().size() + " 房间 " + snap.locks.size());
            }
            if (index > 0) checkSeam(index);
            TemplateSnapshot snap = snapshots.get(chosen.get(index));
            TrainBox dest = carAt(snap, actual);
            if ((maxVolume += largest) > 524288L) throw new IllegalArgumentException(plan.name() + " 最大编组体积超过 524288 格");
            CarInstance car = new CarInstance(UUID.randomUUID(), number, snap.template.name(), snap.version, dest,
                    snap.template.spawns(), snap.locks.stream().map(s -> CarInstance.room(number, s)).toList(), snap.carMarkers);
            cars.add(car);
            if (!visitor) placement.add(snap, dest, number);
            if (index == 0) sealEnd(snap, dest, Direction.WEST);
            if (number == chosen.size()) sealEnd(snap, dest, Direction.EAST);
            actual += dest.length();
            minLength += shortest;
            maxLength += longest;
            if (maxLength > MAX_LENGTH) throw new IllegalArgumentException(plan.name() + " 最长编组超过 " + MAX_LENGTH + " 格");
        }
        if (mode == Journey.Mode.GAME && cars.stream().allMatch(car -> car.spawns().isEmpty())) {
            throw new IllegalArgumentException(plan.name() + " 未登记安全出生点");
        }
    }

    private void sealEnd(TemplateSnapshot snap, TrainBox box, Direction end) {
        for (BlockPos local : snap.endWindows.getOrDefault(end, Set.of())) {
            BlockPos pane = box.world(local);
            endWindows.add(pane);
            placement.add(pane, Blocks.GLASS.defaultBlockState(), null);
        }
    }

    private void checkPlayArea(TrainBox box, int number, String name) {
        AABB area = world.getData(ModAttachments.MAP_VARIABLES).getPlayArea();
        if (!area.contains(box.min().getCenter()) || !area.contains(box.max().getCenter())) {
            throw new IllegalArgumentException(plan.name() + " #" + number + " " + name + " 超出活动边界 " + box);
        }
    }

    private TrainBox carAt(TemplateSnapshot snap, int x) {
        TrainBox box = snap.template.box();
        return box.at(plan.origin().offset(x, 0, 0), snap.baseline, box.width() / 2);
    }

    private void checkSeam(int number) {
        for (String right : plan.slots().get(number).candidates()) {
            for (String left : plan.slots().get(number - 1).candidates()) {
                checkJoin(snapshots.get(left), snapshots.get(right), number);
            }
        }
    }

    private Set<BlockPos> openings(TemplateSnapshot snapshot, boolean rear) {
        return openings.computeIfAbsent(new End(snapshot, rear), end -> end.snapshot.openings(end.rear));
    }

    private void checkJoin(TemplateSnapshot before, TemplateSnapshot after, int number) {
        Set<BlockPos> tail = openings(before, true);
        Set<BlockPos> head = openings(after, false);
        String label = plan.name() + " #" + number + " " + before.template.name() + " → #" + (number + 1) + " " + after.template.name();
        if (Collections.disjoint(tail, head)) {
            // Compare openings in the same lane. On equal height differences prefer the central aisle.
            BlockPos rear = BlockPos.ZERO.above(), front = rear;
            int dy = 0;
            for (BlockPos a : tail) for (BlockPos b : head) {
                if (a.getZ() != b.getZ()) continue;
                int delta = a.getY() - b.getY();
                if (dy == 0 || Math.abs(delta) < Math.abs(dy)
                        || Math.abs(delta) == Math.abs(dy) && Math.abs(a.getZ()) < Math.abs(rear.getZ())) {
                    rear = a;
                    front = b;
                    dy = delta;
                }
            }
            String reason = dy == 0 ? "检查基准、偏心或多框的空气" : "尾端比下一节" + (dy > 0 ? "高 " : "低 ") + Math.abs(dy) + " 格";
            BlockPos left = before.openingFloor(true, rear), right = after.openingFloor(false, front);
            boolean blockedFront = head.isEmpty() && !tail.isEmpty();
            throw new TemplateSnapshot.Fault(blockedFront ? after.template : before.template, blockedFront ? right : left,
                    label + " 端面通道不通，" + reason + "，尾端 " + left.toShortString() + " / 首端 " + right.toShortString());
        }
        if (tail.stream().noneMatch(p -> p.getZ() == 0 && head.contains(p))) report.add(label + " 通道偏心");
    }

    private void checkPlatforms() {
        Set<String> used = new LinkedHashSet<>();
        route.segments().forEach(s -> used.addAll(s.layers()));
        for (TemplateSnapshot snap : scenery.values()) {
            TrainTemplate.Scenery scene = snap.template.scenery();
            for (int i = 0; i < snap.states.length; i++) {
                if (snap.states[i].isAir()) continue;
                BlockPos pos = snap.local(i);
                int y = pos.getY() - scene.baseY(), z = pos.getZ() - scene.centerZ();
                if (y >= minY && y <= maxY && z >= minZ && z <= maxZ) throw snap.error("侵入车体净空", pos);
            }
            if (scene.station()) {
                TrainBox box = platformAt(plan.origin(), snap);
                if (box.length() - scene.stopLine() < maxLength) throw new IllegalArgumentException(snap.template.name() + " 站台短于最长编组 " + maxLength);
                if (scene.side() == Direction.NORTH ? box.max().getZ() != plan.origin().getZ() + minZ - 1
                        : box.min().getZ() != plan.origin().getZ() + maxZ + 1) {
                    throw new IllegalArgumentException(snap.template.name() + " 站台边沿与开门侧未对齐 " + box);
                }
                checkStationDoors(snap, box, scene.side());
                if (mode == Journey.Mode.GAME) checkPlayArea(box, 0, snap.template.name());
                targets.add(box, plan.name() + " 站台 " + snap.template.name(), destinations);
            }
        }
        scenery.keySet().retainAll(used);
    }

    private void checkStationDoors(TemplateSnapshot station, TrainBox platform, Direction side) {
        // Require at least one usable door for every possible draw, including all attainable preceding lengths.
        Set<Integer> withoutDoor = Set.of(0);
        for (TrainPlan.Slot slot : plan.slots()) {
            Set<Integer> next = new LinkedHashSet<>();
            for (String candidate : slot.candidates()) {
                TemplateSnapshot car = snapshots.get(candidate);
                List<BlockPos> doors = exteriorDoors(car, side);
                for (int x : withoutDoor) {
                    TrainBox box = carAt(car, x);
                    if (doors.stream().noneMatch(p -> station.safe(platform.local(box.world(p).relative(side))))) {
                        next.add(x + box.length());
                    }
                }
            }
            withoutDoor = next;
        }
        if (!withoutDoor.isEmpty()) throw new IllegalArgumentException(station.template.name() + " 存在无安全侧门的编组，长度 " + withoutDoor.iterator().next());
    }

    private static List<BlockPos> exteriorDoors(TemplateSnapshot car, Direction side) {
        List<BlockPos> doors = new ArrayList<>();
        for (int i : car.entities.keySet()) {
            BlockState state = car.states[i];
            if (state.getBlock() instanceof TrainDoorBlock && state.getValue(SmallDoorBlock.HALF) == DoubleBlockHalf.LOWER
                    && state.getValue(SmallDoorBlock.FACING) == side) {
                BlockPos p = car.local(i);
                int edge = side == Direction.NORTH ? 0 : car.template.box().width() - 1;
                if (p.getZ() == edge && car.safe(p.relative(side.getOpposite()))) doors.add(p);
            }
        }
        return doors;
    }

    static TrainBox platformAt(BlockPos origin, TemplateSnapshot snapshot) {
        TrainTemplate.Scenery scene = snapshot.template.scenery();
        return snapshot.template.box().at(origin.offset(-scene.stopLine(), 0, 0), scene.baseY(), scene.centerZ());
    }

    /** Side trains own independent mutable copies even for consecutive slots using the same source. */
    List<TemplateSnapshot> vehicleCopies() {
        if (!prepared) throw new IllegalStateException("副车尚未就绪");
        List<TemplateSnapshot> copies = new ArrayList<>();
        for (CarInstance car : cars) {
            TemplateSnapshot copy = TemplateSnapshot.load(snapshots.get(car.template()).save().copy());
            for (BlockPos pane : endWindows) {
                if (car.box().contains(pane)) copy.states[copy.index(car.box().local(pane))] = Blocks.GLASS.defaultBlockState();
            }
            copy.entities.forEach((index, tag) -> {
                if (copy.states[index].getBlock() instanceof TrainDoorBlock) {
                    tag.putString("keyName", "");
                    tag.putBoolean("open", false);
                    tag.putInt("jammedTime", 0);
                    tag.putInt("closeCountdown", 0);
                } else if (copy.states[index].getBlock() instanceof SmallDoorBlock && !tag.getString("keyName").isBlank()) {
                    tag.putString("keyName", "guest:" + CarInstance.room(car.number(), tag.getString("keyName")));
                }
            });
            copies.add(copy);
        }
        return copies;
    }

    TrainRun begin() {
        if (!prepared || seamSlot != 0) throw new IllegalStateException("列车尚未通过整列预检");
        TrainRun run = new TrainRun(mode, plan, seed, cars, route, scenery);
        run.sceneryBounds = placement.occupiedBounds();
        return run;
    }

    boolean place(TrainRun run) {
        for (CarInstance car : cars) SiteCheck.checkPlayers(world, car.box(), plan.name() + " #" + car.number());
        if (!placement.tick(world, run.body)) return false;
        if (!verifyPlacement()) return false;
        for (CarInstance car : cars) TemplateTick.apply(world, snapshots.get(car.template()), car.box());
        return true;
    }


    /**
     * Inspect the placed copy, including the spaces we never wrote. A late obstruction in a
     * corridor must abort boarding, and must never be added to the rollback journal.
     */
    private boolean verifyPlacement() {
        int remaining = SiteCheck.READ_BUDGET;
        while (verifiedCars < cars.size()) {
            CarInstance car = cars.get(verifiedCars);
            TemplateSnapshot snap = snapshots.get(car.template());
            while (verifiedCells < snap.states.length) {
                if (remaining-- == 0) return false;
                int index = verifiedCells++;
                BlockPos local = snap.local(index);
                BlockPos pos = car.box().world(local);
                BlockState expected = endWindows.contains(pos) ? Blocks.GLASS.defaultBlockState() : snap.states[index];
                BlockState actual = world.getBlockState(pos);
                if (expected.isAir() ? !actual.isAir() : !actual.is(expected.getBlock())) {
                    throw placementError(car, pos, "方块变化，预期 " + expected.getBlock() + " 实际 " + actual.getBlock());
                }
                if (expected.getBlock() instanceof SmallDoorBlock) {
                    verifyDoor(car, pos, expected, actual, snap.entities.get(index));
                }
            }
            for (TrainTemplate.Spawn spawn : car.spawns()) {
                BlockPos feet = car.box().world(spawn.feet());
                if (!TemplateSnapshot.safe(world, feet)) throw placementError(car, feet, "组装后出生点不安全");
            }
            if (verifiedCars > 0) verifyPassage(car);
            verifiedCars++;
            verifiedCells = 0;
        }
        return true;
    }

    private void verifyDoor(CarInstance car, BlockPos pos, BlockState expected, BlockState actual, @Nullable CompoundTag tag) {
        if (expected.getValue(SmallDoorBlock.FACING) != actual.getValue(SmallDoorBlock.FACING)
                || expected.getValue(SmallDoorBlock.HALF) != actual.getValue(SmallDoorBlock.HALF)) {
            throw placementError(car, pos, "门的朝向或上下半部不符");
        }
        if (expected.getValue(SmallDoorBlock.HALF) == DoubleBlockHalf.UPPER) return;
        if (tag == null || !(world.getBlockEntity(pos) instanceof SmallDoorBlockEntity door)) {
            throw placementError(car, pos, "缺少门方块实体");
        }
        boolean exterior = expected.getBlock() instanceof TrainDoorBlock;
        String lock = tag.getString("keyName");
        String key = exterior ? "" : lock.isBlank() ? lock : CarInstance.room(car.number(), lock);
        if (!key.equals(door.getKeyName())) throw placementError(car, pos, "门锁与车厢不符");
        if (exterior && (door.isOpen() || door.isBlasted() || door.isJammed())) {
            throw placementError(car, pos, "外门无法封闭");
        }
    }

    private void verifyPassage(CarInstance car) {
        CarInstance previous = cars.get(verifiedCars - 1);
        Set<BlockPos> from = openings(snapshots.get(previous.template()), true);
        Set<BlockPos> to = openings(snapshots.get(car.template()), false);
        BlockPos end = new BlockPos(car.box().min().getX(), plan.origin().getY(), plan.origin().getZ());
        for (BlockPos offset : to) {
            BlockPos feet = end.offset(offset);
            if (from.contains(offset) && TemplateSnapshot.safe(world, feet) && TemplateSnapshot.safe(world, feet.west())) return;
        }
        throw placementError(car, end, "与前一节的通道无法站立");
    }

    private IllegalStateException placementError(CarInstance car, BlockPos pos, String message) {
        return new IllegalStateException(plan.name() + " #" + car.number() + " " + car.template()
                + " " + message + " @" + pos.toShortString());
    }

    @Override public void close() {
        sources.close();
        destinations.close();
    }
}
