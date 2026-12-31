package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.List;

/** Tool-based entry point. Each right-click tool opens only its own focused UI with independent server authority. */
public final class TrainConsole {
    private TrainConsole() {}

    public static void openTool(ServerPlayer player, String toolId, boolean sneaking) {
        try {
            TrainData data = TrainData.get(player.serverLevel());
            if (!data.available()) throw new IllegalStateException("列车存档处于只读保护状态");
            boolean isolated = Yard.isolated(player.level());
            if (isolated) {
                if (!"dispatch".equals(toolId) && !"yard".equals(toolId)) return;
                CompoundTag header = new CompoundTag();
                header.putString("Tool", toolId);
                header.putBoolean("Admin", false);
                header.putBoolean("Private", true);
                TrainControl.reply(player, "Console", header);
                YardPanel.open(player);
                return;
            }
            boolean admin = Workshop.allowed(player);
            if ("workshop".equals(toolId) && sneaking) {
                if (!admin) throw new IllegalStateException("此工具需要管理员权限 (OP 2)");
                if (Workshop.is(player.level())) {
                    Workshop.leave(player);
                    player.displayClientMessage(Component.literal("已返回出发世界"), true);
                } else {
                    Workshop.enter(player);
                    TrainEditor.ensureTool(player, false);
                    player.displayClientMessage(Component.literal("已进入建造区 · 潜行右键【工地通行证】可快速返回"), true);
                }
                return;
            }
            if (("templates".equals(toolId) || "markers".equals(toolId)) && sneaking && Workshop.is(player.level())) {
                if (!admin) throw new IllegalStateException("此工具需要管理员权限 (OP 2)");
                Workshop.select(player, Workshop.Selection.empty());
                player.displayClientMessage(Component.literal("已取消当前选区与标记模式"), true);
                return;
            }
            boolean powerVisible = PowerService.visible(player, data);
            if (!"yard".equals(toolId) && !"power".equals(toolId) && !admin) {
                throw new IllegalStateException("此工具需要管理员权限 (OP 2)");
            }
            if ("power".equals(toolId) && !admin && !powerVisible) {
                throw new IllegalStateException("当前未乘坐运行中的列车，无法打开能源调度");
            }
            CompoundTag header = new CompoundTag();
            header.putString("Tool", toolId);
            header.putBoolean("Admin", admin);
            header.putBoolean("Private", false);
            TrainControl.reply(player, "Console", header);
            if (admin) {
                if (!"yard".equals(toolId)) status(player, data, "", false, false);
                if (needsEditor(toolId)) data.editor.open(player);
            }
            if ("power".equals(toolId) && powerVisible) {
                PowerService.action(player, data, "", 0, List.of());
            }
            if ("yard".equals(toolId)) {
                YardPanel.open(player);
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            player.displayClientMessage(Component.literal("§c" + TrainControl.message(e)), true);
        }
    }

    private static boolean needsEditor(String toolId) {
        return switch (toolId) {
            case "workshop", "templates", "markers", "blueprint", "route", "dispatch", "match", "events" -> true;
            default -> false;
        };
    }

    static void action(ServerPlayer p, TrainData data, String op, List<String> args) {
        if (Yard.isolated(p.level()) || !Workshop.allowed(p)) {
            TrainControl.reply(p, "Dismiss", new CompoundTag());
            return;
        }
        try {
            ServerLevel level = p.server.overworld();
            TrainRun run = data.active;
            String message = "";
            if (op.equals("sample")) {
                if (run != null || TrainService.occupied(level)) throw new IllegalStateException("请等主世界列车空闲后再试车");
                YardTrial.sample(p, args.getFirst());
                message = "正在生成观景车，准备好后自动上车…";
            } else if (op.equals("run")) {
                String plan = data.plan(args.getFirst()).name();
                long seed = args.get(1).isBlank() ? level.random.nextLong() : Long.parseLong(args.get(1));
                data.service.prepare(level, plan, Journey.Mode.STANDALONE, false, seed, text -> progress(p, data, text));
                message = "正在准备 " + plan;
            } else if (op.equals("demo")) {
                data.service.createDemo(level, PlanDraft.origin(args.subList(0, 3)), PlanDraft.origin(args.subList(3, 6)),
                        text -> progress(p, data, text));
                message = "正在生成演示原作";
            } else if (!op.equals("refresh")) {
                if (run == null || !run.id.toString().equals(args.getFirst())) throw new IllegalStateException("行程已更换，请重新确认");
                switch (op) {
                    case "sideCancel" -> data.service.side.command(level, "cancel");
                    case "speed" -> data.service.speed(level, Integer.parseInt(args.get(1)));
                    case "resume" -> data.service.speed(level, run.cruiseSpeed);
                    case "zone" -> message = data.service.switchZone(level, args.get(1));
                    case "board" -> {
                        if (p.level().dimension() != Level.OVERWORLD || run.game != null || !run.journey.accessible()
                                || TrainService.inRound(p)) throw new IllegalStateException("请在主世界预览或独立运行时上车");
                        Workshop.board(p, run, Integer.parseInt(args.get(1)));
                        TrainControl.reply(p, "Dismiss", new CompoundTag());
                        return;
                    }
                    case "end" -> {
                        if (run.mode == Journey.Mode.GAME) throw new IllegalStateException("对局中不能回收列车");
                        data.service.end(level, run.mode);
                        message = "正在回收";
                    }
                    default -> throw new IllegalArgumentException("无效调度操作");
                }
            }
            status(p, data, message, false, op.equals("refresh"));
        } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException e) {
            status(p, data, TrainControl.message(e), true, false);
        }
    }

