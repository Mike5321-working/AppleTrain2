package com.mike5321.appletrain.train;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Per-player tool and UI state. The client cannot specify a block, a position, an owner or a server command. */
final class YardPanel {
    private YardCar.Material material = YardCar.Material.TEAL;
    private Workshop.ToolMode tool;
    private BlockPos first, fault;
    private String impact = "", selected = "", result = "";
    private boolean failed;
    private long token;
    private int nextUse, nextCheck;

    private static YardPanel of(ServerPlayer p) {
        return Yard.book(p).panels.computeIfAbsent(p.getUUID(), id -> new YardPanel());
    }

    static void open(ServerPlayer p) {
        if (!Yard.book(p).data.available()) return;
        var panel = of(p);
        panel.send(p, true);
        overlay(p);
    }

    static void overlay(ServerPlayer p) {
        if (!Yard.building(p.level()) || !Yard.visiting(p)) return;
        var b = Yard.book(p);
        var a = b.authors.get(p.getUUID());
        if (a == null || !a.allowed || !a.bays.containsKey(a.selected)) return;
        var session = of(p);
        var car = a.car();
        var tag = new CompoundTag();
        tag.put("Template", car.draft.save());
        tag.put("Envelope", car.envelope.save());
        String label = session.tool == null ? session.material.label : switch (session.tool) {
            case SELECT -> session.first == null ? "选择第一角" : "选择第二角";
            case ANCHOR -> "标记地板基准";
            case SPAWN -> "标记出生点下方地板";
            case MARKER -> "";
        };
        tag.putString("Mode", "工位 " + a.selected + " · " + label);
        if (session.first != null) tag.putLong("First", session.first.asLong());
        if (session.fault != null) tag.putLong("Fault", session.fault.asLong());
        TrainControl.reply(p, "YardTool", tag);
    }

