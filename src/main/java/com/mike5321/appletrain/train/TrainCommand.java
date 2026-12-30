package com.mike5321.appletrain.train;

import com.mike5321.appletrain.command.argument.TrainIdArgumentType;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.GameState;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** OP-only authoring and dispatch. The draft, selected plan and running copy have separate lifetimes. */
public final class TrainCommand {
    private TrainCommand() {}

    private enum Kind { CAR, SCENERY, PLAN, ROUTE, NAME }

    private record Input(CommandContext<CommandSourceStack> context, TrainData data, ServerLevel world) {
        CommandSourceStack source() { return context.getSource(); }
        ServerPlayer player() throws CommandSyntaxException { return source().getPlayerOrException(); }
        String text(String key) { return context.getArgument(key, String.class); }
        String id() { return TrainTemplate.id(text("id")); }
        int number(String key) { return IntegerArgumentType.getInteger(context, key); }
        BlockPos pos(String key) { return BlockPosArgument.getBlockPos(context, key); }
        void say(String message) { source().sendSuccess(() -> Component.literal(message), false); }
        void changed(String message) { data.setDirty(); say(message); }
        void plan(TrainPlan plan) {
            data.yard.validateEdit(plan);
            data.plans.put(plan.name(), plan);
            changed(plan.name() + " v" + plan.revision() + " " + plan.origin().toShortString() + " " + plan.slots() + " 线路 " + plan.route());
        }
        void template(TrainTemplate t) {
            data.yard.editable(t.name());
            WorkshopFrame.checkSelection(data, t.box());
            data.templates.put(t.name(), t);
            changed(t.name() + " v" + t.revision() + " " + t.box() + " " + t.box().dimensions());
        }
        void route(RoutePlan r) {
            data.routes.put(r.name(), r);
            changed(r.name() + " " + r.mode() + " " + r.steps());
        }
    }

    @FunctionalInterface private interface Action { void execute(Input in) throws CommandSyntaxException; }