    private static void progress(ServerPlayer p, TrainData data, String text) {
        if (p.hasDisconnected() || !Workshop.allowed(p) || Yard.isolated(p.level())) return;
        if (text.startsWith("已创建 demo")) {
            data.editor.open(p);
            text = "演示车已创建。可准备列车，或创建分区草稿。";
        } else if (text.startsWith("列车就绪")) {
            text = "列车就绪，可上车或发车。";
        } else if (!text.startsWith("列车操作失败")) {
            p.sendSystemMessage(Component.literal(text));
            return;
        }
        p.sendSystemMessage(Component.literal(text));
        status(p, data, text, text.startsWith("列车操作失败"), false);
    }

    private static void status(ServerPlayer p, TrainData data, String message, boolean failed, boolean refresh) {
        var tag = new CompoundTag();
        tag.putString("Status", message);
        tag.putBoolean("Failed", failed);
        tag.putBoolean("Refresh", refresh);
        LaunchSetup.status(p, tag);
        tag.putBoolean("Power", PowerService.visible(p, data));
        tag.putBoolean("Boarded", data.boarding.containsKey(p.getUUID()));
        tag.putBoolean("Overworld", p.level().dimension() == Level.OVERWORLD);
        var trial = p.server.getLevel(Yard.TRIAL);
        if (trial != null) {
            var test = TrainData.get(trial);
            tag.putBoolean("WaitingForSample", test.yard.waitingForSample == p);
            tag.putBoolean("TrialBusy", test.yard.pilot != null || test.active != null || test.service.constructing());
        }
        TrainRun run = data.active;
        if (run == null) {
            tag.putBoolean("Busy", TrainService.occupied(p.server.overworld()));
            tag.put("Plans", TrainTags.strings(data.plans.keySet()));
            tag.putString("Selected", data.selected);
        } else {
            tag.putString("Run", run.id.toString());
            tag.putString("Plan", run.plan.name());
            tag.putBoolean("PreparingSide", data.service.side.preparing());
            tag.putString("SideProblem", data.service.side.problem());
            if (run.side != null) {
                tag.putString("SideName", run.side.name);
                tag.putString("SidePhase", run.side.phase.name());
                tag.putString("SideStatus", run.side.status());
            }
            tag.putString("Route", run.route.name());
            tag.putString("Mode", run.mode.name());
            tag.putString("Phase", run.phase().name());
            tag.putBoolean("Ready", !data.service.restoring && run.journey.accessible() && (run.game == null || !run.players.isEmpty()));
            tag.putBoolean("Ended", run.ended);
            tag.putString("Station", run.station.name());
            tag.putString("Problem", run.problem);
            tag.putInt("Cars", run.cars.size());
            tag.putInt("Speed", run.speed());
            tag.putInt("Target", run.grid != null ? run.grid.requested : run.speed());
            tag.putInt("Cruise", run.cruiseSpeed);
            long metres = run.journey.units() / 72;
            tag.putLong("Metres", metres);
            tag.putLong("Lap", run.route.lap(metres));
            tag.putLong("End", run.route.terminus());
            if (run.route.event()) {
                int index = run.route.segmentAt(metres) - 1;
                var zone = run.route.zoneAt(index);
                tag.putString("Zone", zone.id());
                tag.putBoolean("Entering", index < zone.repeat());
                tag.put("Zones", TrainTags.write(run.route.zones(), RoutePlan.Zone::save));
                var last = run.route.visits().getLast();
                if (last.at() > metres) {
                    tag.putString("Next", run.route.zones().get(last.zone()).id());
                    tag.putLong("Remaining", last.at() - metres);
                }
            }
        }
        TrainControl.reply(p, "Dispatch", tag);
    }
}