    static void act(ServerPlayer p, String op, long token, List<String> args) {
        if (!Yard.book(p).data.available()) return;
        var panel = of(p);
        boolean use = op.equals("use") || op.equals("erase");
        try {
            if (use) {
                if (!Yard.building(p.level()) || !Yard.visiting(p) || p.tickCount < panel.nextUse) return;
                panel.nextUse = p.tickCount + 2;
                panel.use(p, Yard.book(p).require(p.getUUID()).car(), op.equals("erase"));
                return;
            }
            if (token == 0 || token != panel.token) throw new IllegalStateException("工位状态已更新，请重新选择");
            panel.failed = false;
            panel.result = "";
            if (panel.execute(p, op, args)) {
                TrainControl.reply(p, "Dismiss", new CompoundTag());
                overlay(p);
                return;
            }
        } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException e) {
            if (use) {
                p.displayClientMessage(Component.literal("§c" + TrainControl.message(e)), true);
                return;
            }
            if (e instanceof YardCar.Fault f) panel.fault = f.position;
            panel.failed = true;
            panel.result = TrainControl.message(e);
        }
        panel.send(p, false);
        overlay(p);
    }

    private void use(ServerPlayer p, YardCar car, boolean erase) {
        if (!p.isAlive() || p.containerMenu != p.inventoryMenu) return;
        if (tool != null && erase) {
            tool = null;
            first = null;
            overlay(p);
            return;
        }
        if (!(p.pick(5, 1, false) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        var pos = hit.getBlockPos();
        if (tool == null) {
            boolean replace = p.isShiftKeyDown();
            BlockPos target = erase || replace ? pos : pos.relative(hit.getDirection());
            car.change(p.serverLevel(), target, material, erase, replace);
            fault = null;
            result = "";
            failed = false;
            overlay(p);
            return;
        }
        if (tool == Workshop.ToolMode.SELECT) {
            if (pos.getY() == car.envelope.min().getY() - 1) pos = pos.above();
            if (!car.envelope.contains(pos)) throw new IllegalArgumentException("选择超出工位");
            if (first == null) {
                first = pos;
                overlay(p);
                return;
            }
            car.select(new Workshop.Selection(first, pos, tool, "", 0, null));
        } else car.point(p.serverLevel(), pos, tool, p.getYRot());
        Yard.book(p).data.setDirty();
        p.displayClientMessage(Component.literal("已更新 " + pos.toShortString()), true);
        tool = null;
        first = fault = null;
        result = "";
        failed = false;
        overlay(p);
    }

    private boolean execute(ServerPlayer p, String op, List<String> args) {
        if (op.equals("exit")) {
            Yard.exit(p);
            return true;
        }
        var b = Yard.book(p);
        if (Yard.trial(p.level())) {
            var run = YardTrial.require(p);
            if (op.equals("return") && !SampleRide.active(run)) {
                Yard.land(p, b.require(p.getUUID()));
                YardTrial.release(p);
                return true;
            }
            switch (op) {
                case "speed" -> {
                    int v = Integer.parseInt(args.getFirst());
                    if (v < 0 || v > 160) throw new IllegalArgumentException("试跑速度 0–160 km/h");
                    TrainService.get(p.serverLevel()).speed(p.serverLevel(), v);
                }
                case "seat" -> YardTrial.seat(p, run, Integer.parseInt(args.getFirst()));
                case "refresh" -> { return false; }
                default -> throw new IllegalArgumentException("试跑中不能改建");
            }
            return true;
        }
        var a = b.require(p.getUUID());
        if (op.equals("visit") || op.equals("create")) {
            int index = Integer.parseInt(args.getFirst());
            Yard.checkEntry(p);
            var old = a.bays.get(index);
            if (op.equals("create")) {
                if (old != null) throw new IllegalStateException("此工位已有作品");
                var car = new YardCar(a.number, index, Integer.parseInt(args.get(1)));
                car.construct(Yard.level(p, Yard.KEY), Boolean.parseBoolean(args.get(2)));
                a.bays.put(index, car);
            } else if (old == null) throw new IllegalStateException("此工位尚未创建");
            a.selected = index;
            a.name = p.getScoreboardName();
            b.data.setDirty();
            tool = null;
            first = fault = null;
            Yard.enter(p, a);
            return true;
        }
        if (op.equals("impact") || op.equals("withdraw")) {
            var e = b.editions.get(args.getFirst());
            if (e == null || !e.owner.equals(p.getUUID())) throw new IllegalArgumentException("只能维护自己的提交");
            String actor = p.getUUID().toString();
            if (op.equals("impact")) {
                selected = e.id();
                impact = b.impact(actor, selected);
            } else {
                b.withdraw(actor, e.id(), false);
                impact = selected = "";
                result = "已撤回，原作仍在";
            }
            return false;
        }
        if (!Yard.building(p.level()) || !Yard.visiting(p)) throw new IllegalArgumentException("请先进入自己的工位");
        YardCar car = a.car();
        switch (op) {
            case "paint" -> {
                material = YardCar.Material.valueOf(args.getFirst());
                tool = null;
                first = null;
                return true;
            }
            case "tool" -> {
                var next = Workshop.ToolMode.valueOf(args.getFirst());
                if (next != Workshop.ToolMode.SELECT && next != Workshop.ToolMode.ANCHOR && next != Workshop.ToolMode.SPAWN) {
                    throw new IllegalArgumentException("接点由车间登记");
                }
                tool = next;
                first = null;
                return true;
            }
            case "resize" -> {
                int length = Integer.parseInt(args.getFirst());
                if (length < YardCar.MIN_LENGTH || length > YardCar.MAX_LENGTH) throw new IllegalArgumentException("车长应为 12–24 格");
                var base = car.envelope.min();
                car.select(new Workshop.Selection(base, base.offset(length - 1, 6, 8), Workshop.ToolMode.SELECT, "", 0, null));
                b.data.setDirty();
                result = "已更新选框，原有方块保留";
                first = fault = null;
                tool = null;
            }
            case "locate" -> {
                if (fault == null || !car.envelope.contains(fault)) throw new IllegalStateException("请先自检");
                for (int dy : new int[]{0, 1, -1, 2}) {
                    for (var pos : BlockPos.withinManhattan(fault.offset(0, dy, 0), 4, 0, 4)) {
                        if (pos.distSqr(fault) < 3 || !TemplateSnapshot.safe(p.serverLevel(), pos)) continue;
                        Workshop.teleport(p, p.serverLevel(), Vec3.atBottomCenterOf(pos), 0, 0);
                        p.lookAt(EntityAnchorArgument.Anchor.EYES, fault.getCenter());
                        return true;
                    }
                }
                throw new IllegalStateException("附近无落脚点，请飞到红框处");
            }
            case "check", "submit", "trial" -> {
                if (p.tickCount < nextCheck) throw new IllegalStateException("请稍后再检查");
                nextCheck = p.tickCount + 10;
                fault = null;
                switch (op) {
                    case "trial" -> {
                        YardTrial.start(p, a, args.getFirst(), args.get(1));
                        p.sendSystemMessage(Component.literal("正在生成独立试跑副本…"));
                        return true;
                    }
                    case "check" -> {
                        car.check(p.serverLevel(), car.draft.name(), car.draft.revision());
                        result = "通过 · 中央通道、侧门、端面、地板、顶灯、车轮、出生点及建材合规";
                    }
                    case "submit" -> result = "已提交 " + b.submit(p.serverLevel(), a).id() + " · 等待管理员审核";
                }
            }
            default -> throw new IllegalArgumentException("未知造车操作");
        }
        return false;
    }

    private void send(ServerPlayer p, boolean open) {
        var tag = new CompoundTag();
        tag.putBoolean("Open", open);
        tag.putLong("Token", ++token);
        tag.putString("Status", result);
        tag.putBoolean("Failed", failed);
        tag.putBoolean("Inside", Yard.building(p.level()));
        tag.putBoolean("Trial", Yard.trial(p.level()));
        var b = Yard.book(p);
        if (!Yard.isolated(p.level()) && Workshop.allowed(p)) {
            tag.put("Plans", TrainTags.strings(b.data.plans.keySet()));
            tag.putBoolean("Overworld", p.level().dimension() == net.minecraft.world.level.Level.OVERWORLD);
        }
        var a = b.authors.get(p.getUUID());
        if (Yard.trial(p.level()) && SampleRide.active(TrainService.active(p.serverLevel()))) {
            var r = TrainService.active(p.serverLevel());
            tag.putBoolean("Sample", true);
            tag.putString("Line", r.route.name());
            tag.putInt("Speed", r.speed());
            tag.putInt("Metres", (int) r.distance());
        } else if (a != null && a.allowed) {
            tag.putInt("Author", a.number);
            tag.putInt("Slot", a.selected);
            tag.putString("Name", p.getScoreboardName());
            tag.putString("Material", material.name());
            tag.put("Materials", TrainTags.write(List.of(YardCar.Material.values()), m -> {
                var item = new CompoundTag();
                item.putString("Id", m.name());
                item.putString("Label", m.label);
                return item;
            }));
            for (var car : a.bays.values()) tag.putInt("Bay" + car.slot, car.draft.box().length());
            if (a.bays.containsKey(a.selected)) {
                var car = a.car();
                tag.put("Car", car.draft.save());
                if (Yard.building(p.level()) && Yard.visiting(p)) {
                    var box = car.draft.box();
                    int[] map = new int[box.length() * box.width()];
                    for (int z = 0; z < box.width(); z++) {
                        for (int x = 0; x < box.length(); x++) {
                            BlockPos feet = box.min().offset(x, 3, z);
                            if (TemplateSnapshot.safe(p.serverLevel(), feet)) continue;
                            map[x + z * box.length()] = p.serverLevel().isEmptyBlock(feet.below()) ? 1 : 2;
                        }
                    }
                    tag.putIntArray("Floor", map);
                }
            }
            tag.put("Lines", TrainTags.strings(YardTrial.LINES.stream().filter(r -> r.equals("auto") || b.data.routes.containsKey(r)).toList()));
            tag.putBoolean("Engine", b.data.templates.containsKey("engine"));
            tag.put("Mine", TrainTags.write(b.editions.values().stream().filter(e -> e.owner.equals(p.getUUID())).toList(), e -> {
                var item = new CompoundTag();
                item.putString("Id", e.id());
                item.putString("Label", e.visibility());
                item.putBoolean("Withdrawn", e.withdrawn);
                return item;
            }));
            tag.putString("Selected", selected);
            tag.putString("Impact", impact);
            if (fault != null) tag.putLong("Fault", fault.asLong());
            if (Yard.trial(p.level())) {
                var r = TrainService.active(p.serverLevel());
                if (r != null) {
                    tag.putString("Line", r.route.name());
                    tag.putString("Station", switch (r.station) {
                        case NONE -> r.ended ? "已到终点" : r.speed() == 0 ? "停车" : "行驶中";
                        case WAITING, BUILDING -> "正在靠站";
                        case OPEN -> "站台已开放";
                        case BLOCKED -> "站台受阻";
                        case LEAVING -> "离站中";
                    });
                    tag.putInt("Speed", r.journey.speed());
                    tag.putInt("Metres", (int) r.distance());
                    tag.put("Cars", TrainTags.strings(r.cars.stream().map(c -> "#" + c.number() + " " + c.template()).toList()));
                }
            }
        }
        TrainControl.reply(p, "Yard", tag);
    }
}
