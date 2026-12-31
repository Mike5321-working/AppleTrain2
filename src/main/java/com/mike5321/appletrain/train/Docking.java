package com.mike5321.appletrain.train;

import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static com.mike5321.appletrain.train.SideRun.Port;

/** A manual encounter draws from the actual cars, including repeated instances of a template. */
final class Docking {
    private record Pair(Port main, Port guest) {}
    private final List<Pair> pairs = new ArrayList<>();
    private final String name;
    private final VehicleState vehicle;
    private final List<TemplateSnapshot> copies;
    private final SideRun previous;

    static TrainPlan formation(TrainData data, TrainPlan plan, long seed) {
        var chosen = plan.draw(seed);
        if (chosen.size() > 8) throw new IllegalArgumentException("NPC 列车最多 8 节");
        long volume = 0;
        int length = 0;
        for (String id : chosen) {
            var box = data.template(id, true).box();
            volume += box.volume();
            length += box.length();
        }
        if (volume > 32768 || length > 112) throw new IllegalArgumentException("NPC 列车上限为 112 米、32768 格");
        return new TrainPlan(plan.name(), plan.revision(), BlockPos.ZERO,
                chosen.stream().map(id -> new TrainPlan.Slot(List.of(id))).toList(), "");
    }

    static boolean fitted(TemplateSnapshot copy, BlockPos door, Direction facing) {
        var state = copy.getBlockState(door);
        return copy.getBlockState(door.below()).is(ModBlocks.DOCKING_BLOCK.get())
                && state.getBlock() instanceof TrainDoorBlock
                && state.getValue(SmallDoorBlock.HALF) == DoubleBlockHalf.LOWER
                && state.getValue(SmallDoorBlock.FACING) == facing
                && copy.getBlockState(door.above()).is(state.getBlock())
                && !copy.getBlockState(door.above(2)).isAir()
                && copy.safe(door.relative(facing.getOpposite()));
    }

    static void requireGuest(SideRun side) {
        Port port = side.guest;
        if (!fitted(side.copies.get(port.number() - 1), side.cars.get(port.number() - 1).box().local(port.position()), port.facing())) {
            throw new IllegalStateException("NPC 第 " + port.number() + " 节缺少对接方块或侧门不安全");
        }
    }

    private static List<Port> ports(ServerLevel level, List<CarInstance> cars, List<TemplateSnapshot> copies) {
        var ports = new ArrayList<Port>();
        var seen = new HashSet<BlockPos>();
        for (CarInstance car : cars) {
            for (var marker : car.markers()) {
                if (marker.purpose() != TrainTemplate.Purpose.SIDE) continue;
                try {
                    Port port = Port.of(cars, car.number(), marker.name());
                    if (copies == null) {
                        BoardingBridge.door(level, port);
                    } else {
                        var copy = copies.get(car.number() - 1);
                        if (copy.template.anchor() == null || car.spawns().isEmpty()
                                || !fitted(copy, marker.pos(), port.facing())) continue;
                    }
                    if (seen.add(port.position())) ports.add(port);
                } catch (IllegalArgumentException | IllegalStateException ignored) {
                    // A station-only, jammed or malformed door must not disqualify the other doors.
                }
            }
        }
        return ports;
    }

    Docking(ServerLevel level, TrainRun run, String name, List<CarInstance> cars, List<TemplateSnapshot> copies) {
        this.name = name;
        this.previous = run.side;
        this.vehicle = previous == null ? new VehicleState(run.id, UUID.randomUUID(), cars) : previous.vehicle;
        this.copies = copies;
        var main = ports(level, run.cars, null);
        main.removeIf(p -> !run.body.matches(level, p.position()) || !run.body.matches(level, p.position().below()));
        var guest = ports(level, cars, copies);
        if (main.isEmpty()) throw new IllegalStateException("主车无可用对接点。请检查外门下的对接方块和门内净空");
        if (guest.isEmpty()) throw new IllegalStateException("NPC 车无可用对接点。请检查对接方块、外门、地板基准和出生点");
        for (Port a : main) for (Port b : guest) {
            if (a.facing() == b.facing().getOpposite()) pairs.add(new Pair(a, b));
        }
        if (pairs.isEmpty()) throw new IllegalStateException("对接门须相向，一扇朝北，另一扇朝南");
    }

    boolean remaining() { return !pairs.isEmpty(); }

    SideRun draw(ServerLevel world) {
        int i = world.random.nextInt(pairs.size());
        Pair p = pairs.get(i);
        Pair last = pairs.removeLast();
        if (i < pairs.size()) pairs.set(i, last);
        return SideRun.paired(name, vehicle, copies, p.main, p.guest, previous);
    }
}