    private static Command<CommandSourceStack> action(Action handler) {
        return context -> {
            CommandSourceStack source = context.getSource();
            if (!source.hasPermission(2)) return 0;
            ServerLevel world = source.getServer().overworld();
            TrainData data = TrainData.get(world);
            try {
                if (!data.available()) throw new IllegalStateException("存档保护中，请检查服务器日志");
                handler.execute(new Input(context, data, world));
                return 1;
            } catch (IllegalArgumentException | IllegalStateException error) {
                source.sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        };
    }

    private static List<String> names(CommandContext<CommandSourceStack> context, Kind kind) {
        TrainData data = TrainData.get(context.getSource().getLevel());
        return switch (kind) {
            case PLAN -> List.copyOf(data.plans.keySet());
            case ROUTE -> List.copyOf(data.routes.keySet());
            case CAR, SCENERY -> data.templates.values().stream().filter(t -> t.isCar() == (kind == Kind.CAR))
                    .map(TrainTemplate::name).toList();
            case NAME -> List.of();
        };
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> id(Kind kind) {
        return argument("id", TrainIdArgumentType.trainId()).suggests((c, b) -> SharedSuggestionProvider.suggest(names(c, kind), b));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> words(Kind kind) {
        return argument("values", StringArgumentType.greedyString()).suggests((c, b) -> {
            int start = b.getStart();
            String part = b.getRemaining();
            for (char split : new char[]{' ', '|', '+'}) start = Math.max(start, b.getStart() + part.lastIndexOf(split) + 1);
            return SharedSuggestionProvider.suggest(names(c, kind), b.createOffset(start));
        });
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> choice(String key, String... options) {
        return argument(key, StringArgumentType.word()).suggests((c, b) -> SharedSuggestionProvider.suggest(options, b));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> position(boolean add) {
        return argument("position", IntegerArgumentType.integer(1, 32)).suggests((c, b) -> {
            TrainPlan p = TrainData.get(c.getSource().getLevel()).plans.get(TrainIdArgumentType.getId(c, "id"));
            int count = p == null ? 0 : Math.min(32, p.slots().size() + (add ? 1 : 0));
            return SharedSuggestionProvider.suggest(IntStream.rangeClosed(1, count).mapToObj(String::valueOf), b);
        });
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("appletrain:train").requires(source -> source.hasPermission(2));
        root.executes(action(TrainCommand::status));
        root.then(literal("status").executes(action(TrainCommand::status)));
        root.then(YardCommands.register(dispatcher));
        root.then(compat());
        root.then(combat());
        root.then(side());
        root.then(power());
        root.then(literal("editor").executes(action(i -> TrainConsole.openTool(i.player(), "templates", false))));
        root.then(literal("workshop")
                .then(literal("enter").executes(action(i -> Workshop.enter(i.player()))))
                .then(literal("leave").executes(action(i -> Workshop.leave(i.player())))));
        root.then(literal("tool").executes(action(i -> {
            ServerPlayer p = i.player();
            Workshop.selection(p);
            if (!p.getInventory().contains(s -> s.is(ModItems.TRAIN_CONTROLLER)) && !p.addItem(new ItemStack(ModItems.TRAIN_CONTROLLER.get()))) {
                throw new IllegalStateException("背包已满");
            }
            Workshop.select(p, Workshop.Selection.empty());
            i.say("控制器右键选择两角，潜行右键取消");
        })));
        root.then(literal("demo")
                .then(literal("expand").then(argument("site", BlockPosArgument.blockPos()).then(
                        argument("origin", BlockPosArgument.blockPos()).executes(action(i ->
                                i.data.service.createDemo(i.world, i.pos("site"), i.pos("origin"), i::say, true))))))
                .then(literal("rollback").executes(action(i -> i.data.service.retryDemoRollback(i::say))))
                .then(literal("create").then(argument("site", BlockPosArgument.blockPos())
                .then(argument("origin", BlockPosArgument.blockPos()).executes(action(i -> {
                    i.data.service.createDemo(i.world, i.pos("site"), i.pos("origin"), i::say);
                    i.say("正在检查演示工地，完成后可运行 check demo");
                }))))));
        root.then(templates(true));
        root.then(templates(false));
        root.then(plans());
        root.then(slots());
        root.then(routes());
        root.then(literal("select").then(id(Kind.PLAN).executes(action(i -> {
            i.data.selected = i.data.plan(i.id()).name();
            i.changed("下次推理局使用 " + i.id());
        }))));
        root.then(literal("unselect").executes(action(i -> {
            i.data.selected = "";
            i.changed("下次推理局使用旧地图");
        })));
        for (String name : List.of("check", "preview", "run")) {
            root.then(literal(name).then(id(Kind.PLAN)
                    .executes(action(i -> dispatch(i, name, i.world.random.nextLong())))
                    .then(argument("seed", LongArgumentType.longArg()).executes(action(i ->
                            dispatch(i, name, LongArgumentType.getLong(i.context, "seed")))))));
        }
        root.then(literal("zone").then(argument("zone", TrainIdArgumentType.trainId())
                .suggests((c, b) -> {
                    TrainRun run = TrainData.get(c.getSource().getServer().overworld()).active;
                    return SharedSuggestionProvider.suggest(run == null ? List.<String>of()
                            : run.route.zones().stream().map(RoutePlan.Zone::id).toList(), b);
                }).executes(action(i -> i.say(i.data.service.switchZone(i.world, i.text("zone")))))));
        root.then(literal("speed").then(argument("speed", IntegerArgumentType.integer(0, Journey.MAX_SPEED))
                .executes(action(i -> {
                    i.data.service.speed(i.world, i.number("speed"));
                    status(i);
                }))));
        root.then(literal("retract").executes(action(i -> end(i, Journey.Mode.PREVIEW))));
        root.then(literal("end").executes(action(i -> end(i, Journey.Mode.STANDALONE))));
        root.then(literal("board").executes(action(i -> board(i, 0))).then(argument("car", IntegerArgumentType.integer(1, 32))
                .executes(action(i -> board(i, i.number("car"))))));
        root.then(literal("leave").executes(action(i -> Workshop.leaveTrain(i.player()))));
        dispatcher.register(root);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> compat() {
        var root = literal("compat");
        root.then(literal("status").executes(action(i -> {
            i.say(CreateDrive.feature());
            i.say(SableBridge.FEATURE.status());
        })));
        var motor = literal("motor");
        for (String op : List.of("fit", "remove", "status")) {
            motor.then(literal(op).executes(action(i -> {
                TrainRun run = SideService.live(i.data);
                if (op.equals("status")) i.say(CreateDrive.status(run));
                else if (op.equals("remove")) i.changed(CreateDrive.remove(i.world, run));
                else {
                    CreateDrive.fit(i.world, run, i.source());
                    i.changed(CreateDrive.status(run));
                }
            })));
        }
        root.then(motor);
        var air = literal("air");
        for (String op : List.of("status", "launch", "match", "pass", "trail", "climb", "dock", "cancel", "leave", "disable")) {
            air.then(literal(op).executes(action(i -> {
                var run = SideService.live(i.data);
                if (!op.equals("status")) {
                    i.data.service.air.command(i.world, run, op);
                    i.data.setDirty();
                }
                i.say(run.air == null ? "没有空邮" : run.air.status());
            })));
        }
        root.then(air);
        return root;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> combat() {
        var root = literal("combat");
        for (var name : List.of("peace", "drill", "hostile")) {
            root.then(literal(name).executes(action(i -> {
                var run = SideService.live(i.data);
                TrainCombat.mode(run, name);
                i.changed("独立运行 · " + run.damage.mode + " · G 键瞄准射击，和平状态禁用");
            })));
        }
        root.then(literal("log").executes(action(i -> {
            var run = SideService.live(i.data);
            i.say("运行 " + run.id + " · " + run.damage.mode + " · 待修 " + run.damage.holes.size() + " · 变更 " + run.damage.sequence);
            run.damage.log.stream().skip(Math.max(0, run.damage.log.size() - 12)).forEach(e -> i.say(e.summary()));
        })));
        var position = argument("x", IntegerArgumentType.integer(0, 255)).then(argument("y", IntegerArgumentType.integer(0, 95))
                .then(argument("z", IntegerArgumentType.integer(0, 255)).executes(action(i -> {
                    TrainRun run = SideService.live(i.data);
                    var hull = switch (i.text("side")) {
                        case "main", "guest" -> TrainDamage.hull(run, i.text("side").equals("guest"), i.number("car"));
                        case "air" -> TrainRay.Hull.air(run);
                        default -> throw new IllegalArgumentException("请指定 main、guest 或 air");
                    };
                    if (i.number("car") != hull.car().number()) throw new IllegalArgumentException("没有该车厢");
                    BlockPos local = new BlockPos(i.number("x"), i.number("y"), i.number("z"));
                    i.changed(TrainDamage.repair(i.world, hull, local));
                }))));
        root.then(literal("repair").then(choice("side", "main", "guest", "air").then(argument("car", IntegerArgumentType.integer(1, 32))
                .then(position))));
        return root;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> power() {
        var root = literal("power");
        root.then(literal("panel").executes(action(i -> TrainConsole.openTool(i.player(), "power", false))));
        root.then(literal("status").executes(action(i -> i.say(PowerService.status(SideService.live(i.data))))));
        root.then(literal("enable").executes(action(i -> setPower(i, "enable", ""))));
        root.then(literal("preset").then(choice("value", "travel", "all", "unload", "fast", "off")
                .executes(action(i -> setPower(i, "preset", i.text("value"))))));
        for (String name : List.of("passengers", "reserve", "outage")) {
            root.then(literal(name).then(choice("value", "true", "false")
                    .executes(action(i -> setPower(i, name, i.text("value"))))));
        }
        root.then(literal("device").then(argument("car", IntegerArgumentType.integer(1, 32))
                .then(argument("device", TrainIdArgumentType.trainId()).then(choice("op", "cut", "connect", "fail", "fix")
                        .executes(action(i -> {
                            TrainRun run = SideService.live(i.data);
                            PowerGrid g = PowerService.grid(run);
                            g.configure(g.index(i.number("car"), i.text("device")), i.text("op"));
                            PowerService.update(i.world, run);
                            i.say(PowerService.status(run));
                        }))))));
        return root;
    }

    private static void setPower(Input i, String name, String value) {
        TrainRun run = SideService.live(i.data);
        PowerService.configure(i.world, run, name, value);
        i.say(PowerService.status(run));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> side() {
        var root = literal("side");
        root.then(literal("status").executes(action(i -> {
            TrainRun run = SideService.live(i.data);
            i.say(run.side == null ? "没有副车" : run.side.status());
        })));
        root.then(literal("start").executes(action(i -> requestGuest(i, true, 0)))
                .then(argument("error", IntegerArgumentType.integer(-8, 8))
                        .executes(action(i -> requestGuest(i, true, i.number("error"))))));
        var hatch = argument("hatch", TrainIdArgumentType.trainId())
                .executes(action(i -> requestGuest(i, false, 0)))
                .then(argument("error", IntegerArgumentType.integer(-8, 8))
                        .executes(action(i -> requestGuest(i, false, i.number("error")))));
        root.then(literal("approach").then(id(Kind.PLAN).then(argument("car", IntegerArgumentType.integer(1, 32))
                .then(argument("door", TrainIdArgumentType.trainId()).then(argument("guest", IntegerArgumentType.integer(1, 8)).then(hatch))))));
        for (String action : List.of("align", "dock", "leave", "cancel", "return")) {
            root.then(literal(action).executes(action(i -> {
                i.data.service.side.command(i.world, action);
                i.say("接驳请求 " + action);
            })));
        }
        return root;
    }

    private static void requestGuest(Input i, boolean demo, int error) {
        i.data.service.side.prepare(i.world, demo ? "freight" : i.id(), demo ? 3 : i.number("car"),
                demo ? "right" : i.text("door"), demo ? 2 : i.number("guest"), demo ? "left" : i.text("hatch"), error);
        i.say("预检副线和副车");
    }

    private static void dispatch(Input i, String name, long seed) {
        i.data.service.prepare(i.world, i.id(), name.equals("preview") ? Journey.Mode.PREVIEW : Journey.Mode.STANDALONE,
                name.equals("check"), seed, i::say);
    }

    private static void end(Input i, Journey.Mode mode) {
        TrainRun active = i.data.active;
        if (mode == Journey.Mode.STANDALONE && active != null && active.mode == Journey.Mode.GAME
                && active.journey.phase() == Journey.Phase.RECOVERY
                && i.world.getData(ModAttachments.GAME_STATE).getGameStatus() == GameState.GameStatus.INACTIVE) {
            mode = Journey.Mode.GAME;
        }
        i.data.service.end(i.world, mode);
        i.say("已请求回收，运行区清空后可再次发车");
    }

    private static void board(Input i, int number) throws CommandSyntaxException {
        ServerPlayer player = i.player();
        TrainRun run = i.data.active;
        if (player.level().dimension() != Level.OVERWORLD || run == null || run.game != null || !run.journey.accessible()) {
            throw new IllegalStateException("请在主世界预览或独立运行时上车");
        }
        Workshop.board(player, run, number);
    }

    private static void status(Input i) {
        TrainRun run = i.data.active;
        i.say("选中 " + (i.data.selected.isEmpty() ? "旧地图" : i.data.selected) + " · 方案 " + i.data.plans.keySet()
                + " · 线路 " + i.data.routes.keySet());
        if (run == null) {
            if (i.data.unfinishedDemo != null) {
                i.say("演示工地已登记 " + i.data.unfinishedDemo.size() + " 个方块，若回收中断请检查日志，使用 demo rollback 重试");
            } else i.say(TrainService.occupied(i.world) ? "正在准备" : "运行区空闲");
            return;
        }
        TrainView view = run.view(i.world);
        i.say(String.format(Locale.ROOT, "%s v%d %s %s · %d km/h · %.2f m · %s #%d 圈 %d · %s %s",
                run.plan.name(), run.plan.revision(), run.mode, view.phase(), view.speed(), run.distance(),
                view.route(), view.segment(), view.lap(), run.station, run.stationId));
        i.say("运行 " + run.id + " · 种子 " + run.seed + " · 事件 " + run.vehicle.sequence()
                + " · 编组 " + run.cars.stream().map(c -> c.number() + " " + c.template() + " " + c.box()).toList());
        for (var car : run.cars) {
            var edition = i.data.yard.editions.get(car.template());
            if (edition != null) i.say("#" + car.number() + " 锁定 " + edition.summary());
        }
        if (view.segment() > 0) {
            long at = Math.min(view.units() / 72, run.route.terminus() - 1);
            var current = run.route.window(at, at).getFirst();
            var next = run.route.window(current.end(), current.end());
            i.say("当前段 " + current.segment().layers() + " · 下一段 "
                    + (next.isEmpty() ? "终点" : next.getFirst().segment().layers()));
            if (run.route.event()) {
                var v = run.route.visits().getLast();
                i.say("分区 " + run.route.zoneAt(current.index()).id() + (v.at() > at
                        ? " → " + run.route.zones().get(v.zone()).id() + " @" + v.at() + " m" : ""));
            }
        }
        if (!run.offline.isEmpty()) i.say("等待离线乘客返回 " + run.offline);
        if (!run.problem.isEmpty()) i.say(run.problem);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> templates(boolean car) {
        Kind kind = car ? Kind.CAR : Kind.SCENERY;
        var root = literal(car ? "car" : "scenery");
        root.then(literal("list").executes(action(i -> i.say(names(i.context, kind).toString()))));
        var save = id(Kind.NAME);
        if (car) save.executes(action(i -> save(i, true, "")));
        else save.then(choice("format", "layers", "slice").executes(action(i -> save(i, false, i.text("format")))));
        root.then(literal("save").then(save));
        root.then(literal("update").then(id(kind).executes(action(i -> i.template(i.data.template(i.id(), car)
                .reselect(Workshop.selection(i.player()).box()))))));
        root.then(literal("info").then(id(kind).executes(action(i -> {
            TrainTemplate t = i.data.template(i.id(), car);
            i.say(t.name() + " v" + t.revision() + " " + t.box() + " " + t.box().dimensions()
                    + " · 引用 " + i.data.references(i.id()));
            var edition = i.data.yard.editions.get(i.id());
            if (edition != null) i.say(edition.summary());
            if (car) i.say("基准 " + (t.anchor() == null ? "最低点" : t.anchor()) + " · 出生 " + t.spawns());
            else i.say(t.scenery().toString());
            if (!t.markers().isEmpty()) i.say(t.markers().toString());
        }))));
        root.then(literal("refs").then(id(kind).executes(action(i -> i.say(i.data.references(i.id()).toString())))));
        root.then(literal("delete").then(id(kind).executes(action(i -> {
            i.data.template(i.id(), car);
            List<String> refs = i.data.references(i.id());
            if (!refs.isEmpty()) throw new IllegalStateException("仍被引用 " + refs);
            i.data.yard.editable(i.id());
            i.data.templates.remove(i.id());
            i.changed("已删除登记，工地建筑保留 " + i.id());
        }))));
        root.then(literal("mark").then(id(kind).then(argument("name", TrainIdArgumentType.trainId())
                .then(choice("purpose", "front", "rear", "side", "roof", "device", "decoration", "window", "end_window", "room", "fragile")
                        .then(choice("face", "north", "south", "west", "east", "up", "down")
                                .then(argument("width", IntegerArgumentType.integer(1, 32))
                                        .then(argument("height", IntegerArgumentType.integer(1, 32))
                                                .then(argument("clearance", IntegerArgumentType.integer(0, 32))
                                                        .executes(action(i -> marker(i, car)))))))))));
        root.then(literal("unmark").then(id(kind).then(argument("name", TrainIdArgumentType.trainId()).executes(action(i -> {
            TrainTemplate t = i.data.template(i.id(), car);
            var markers = t.markers().stream().filter(m -> !m.name().equals(i.text("name"))).toList();
            if (markers.size() == t.markers().size()) throw new IllegalArgumentException("没有这个标记");
            i.template(t.edit(t.anchor(), t.spawns(), markers));
        })))));
        if (car) {
            root.then(literal("anchor").then(id(kind).executes(action(i -> {
                Workshop.mark(i.player(), i.data.template(i.id(), true), Workshop.ToolMode.ANCHOR, null);
                i.say("请点选基准方块");
            }))));
            root.then(literal("spawn").then(id(kind).executes(action(i -> {
                Workshop.mark(i.player(), i.data.template(i.id(), true), Workshop.ToolMode.SPAWN, null);
                i.say("请点选站立处的地板，潜行右键结束");
            }))));
            root.then(literal("clearAnchor").then(id(kind).executes(action(i -> {
                TrainTemplate t = i.data.template(i.id(), true);
                i.template(t.edit(null, t.spawns(), t.markers()));
            }))));
            root.then(literal("removeSpawn").then(id(kind).then(argument("index", IntegerArgumentType.integer(1))
                    .executes(action(i -> {
                        TrainTemplate t = i.data.template(i.id(), true);
                        var starts = new ArrayList<>(t.spawns());
                        if (i.number("index") > starts.size()) throw new IllegalArgumentException("出生点编号越界");
                        starts.remove(i.number("index") - 1);
                        i.template(t.edit(t.anchor(), starts, t.markers()));
                    })))));
        } else {
            root.then(literal("configure").then(id(kind)
                    .then(choice("layer", "track", "left", "right", "far_left", "far_right", "slice")
                            .then(argument("base", IntegerArgumentType.integer(-256, 256))
                                    .then(argument("center", IntegerArgumentType.integer(-512, 512))
                                            .then(argument("entry", TrainIdArgumentType.trainId())
                                                    .then(argument("exit", TrainIdArgumentType.trainId()).executes(action(i -> {
                                                        TrainTemplate t = i.data.template(i.id(), false);
                                                        var layer = TrainTemplate.Layer.valueOf(i.text("layer").toUpperCase(Locale.ROOT));
                                                        i.template(t.scene(new TrainTemplate.Scenery(layer, i.number("base"), i.number("center"),
                                                                i.text("entry"), i.text("exit"), 0, null)));
                                                    })))))))));
            root.then(literal("station").then(id(kind).then(argument("line", IntegerArgumentType.integer(0, 255))
                    .then(choice("side", "north", "south").executes(action(i -> {
                        TrainTemplate t = i.data.template(i.id(), false);
                        var s = t.scenery();
                        i.template(t.scene(new TrainTemplate.Scenery(s.layer(), s.baseY(), s.centerZ(),
                                s.entry(), s.exit(), i.number("line"), Direction.valueOf(i.text("side").toUpperCase(Locale.ROOT)))));
                    }))))));
        }
        return root;
    }

    private static void save(Input i, boolean car, String format) throws CommandSyntaxException {
        if (i.data.templates.containsKey(i.id())) throw new IllegalArgumentException("模板已存在 " + i.id());
        TrainBox box = Workshop.selection(i.player()).box();
        TrainTemplate.Scenery scene = null;
        if (!car) {
            if (!format.equals("layers") && !format.equals("slice")) throw new IllegalArgumentException("需要 layers 或 slice");
            scene = new TrainTemplate.Scenery(format.equals("layers") ? TrainTemplate.Layer.TRACK : TrainTemplate.Layer.SLICE,
                    0, box.width() / 2, "open", "open", 0, null);
        }
        i.template(new TrainTemplate(i.id(), 1, box, null, List.of(), List.of(), scene));
    }

    private static void marker(Input i, boolean car) throws CommandSyntaxException {
        TrainTemplate t = i.data.template(i.id(), car);
        var marker = new TrainTemplate.Marker(i.text("name"), TrainTemplate.Purpose.valueOf(i.text("purpose").toUpperCase(Locale.ROOT)),
                BlockPos.ZERO, Direction.valueOf(i.text("face").toUpperCase(Locale.ROOT)),
                i.number("width"), i.number("height"), i.number("clearance"));
        if (!car && marker.purpose() == TrainTemplate.Purpose.END_WINDOW) throw new IllegalArgumentException("端窗只用于车厢");
        Workshop.mark(i.player(), t, Workshop.ToolMode.MARKER, marker);
        i.say("请点选标记 " + marker.name());
    }

    private static LiteralArgumentBuilder<CommandSourceStack> plans() {
        var root = literal("plan");
        root.then(literal("list").executes(action(i -> i.say(i.data.plans.keySet().toString()))));
        root.then(literal("create").then(id(Kind.NAME).then(argument("origin", BlockPosArgument.blockPos()).executes(action(i -> {
            if (i.data.plans.containsKey(i.id())) throw new IllegalArgumentException("方案已存在");
            i.plan(new TrainPlan(i.id(), 1, i.pos("origin"), List.of(), ""));
        })))));
        root.then(literal("info").then(id(Kind.PLAN).executes(action(i -> i.say(i.data.plan(i.id()).toString())))));
        root.then(literal("copy").then(id(Kind.PLAN).then(argument("name", TrainIdArgumentType.trainId()).executes(action(i -> {
            TrainPlan p = i.data.plan(i.id());
            if (i.data.plans.containsKey(i.text("name"))) throw new IllegalArgumentException("方案已存在");
            i.plan(new TrainPlan(i.text("name"), 1, p.origin(), p.slots(), p.route()));
        })))));
        root.then(literal("origin").then(id(Kind.PLAN).then(argument("origin", BlockPosArgument.blockPos()).executes(action(i -> {
            TrainPlan p = i.data.plan(i.id());
            i.plan(new TrainPlan(p.name(), p.revision() + 1, i.pos("origin"), p.slots(), p.route()));
        })))));
        root.then(literal("route").then(id(Kind.PLAN).then(argument("route", TrainIdArgumentType.trainId())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(names(c, Kind.ROUTE), b))
                .executes(action(i -> {
                    TrainPlan p = i.data.plan(i.id());
                    i.plan(new TrainPlan(p.name(), p.revision() + 1, p.origin(), p.slots(), i.data.route(i.text("route")).name()));
                })))));
        root.then(literal("clearRoute").then(id(Kind.PLAN).executes(action(i -> {
            TrainPlan p = i.data.plan(i.id());
            i.plan(new TrainPlan(p.name(), p.revision() + 1, p.origin(), p.slots(), ""));
        }))));
        root.then(literal("delete").then(id(Kind.PLAN).executes(action(i -> {
            if (i.id().equals(i.data.selected)) throw new IllegalStateException("请先 unselect");
            if (i.data.plans.remove(i.id()) == null) throw new IllegalArgumentException("方案不存在");
            i.data.yard.forgetMap(i.id());
            i.changed("已删除方案 " + i.id());
        }))));
        return root;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> slots() {
        return literal("slot")
                .then(literal("lock").then(id(Kind.PLAN).then(position(false).executes(action(i ->
                        i.plan(i.data.plan(i.id()).toggleLock(i.number("position"))))))))
                .then(literal("set").then(id(Kind.PLAN).then(position(true)
                        .then(literal("fixed").then(argument("car", TrainIdArgumentType.trainId())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(names(c, Kind.CAR), b))
                                .executes(action(i -> i.plan(i.data.plan(i.id()).set(i.number("position"),
                                        List.of(i.data.template(i.text("car"), true).name())))))))
                        .then(literal("pool").then(words(Kind.CAR).executes(action(i -> {
                            List<String> candidates = List.of(i.text("values").trim().split("\\s+"));
                            candidates.forEach(id -> i.data.template(id, true));
                            i.plan(i.data.plan(i.id()).set(i.number("position"), candidates));
                        })))))))
                .then(literal("remove").then(id(Kind.PLAN).then(position(false).executes(action(i ->
                        i.plan(i.data.plan(i.id()).move(i.number("position"), 0)))))))
                .then(literal("move").then(id(Kind.PLAN).then(position(false).then(argument("to", IntegerArgumentType.integer(1, 32))
                        .executes(action(i -> i.plan(i.data.plan(i.id()).move(i.number("position"), i.number("to")))))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> routes() {
        var root = literal("route");
        root.then(literal("list").executes(action(i -> i.say(i.data.routes.keySet().toString()))));
        root.then(literal("create").then(id(Kind.NAME).then(choice("mode", "fixed", "infinite", "random")
                .executes(action(i -> {
                    if (i.data.routes.containsKey(i.id())) throw new IllegalArgumentException("线路已存在");
                    i.route(new RoutePlan(i.id(), RoutePlan.Mode.valueOf(i.text("mode").toUpperCase(Locale.ROOT)), List.of()));
                })))));
        root.then(literal("append").then(id(Kind.ROUTE).then(words(Kind.SCENERY).executes(action(i -> {
            RoutePlan route = i.data.route(i.id());
            var steps = new ArrayList<>(route.steps());
            steps.addAll(List.of(i.text("values").trim().split("\\s+")));
            RoutePlan changed = new RoutePlan(route.name(), route.mode(), steps, route.zones());
            changed.references().forEach(id -> i.data.template(id, false));
            i.route(changed);
        })))));
        root.then(literal("clear").then(id(Kind.ROUTE).executes(action(i ->
                i.route(new RoutePlan(i.id(), i.data.route(i.id()).mode(), List.of()))))));
        root.then(literal("check").then(id(Kind.ROUTE).executes(action(i -> {
            Itinerary order = i.data.route(i.id()).resolve(i.data.templates, 0);
            i.say("线路接缝检查通过，样例长度 " + order.length() + "，请用 check <方案> 检查实际净空与站台");
        }))));
        root.then(literal("info").then(id(Kind.ROUTE).executes(action(i -> i.say(i.data.route(i.id()).toString())))));
        root.then(literal("delete").then(id(Kind.ROUTE).executes(action(i -> {
            List<String> refs = i.data.plans.values().stream().filter(p -> p.route().equals(i.id())).map(TrainPlan::name).toList();
            if (!refs.isEmpty()) throw new IllegalStateException("仍被引用 " + refs);
            if (i.data.routes.remove(i.id()) == null) throw new IllegalArgumentException("线路不存在");
            i.changed("已删除线路 " + i.id());
        }))));
        return root;
    }
}
