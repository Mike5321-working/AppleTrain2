package com.mike5321.appletrain.train;

import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static com.mike5321.appletrain.train.PowerDispatch.*;

final class PowerService {
    private PowerService() {}

    static PowerGrid grid(TrainRun run) {
        if (run.grid == null) throw new IllegalStateException("本趟未开启能源调度，使用 power enable");
        return run.grid;
    }

    static void enable(ServerLevel level, TrainRun run) {
        if (run.grid != null) throw new IllegalStateException("本趟能源调度已开启");
        PowerGrid fitted = new PowerGrid(run.vehicle, run.speed());
        if (!fitted.fitted()) throw new IllegalStateException("编组缺少发电或牵引设备，请标记 generator / alternator 和 drive");
        PowerEffects.sense(level, fitted, run.body, level.getData(ModAttachments.BLACKOUT_STATE).isBlackoutActive());
        if (run.side != null) fitVisitor(run.side);
        run.grid = fitted;
    }

    static void fitVisitor(SideRun side) {
        if (side.grid != null) return;
        var guest = new PowerGrid(side.vehicle, side.speed);
        if (guest.fitted()) side.grid = guest;
    }

    static String status(TrainRun run) {
        PowerGrid g = grid(run);
        var s = g.result;
        return String.format(Locale.ROOT, "调度 v%d 供给 %d + %d · 需求 %d · 分配 %d · 输出 %d · 缺口 %d · 限速 %d km/h · 储能 %d/%d · 卸货 %d",
                g.revision, s.generation(), s.reserve(), s.demand(), s.assigned(), s.used(), s.shortage(), s.speed(),
                g.stored, g.capacity, g.moved);
    }

    static void configure(ServerLevel level, TrainRun run, String command, String value) {
        if (command.equals("enable")) enable(level, run);
        else {
            PowerGrid g = grid(run);
            switch (command) {
                case "preset" -> g.submit(g.revision, preset(g.devices, value));
                case "outage" -> { g.outage = Boolean.parseBoolean(value); g.revision++; }
                case "passengers" -> { g.passengers = Boolean.parseBoolean(value); g.revision++; }
                case "reserve" -> { g.discharge = Boolean.parseBoolean(value); g.revision++; }
                default -> throw new IllegalArgumentException("未知调度操作");
            }
        }
        update(level, run);
    }

    static void update(ServerLevel level, TrainRun run) {
        PowerEffects.sense(level, grid(run), run.body, level.getData(ModAttachments.BLACKOUT_STATE).isBlackoutActive());
        TrainService.get(level).publish(level);
    }

    static boolean controls(ServerPlayer p, TrainRun run) {
        return p.hasPermissions(2) || run.grid != null && run.grid.passengers && p.isAlive() && !p.isSpectator()
                && (run.game == null || run.players.contains(p.getUUID())) && run.carAt(p.blockPosition()) != null;
    }

    static boolean visible(ServerPlayer p, TrainData data) {
        TrainRun run = TrainService.active(p.serverLevel());
        return run != null && !data.service.restoring && run.journey.accessible() && run.mode != Journey.Mode.PREVIEW
                && (run.game == null || !run.players.isEmpty()) && (p.hasPermissions(2)
                || run.carAt(p.blockPosition()) != null && (run.game == null || run.players.contains(p.getUUID())));
    }

    static void action(ServerPlayer p, TrainData data, String op, long expected, List<String> args) {
        ServerLevel world = p.serverLevel();
        TrainRun run = TrainService.active(world);
        boolean opening = op.isEmpty();
        if (run == null || !visible(p, data) || !opening && !args.getFirst().equals(run.id.toString())) {
            TrainControl.reply(p, "PowerClosed", new CompoundTag());
            return;
        }
        boolean failed = false;
        String message = "";
        try {
            if (op.equals("enable") && p.hasPermissions(2)) {
                configure(world, run, "enable", "");
                message = "已开启本趟能源调度";
            } else if (!opening && !op.equals("refresh")) {
                if (!controls(p, run)) throw new IllegalStateException("只有调度员可以更改分配");
                PowerGrid g = grid(run);
                g.check(expected);
                switch (op) {
                    case "apply" -> {
                        int[] values = Arrays.stream(args.get(1).split(",", -1)).mapToInt(Integer::parseInt).toArray();
                        g.submit(expected, values);
                        message = "分配已生效 · v" + g.revision;
                    }
                    case "reserve" -> { g.discharge = !g.discharge; g.revision++; }
                    case "breaker" -> {
                        if (!p.hasPermissions(2)) throw new IllegalStateException("切换电路需要管理权限");
                        int i = Integer.parseInt(args.get(1));
                        g.configure(i, g.devices.get(i).condition() == Condition.CUT ? "connect" : "cut");
                    }
                    default -> throw new IllegalArgumentException("无效操作");
                }
                update(world, run);
            }
        } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException error) {
            failed = true;
            message = TrainControl.message(error);
        }
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Run", run.id);
        tag.putBoolean("Open", opening);
        tag.putBoolean("Control", controls(p, run));
        tag.putBoolean("Admin", p.hasPermissions(2));
        tag.putString("Status", message);
        tag.putBoolean("Failed", failed);
        tag.putBoolean("Refresh", op.equals("refresh"));
        tag.putInt("Speed", run.speed());
        if (run.grid != null) {
            var g = run.grid;
            tag.putLong("Token", g.revision);
            tag.putIntArray("Values", g.allocation.clone());
            tag.putInt("Stored", g.stored);
            tag.putInt("Capacity", g.capacity);
            tag.putBoolean("Reserve", g.discharge);
            tag.putLong("Moved", g.moved);
            boolean running = false;
            for (int i = 0; i < g.devices.size(); i++) {
                if (g.devices.get(i).type() == Type.CRANE && g.result.output()[i] > 0) running = true;
            }
            tag.putString("Hoist", (run.drive == null ? "" : run.drive.state + " ") + (running ? g.hoist : ""));
            tag.putInt("Target", g.requested);
            tag.put("Devices", TrainTags.write(g.devices, Device::save));
            if (run.side != null && run.side.grid != null && run.side.phase != SideRun.Phase.AWAY) {
                var guest = run.side.grid.result;
                tag.putString("Guest", "副车独立供给 " + guest.supply() + "   输出 " + guest.used() + "   需求 " + guest.demand());
            }
        }
        TrainControl.reply(p, "Power", tag);
    }
}
