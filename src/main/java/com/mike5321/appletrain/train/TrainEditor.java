package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.block.SmallDoorBlock;
import com.mike5321.appletrain.block.TrainDoorBlock;
import com.mike5321.appletrain.blockentity.SmallDoorBlockEntity;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.state.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Server-side editor. A view is disposable, a draft is private SavedData, a release is the command catalogue. */
final class TrainEditor {
    private final TrainData data;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, LinkedHashMap<String, PlanDraft>> drafts = new LinkedHashMap<>();
    private final Map<String, Archive> history = new LinkedHashMap<>();
    private final Map<String, Map<String, Long>> releasedSources = new LinkedHashMap<>();
    private final Set<UUID> professional = new LinkedHashSet<>();
    private @Nullable Survey job;

    private static final class Session {
        long token;
        String current = "", focus = "";
        int page;
        Map<String, TrainTemplate> templates = Map.of();
        Map<String, TrainPlan> plans = Map.of();
        Map<String, RoutePlan> lines = Map.of();
        Map<String, Long> checked = Map.of();
        Map<String, Integer> rooms = Map.of();
        List<String> report = List.of();
        List<String> health = List.of();
        String result = "";
        boolean failed, checkedAll, boardedPreview;
        UUID preview;
        LaunchSetup map, proposal;
        int[] thumbnail = new int[0];
        String caption = "";
        String target = "";
        @Nullable BlockPos targetBlock;
        void reset() {
            checkedAll = false;
            preview = null;
            boardedPreview = false;
            proposal = null;
            report = List.of();
            rooms = Map.of();
            checked = Map.of();
            target = "";
            targetBlock = null;
        }
    }

    private record Archive(TrainPlan plan, @Nullable RoutePlan line, Map<String, Long> versions) {}
    private record Survey(UUID author, PlanDraft draft, String operation, Assembly assembly, List<String> report,
                          Map<String, Long> expected) {}

    TrainEditor(TrainData data) { this.data = data; }

    private LinkedHashMap<String, PlanDraft> owned(UUID id) {
        return drafts.computeIfAbsent(id, unused -> new LinkedHashMap<>());
    }

    boolean professional(UUID owner) { return professional.contains(owner); }

    void boarded(ServerPlayer player, TrainRun run) {
        Session s = sessions.get(player.getUUID());
        if (s != null && run.id.equals(s.preview)) s.boardedPreview = true;
    }

    void open(ServerPlayer player) {
        if (!Workshop.allowed(player) || !data.available()) return;
        Session s = sessions.computeIfAbsent(player.getUUID(), unused -> new Session());
        var mine = owned(player.getUUID());
        if (s.current.isEmpty() && !mine.isEmpty()) s.current = mine.keySet().iterator().next();
        send(player, s, true);
    }

    void disconnect(UUID author) {
        sessions.remove(author);
        if (job != null && job.author.equals(author)) {
            job.assembly.close();
            job = null;
        }
    }

    void act(ServerPlayer p, String op, long token, List<String> args) {
        if (!Workshop.allowed(p) || !data.available()) return;
        UUID owner = p.getUUID();
        Session s = sessions.get(owner);
        if (s == null) return;
        try {
            s.result = "";
            s.failed = false;
            if (token != s.token) throw new IllegalStateException("页面已更新，请确认后再操作");
            if (job != null && owner.equals(job.author) && !op.equals("refresh")) throw new IllegalStateException("正在复核，请稍候");
            var mine = owned(owner);
            PlanDraft d = mine.get(s.current);
            ServerLevel world = p.server.overworld();
            switch (op) {
                case "refresh" -> {}
                case "mode" -> {
                    if ("professional".equals(args.getFirst())) professional.add(owner);
                    else professional.remove(owner);
                }
                case "mapPreview", "mapApply", "mapStart" -> {
                    if (p.level() != world) throw new IllegalStateException("请先回到主世界");
                    LaunchSetup.idle(world);
                    require(d).validate(data);
                    if (!d.matchesRelease(data)) throw new IllegalStateException("请先发布当前方案");
                    if (!LaunchSetup.read(world, data).equals(s.map)) {
                        s.proposal = null;
                        throw new IllegalStateException("其他管理员已更改地图设置，请重新核对");
                    }
                    if (op.equals("mapPreview")) {
                        s.proposal = LaunchSetup.suggest(data, d.plan, p.blockPosition(), p.getYRot());
                        s.result = "已预览推荐范围，尚未修改地图";
                    } else if (op.equals("mapApply")) {
                        if (s.proposal == null || !s.current.equals(s.proposal.selected()))
                            throw new IllegalStateException("请先预览地图设置");
                        if (world.getData(ModAttachments.AUTO_START).isAutoStartActive())
                            throw new IllegalStateException("请先关闭自动开局，以免换图时触发倒计时");
                        s.proposal.apply(world, data, d.plan);
                        s.proposal = null;
                        s.result = "地图已保存，下一局使用 " + s.current;
                    } else {
                        s.map.start(world, data, d.plan, args);
                        s.result = "正在检查和拼装正式列车。请留在准备区，等待上车。";
                    }
                }
                case "mapCancel" -> s.proposal = null;
                case "buildMode" -> {
                    if (p.level() != world || p.isSpectator() || TrainService.inRound(p))
                        throw new IllegalStateException("请在对局结束后回到主世界并退出旁观模式");
                    LaunchSetup.idle(world);
                    p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    s.result = "已恢复创造模式。可进入建造世界继续编辑。";
                }
                case "playMode" -> {
                    if (p.level() != world || !p.isCreative() || !s.current.equals(data.selected) || data.selected.isEmpty())
                        throw new IllegalStateException("请先回到主世界，确认下一局方案");
                    LaunchSetup.idle(world);
                    if (world.getData(ModAttachments.AUTO_START).isAutoStartActive())
                        throw new IllegalStateException("请先关闭自动开局，以免切换到冒险时立即触发倒计时");
                    if (!TemplateSnapshot.safe(world, p.blockPosition())) throw new IllegalStateException("请先降落到安全地面");
                    p.setGameMode(net.minecraft.world.level.GameType.ADVENTURE);
                    s.result = "你已切换到冒险模式。进入准备区后核对人数。";
                }
                case "library" -> s.page = Math.clamp(Integer.parseInt(args.getFirst()), 0, data.templates.size() / 64);
                case "focus" -> focus(p, s, args.getFirst());
                case "corner" -> s.result = Workshop.selectHere(p);
                case "frame", "blankFrame", "clearFrame", "selectFrame" -> frame(p, s, op, args);
                case "guide" -> {
                    String kind = args.get(0);
                    String id = args.get(1);
                    int len = Integer.parseInt(args.get(2));
                    boolean register = Boolean.parseBoolean(args.get(3));
                    var res = WorkshopGuide.build(p, data, kind, id, len, register);
                    s.reset();
                    s.templates = Map.copyOf(data.templates);
                    if (res.template() != null) focus(p, s, res.template().name());
                    s.result = res.summary();
                    p.displayClientMessage(Component.literal(res.summary()), true);
                }
                case "enter", "return", "tool", "board", "leave", "locate", "locateFault",
                        "anchor", "spawn", "marker", "sceneAlign", "sceneStop" -> {
                    executeInWorld(p, s, op, args);
                    return;
                }
                case "saveCar", "saveScene", "reselect", "copyTemplate", "removeSpawn", "removePoint",
                        "clearAnchor", "scene", "sceneCenter", "deleteTemplate" -> {
                    template(p, s, op, args);
                    s.reset();
                    if (d != null && !s.focus.isEmpty() && d.watched.containsKey(s.focus)) {
                        d.watched.put(s.focus, data.templates.get(s.focus).save().hashCode());
                    }
                    s.result = "模板库已保存，已发车的副本不变";
                }
                case "new", "fork", "tour" -> {
                    String name = TrainTemplate.id(args.getFirst());
                    if (mine.containsKey(name) || data.plans.containsKey(name)) throw new IllegalArgumentException("该名称已有方案或草稿");
                    if (mine.size() >= 64) throw new IllegalStateException("每人最多 64 份草稿，请先删除闲置草稿");
                    PlanDraft created = op.equals("new") ? PlanDraft.create(name, PlanDraft.origin(args.subList(1, 4)))
                            : op.equals("tour") ? DemoTrain.tour(data, name) : require(d).fork(name);
                    new TrainBox(created.plan.origin(), created.plan.origin()).checkWorld(world, name);
                    mine.putFirst(name, created);
                    s.current = name;
                    if (!Workshop.is(p.level())) s.focus = "";
                    s.reset();
                    s.result = "已创建私人草稿 " + name + "，修改会自动保存";
                }
                case "load", "reload" -> {
                    String name = args.getFirst();
                    if (!mine.containsKey(name) && mine.size() >= 64) throw new IllegalStateException("草稿已满");
                    if (!mine.containsKey(name) || op.equals("reload")) {
                        if (!Objects.equals(data.plans.get(name), s.plans.get(name))) throw new IllegalStateException("方案又有更新，请确认");
                        mine.put(name, PlanDraft.open(data, name));
                    }
                    mine.putFirst(name, mine.get(name)); // Resume the last opened draft after reconnect.
                    s.current = name;
                    s.reset();
                    s.checked = releasedSources.getOrDefault(name, Map.of());
                }
                case "drop" -> {
                    mine.remove(s.current);
                    s.current = "";
                    s.reset();
                }
                case "restore" -> {
                    require(d);
                    Archive old = history.get(s.current);
                    if (old == null) throw new IllegalArgumentException("没有可恢复的上版");
                    PlanDraft copy = new PlanDraft(data.plans.get(s.current), old.plan, old.line);
                    copy.baseLine = data.routes.get(old.plan.route());
                    copy.watch(data);
                    mine.put(s.current, copy);
                    s.reset();
                    s.checked = old.versions;
                    s.result = "已恢复上版到草稿。请检查当前工地与历史版本的差异";
                }
                case "check", "seams", "publish" -> {
                    s.checkedAll = false;
                    require(d);
                    d.validate(data);
                    if (job != null) throw new IllegalStateException("已有其他地图正在检查");
                    boolean partial = op.equals("seams");
                    Assembly survey = partial
                            ? Assembly.seams(world, data.service.source(world), data, d.release(), Integer.parseInt(args.getFirst()))
                            : new Assembly(world, data.service.source(world), data, d.release(),
                                    Journey.Mode.PREVIEW, d.seed, d.line, d.picks);
                    survey.surveyAround(data.active);
                    job = new Survey(owner, d, op, survey, new ArrayList<>(), s.checked);
                    s.result = partial ? "正在复核本节和相邻车厢…" : "正在加载原作并复核所有候选…";
                }
                case "preview" -> {
                    require(d);
                    d.validate(data);
                    s.result = "正在准备预览…";
                    data.service.preview(world, d.release(), d.line, d.seed, d.picks, m -> {
                        if (m.startsWith("列车就绪") && data.active != null && owned(owner).get(s.current) == d
                                && data.active.plan.equals(d.release())) s.preview = data.active.id;
                        progress(p, m);
                    });
                }
                case "retract" -> {
                    data.service.end(world, Journey.Mode.PREVIEW);
                    s.result = "正在回收预览";
                }
                case "select" -> {
                    LaunchSetup.idle(world);
                    if (world.getData(ModAttachments.AUTO_START).isAutoStartActive())
                        throw new IllegalStateException("换图前请先关闭自动开局");
                    require(d);
                    d.validate(data);
                    if (!d.matchesRelease(data)) {
                        throw new IllegalStateException("请先发布草稿");
                    }
                    data.selected = s.current;
                    s.result = "下一局使用 " + s.current;
                }
                default -> {
                    require(d);
                    if (op.equals("route") && !Objects.equals(s.lines.get(args.getFirst()), data.routes.get(args.getFirst()))) {
                        throw new IllegalArgumentException("线路已更新，请重新选择");
                    }
                    if (op.equals("loop")) current(s, args.get(1));
                    d.edit(data, op, args);
                    if (op.equals("loop")) s.result = "循环线路已加入草稿，可以检查整列车了";
                    s.reset();
                }
            }
            data.setDirty();
        } catch (RuntimeException e) {
            problem(s, e);
        }
        send(p, s, false);
    }

    private static PlanDraft require(@Nullable PlanDraft draft) {
        if (draft == null) throw new IllegalArgumentException("请先新建或载入方案");
        return draft;
    }

    private void progress(ServerPlayer p, String message) {
        Session s = sessions.get(p.getUUID());
        if (s == null || !Workshop.allowed(p)) return;
        p.sendSystemMessage(Component.literal(message));
        if (message.startsWith("列车就绪") || message.startsWith("列车操作失败")) {
            s.result = message;
            s.failed = message.startsWith("列车操作失败");
            send(p, s, false);
        }
    }

    private static void problem(Session s, RuntimeException e) {
        s.result = TrainControl.message(e);
        s.failed = true;
        s.targetBlock = null;
        if (e instanceof TemplateSnapshot.Fault fault) {
            s.target = fault.source.name();
            if (fault.source.box().contains(fault.position)) s.targetBlock = fault.position;
        } else {
            s.target = s.templates.keySet().stream()
                    .filter(id -> (" " + s.result + " ").contains(" " + id + " ")).findFirst().orElse("");
        }
        if (!(e instanceof IllegalArgumentException || e instanceof IllegalStateException || e instanceof IndexOutOfBoundsException)) {
            AppleTrainMod.LOGGER.error("Train editor", e);
        }
    }

    void tick(ServerLevel world) {
        if (job == null) return;
        Survey task = job;
        ServerPlayer player = world.getServer().getPlayerList().getPlayer(task.author);
        Session s = sessions.get(task.author);
        if (player == null || !Workshop.allowed(player) || s == null) {
            disconnect(task.author);
            return;
        }
        try {
            if (!task.assembly.prepare(task.report::add)) return;
            task.draft.validate(data);
            s.failed = false;
            s.target = "";
            s.targetBlock = null;
            boolean partial = task.operation.equals("seams");
            Map<String, Long> versions = task.assembly.versions();
            List<String> changes = versions.keySet().stream().filter(k -> task.expected.containsKey(k)
                    && !Objects.equals(versions.get(k), task.expected.get(k))).toList();
            if (!partial) {
                s.rooms = task.assembly.rooms();
                s.checked = versions;
            }
            if (!changes.isEmpty()) {
                task.report.add("原作与上次记录不同 " + changes);
                if (task.operation.equals("publish")) throw new IllegalStateException("原建筑发生变化，请核对 "
                        + String.join("、", changes) + "，点「检查全部」后再发布");
            }
            if (partial) {
                s.result = "相邻接缝检查通过 · 未检查整列、线路与场地";
            } else if (task.operation.equals("publish")) {
                publish(task.draft, versions);
                PlanDraft fresh = PlanDraft.open(data, s.current);
                fresh.seed = task.draft.seed;
                fresh.picks.putAll(task.draft.picks);
                owned(task.author).put(s.current, fresh);
                s.result = "已发布 " + s.current + " v" + fresh.plan.revision() + " · 当前行程保持原版";
            } else {
                s.checkedAll = true;
                s.result = changes.isEmpty() ? "检查通过 · 已复核所有候选与线路" : "检查通过 · 原作有改建 " + changes;
            }
        } catch (RuntimeException e) {
            problem(s, e);
            task.report.add(s.result);
        }
        s.report = List.copyOf(task.report);
        job = null;
        task.assembly.close();
        send(player, s, false);
    }

    void publish(PlanDraft draft, Map<String, Long> versions) {
        draft.validate(data);
        TrainPlan plan = draft.release();
        install(plan, draft.line, versions);
    }

    void install(TrainPlan plan, @Nullable RoutePlan line, Map<String, Long> versions) {
        var base = data.plans.get(plan.name());
        if (base != null) {
            history.put(plan.name(), new Archive(base, data.routes.get(base.route()),
                    releasedSources.getOrDefault(plan.name(), Map.of())));
        }
        if (line != null) data.routes.put(line.name(), line);
        data.plans.put(plan.name(), plan);
        releasedSources.put(plan.name(), Map.copyOf(versions));
        data.setDirty();
    }

    private TrainTemplate current(Session s, String name) {
        TrainTemplate template = data.templates.get(name);
        if (template == null || !template.equals(s.templates.get(name))) {
            throw new IllegalStateException("模板已更新，请重新载入 " + name);
        }
        return template;
    }

    private void frame(ServerPlayer player, Session s, String op, List<String> args) {
        Workshop.Selection selection = Workshop.selection(player); // OP in the shared workshop only
        UUID owner = player.getUUID();
        ServerLevel level = player.serverLevel();
        if (op.equals("clearFrame")) {
            WorkshopFrame.clear(level, data, owner);
            s.result = "已清理自己的羊毛边框，建筑与选区保留";
            return;
        }
        TrainBox box;
        if (op.equals("selectFrame")) {
            WorkshopFrame frame = data.frames.get(owner);
            if (frame == null) throw new IllegalStateException("请先放置羊毛边框");
            box = frame.interior();
        } else if (op.equals("blankFrame")) {
            int length = Integer.parseInt(args.get(0)), height = Integer.parseInt(args.get(1)), width = Integer.parseInt(args.get(2));
            if (length < 1 || length > 96 || height < 1 || height > 32 || width < 1 || width > 48) {
                throw new IllegalArgumentException("空白范围长 1–96、高 1–32、宽 1–48 格");
            }
            BlockPos start = WorkshopGuide.findEmptyOrigin(level, data, player.blockPosition(), length + 2, height, width + 2).offset(1, 0, 1);
            box = new TrainBox(start, start.offset(length - 1, height - 1, width - 1));
            WorkshopFrame.place(level, data, owner, box);
        } else {
            box = args.getFirst().isEmpty() ? selection.box() : current(s, args.getFirst()).box();
            if (!args.getFirst().isEmpty()) data.yard.editable(args.getFirst());
            WorkshopFrame.place(level, data, owner, box);
            s.result = "已放置羊毛边框，范围内不含羊毛 @" + box.min().toShortString();
            return;
        }
        Workshop.select(player, new Workshop.Selection(box.min(), box.max(), Workshop.ToolMode.SELECT, "", 0, null));
        s.result = "已选中羊毛边框内侧 @" + box.min().toShortString() + "，建好后保存为模板";
    }

    void focusTemplate(ServerPlayer p, String name) {
        if (!Workshop.allowed(p) || !data.available() || !data.templates.containsKey(name)) return;
        Session s = sessions.computeIfAbsent(p.getUUID(), unused -> new Session());
        s.templates = Map.copyOf(data.templates);
        focus(p, s, name);
    }

    static void ensureTool(ServerPlayer p, boolean marker) {
        if (p.getInventory().contains(ModItems::isWorkshopSelectionTool)) return;
        ItemStack stack = new ItemStack(marker ? ModItems.COMPONENT_MARKER.get() : ModItems.TRAIN_CONTROLLER.get());
        if (!p.addItem(stack)) {
            p.sendSystemMessage(Component.literal("背包已满，请腾出一格后从创造分页【列车与创作工具】领取工具。"));
        }
    }

    private void executeInWorld(ServerPlayer p, Session s, String op, List<String> a) {
        switch (op) {
            case "enter" -> {
                Workshop.enter(p);
                ensureTool(p, false);
                p.sendSystemMessage(Component.literal("已进入建造区 · 右键【列车选区与模板器】生成骨架或右键方块选两角保存模板。"));
            }
            case "return" -> Workshop.leave(p);
            case "tool" -> {
                Workshop.selection(p);
                if (!p.getInventory().contains(ModItems::isWorkshopSelectionTool)
                        && !p.addItem(new ItemStack(ModItems.TRAIN_CONTROLLER.get()))) throw new IllegalStateException("背包已满");
                Workshop.select(p, Workshop.Selection.empty());
            }
            case "leave" -> Workshop.leaveTrain(p);
            case "board" -> {
                TrainRun run = data.active;
                if (run == null || run.mode != Journey.Mode.PREVIEW || !run.journey.accessible() || TrainService.inRound(p)) {
                    throw new IllegalStateException("没有已就绪的预览");
                }
                int number = Integer.parseInt(a.getFirst());
                Workshop.board(p, run, number);
            }
            default -> {
                TrainTemplate t = current(s, a.getFirst());
                data.yard.editable(t.name());
                if (op.equals("locate") || op.equals("locateFault")) {
                    BlockPos pos = t.box().min();
                    if (op.equals("locateFault")) {
                        if (!s.target.equals(t.name())) throw new IllegalStateException("请重新检查");
                        if (s.targetBlock != null) pos = s.targetBlock;
                    } else {
                        int mark = Integer.parseInt(a.get(1));
                        if (mark >= 0) pos = t.box().world(t.markers().get(mark).pos());
                    }
                    if (!Workshop.is(p.level())) Workshop.enter(p);
                    ensureTool(p, false);
                    Workshop.locate(p, t, pos);
                } else {
                    Workshop.selection(p);
                    ensureTool(p, true);
                    if (op.equals("sceneAlign") || op.equals("sceneStop")) {
                        if (t.isCar()) throw new IllegalArgumentException("请选择景物模板");
                        Workshop.ToolMode mode = op.equals("sceneAlign") ? Workshop.ToolMode.SCENE_ALIGN : Workshop.ToolMode.SCENE_STOP;
                        Workshop.mark(p, t, mode, null);
                        p.displayClientMessage(Component.literal(mode == Workshop.ToolMode.SCENE_ALIGN
                                ? "请手持模板器/标记器右键【轨道中心且与地板齐平】的方块（可点框外），潜行右键取消"
                                : "请手持模板器/标记器右键【车头停靠位置】的方块设定停车线，潜行右键取消"), true);
                    } else {
                        if (!t.isCar() && !op.equals("marker")) throw new IllegalArgumentException("请选择车厢");
                        Workshop.ToolMode mode = op.equals("anchor") ? Workshop.ToolMode.ANCHOR :
                                op.equals("spawn") ? Workshop.ToolMode.SPAWN : Workshop.ToolMode.MARKER;
                        TrainTemplate.Marker marker = mode != Workshop.ToolMode.MARKER ? null : new TrainTemplate.Marker(
                                a.get(1), TrainTemplate.Purpose.valueOf(a.get(2)), BlockPos.ZERO, Direction.valueOf(a.get(3)),
                                Integer.parseInt(a.get(4)), Integer.parseInt(a.get(5)), Integer.parseInt(a.get(6)));
                        Workshop.mark(p, t, mode, marker);
                        String hint = switch (mode) {
                            case ANCHOR -> "请手持模板器/标记器右键【走廊地板】设定基准，潜行右键取消";
                            case SPAWN -> "请手持模板器/标记器依次右键【可站立地板】添加出生点，潜行右键结束";
                            default -> "请手持模板器/标记器右键目标方块放置标记，潜行右键取消";
                        };
                        p.displayClientMessage(Component.literal(hint), true);
                    }
                }
            }
        }
        TrainControl.reply(p, "Dismiss", new CompoundTag());
    }

    private void template(ServerPlayer p, Session s, String op, List<String> a) {
        String id = TrainTemplate.id(a.getFirst());
        data.yard.editable(id);
        TrainTemplate changed;
        if (op.startsWith("save")) {
            if (data.templates.containsKey(id)) throw new IllegalArgumentException("已有模板 " + id);
            TrainBox box = Workshop.selection(p).box();
            changed = op.equals("saveCar") ? TrainTemplate.car(id, box)
                    : new TrainTemplate(id, 1, box, null, List.of(), List.of(), scene(a));
        } else {
            TrainTemplate t = current(s, id);
            switch (op) {
                case "reselect" -> changed = t.reselect(Workshop.selection(p).box());
                case "copyTemplate" -> {
                    if (data.templates.containsKey(a.get(1))) throw new IllegalArgumentException("模板已存在");
                    changed = new TrainTemplate(a.get(1), 1, t.box(), t.anchor(), t.spawns(), t.markers(), t.scenery());
                }
                case "removeSpawn" -> {
                    var spawns = new ArrayList<>(t.spawns());
                    spawns.remove(Integer.parseInt(a.get(1)));
                    changed = t.edit(t.anchor(), spawns, t.markers());
                }
                case "clearAnchor" -> changed = t.edit(null, t.spawns(), t.markers());
                case "removePoint" -> {
                    var markers = new ArrayList<>(t.markers());
                    markers.remove(Integer.parseInt(a.get(1)));
                    changed = t.edit(t.anchor(), t.spawns(), markers);
                }
                case "scene" -> changed = t.scene(scene(a));
                case "sceneCenter" -> {
                    if (t.isCar()) throw new IllegalArgumentException("请选择景物模板");
                    TrainTemplate.Scenery sc = t.scenery();
                    changed = t.scene(new TrainTemplate.Scenery(sc.layer(), sc.baseY(), t.box().width() / 2,
                            sc.entry(), sc.exit(), sc.stopLine(), sc.side()));
                }
                case "deleteTemplate" -> {
                    var refs = data.references(id);
                    if (!refs.isEmpty()) throw new IllegalStateException("仍被引用 " + refs);
                    data.templates.remove(id);
                    s.focus = "";
                    s.health = List.of();
                    return;
                }
                default -> throw new IllegalArgumentException("未知模板操作");
            }
        }
        data.yard.editable(changed.name());
        changed.box().checkWorld(data.service.source(p.server.overworld()), changed.name());
        WorkshopFrame.checkSelection(data, changed.box());
        data.templates.put(changed.name(), changed);
        data.setDirty();
        s.templates = Map.copyOf(data.templates);
        focus(p, s, changed.name());
        if (op.startsWith("save") || op.equals("reselect")) {
            Workshop.mark(p, changed, Workshop.ToolMode.SELECT, null);
        }
    }

    private static TrainTemplate.Scenery scene(List<String> a) {
        return new TrainTemplate.Scenery(TrainTemplate.Layer.valueOf(a.get(1)),
                Integer.parseInt(a.get(2)), Integer.parseInt(a.get(3)), a.get(4), a.get(5),
                Integer.parseInt(a.get(6)), a.get(7).isEmpty() ? null : Direction.valueOf(a.get(7)));
    }

    /** A side elevation made from map colours plus a quick static health check. */
    private void focus(ServerPlayer p, Session s, String name) {
        TrainTemplate t = current(s, name);
        s.focus = name;
        s.thumbnail = new int[0];
        s.caption = "定位到原作后刷新缩略图";
        ServerLevel source = data.service.source(p.server.overworld());
        TrainBox box = t.box();
        var edition = data.yard.editions.get(name);
        if (edition == null && (!source.hasChunksAt(box.min(), box.max()) || box.volume() > 65_536)) {
            if (box.volume() > 65_536) s.caption = "大模板请使用世界预览";
            s.health = basicHealth(t, edition != null, box.volume() > 65_536);
            return;
        }
        int[] pixels = new int[box.length() * box.height()];
        for (BlockPos pos : box.positions()) {
            var block = edition == null ? source.getBlockState(pos) : edition.snapshot.getBlockState(box.local(pos));
            if (block.isAir()) continue;
            int x = pos.getX() - box.min().getX();
            int y = box.max().getY() - pos.getY();
            int colour = (edition == null ? block.getMapColor(source, pos) : block.getMapColor(edition.snapshot, box.local(pos))).col;
            pixels[x + y * box.length()] = 0xff000000 | (colour == 0 ? 0x9bced3 : colour);
        }
        s.thumbnail = pixels;
        s.caption = edition == null ? "工地侧视 · " + box.dimensions() : "审核副本 · " + edition.summary();
        s.health = inspect(source, t, edition);
    }

    private static List<String> basicHealth(TrainTemplate t, boolean readOnly, boolean tooLarge) {
        List<String> lines = new ArrayList<>();
        if (t.isCar()) {
            lines.add(t.anchor() != null ? "+已设地板基准 Y=" + t.anchor().getY() : "!未设地板基准（默认取最低非空气方块，含车轮）");
            lines.add(t.spawns().isEmpty() ? "-尚未设置出生点（上车和对局必需）" : "+已设 " + t.spawns().size() + " 个出生点");
        } else {
            var sc = t.scenery();
            lines.add("i接缝 [" + sc.entry() + " → " + sc.exit() + "] · 基准 Y=" + sc.baseY() + " · 中心 Z=" + sc.centerZ());
        }
        if (!readOnly) lines.add(tooLarge ? "i模板体积超过 65,536 格，请用“检查全部”完整体检" : "i定位到原建筑后可自动扫描方块体检");
        return List.copyOf(lines);
    }

    static List<String> inspect(ServerLevel source, TrainTemplate t, @Nullable YardBook.Edition edition) {
        List<String> lines = new ArrayList<>();
        TrainBox box = t.box();
        BlockGetter getter = edition == null ? source : edition.snapshot;
        if (t.isCar()) {
            lines.add(t.anchor() != null ? "+地板基准已设（局部 Y=" + t.anchor().getY() + "）" : "!未设地板基准（默认取最低方块，若有车轮建议点选走廊地板）");
            lines.add(t.spawns().isEmpty() ? "-尚未设置出生点（试车上车与对局必需）" : "+已设 " + t.spawns().size() + " 个出生点");
            int frontOpen = 0, rearOpen = 0, northDoors = 0, southDoors = 0, roomDoors = 0;
            boolean frontAny = false, rearAny = false;
            int len = box.length(), h = box.height(), w = box.width();
            for (int y = 0; y < h; y++) {
                for (int z = 0; z < w; z++) {
                    BlockPos frontLocal = new BlockPos(0, y, z);
                    BlockPos rearLocal = new BlockPos(len - 1, y, z);
                    BlockPos fQuery = edition == null ? box.world(frontLocal) : frontLocal;
                    BlockPos rQuery = edition == null ? box.world(rearLocal) : rearLocal;
                    if (!getter.getBlockState(fQuery).isAir()) frontAny = true;
                    if (!getter.getBlockState(rQuery).isAir()) rearAny = true;
                    if (y >= 1 && y < h - 1) {
                        if (TemplateSnapshot.safe(getter, fQuery)) frontOpen++;
                        if (TemplateSnapshot.safe(getter, rQuery)) rearOpen++;
                    }
                }
            }
            for (BlockPos pos : box.positions()) {
                BlockPos local = box.local(pos);
                BlockPos query = edition == null ? pos : local;
                BlockState state = getter.getBlockState(query);
                if (!(state.getBlock() instanceof SmallDoorBlock) || state.getValue(SmallDoorBlock.HALF) != DoubleBlockHalf.LOWER) continue;
                if (state.getBlock() instanceof TrainDoorBlock) {
                    Direction face = state.getValue(SmallDoorBlock.FACING);
                    if (face == Direction.NORTH && local.getZ() == 0) northDoors++;
                    else if (face == Direction.SOUTH && local.getZ() == w - 1) southDoors++;
                } else if (edition == null && source.getBlockEntity(pos) instanceof SmallDoorBlockEntity be && !be.getKeyName().isBlank()) {
                    roomDoors++;
                }
            }
            if (!frontAny) lines.add("!前端面 (-X) 全为空气，请勿多框空气以免无法与前节连通");
            if (!rearAny) lines.add("!后端面 (+X) 全为空气，请勿多框空气以免无法与后节连通");
            if (frontOpen > 0 && rearOpen > 0) lines.add("+端面通道：前端 " + frontOpen + " 处 · 后端 " + rearOpen + " 处");
            else if (rearOpen == 0 && frontOpen == 0) lines.add("-两端均无贯通口（至少需 1 格宽、2 格高净空及稳固地板）");
            else lines.add("!端面通道：前端 " + frontOpen + " 处 · 后端 " + rearOpen + " 处（车头可仅开后端，车尾可仅开前端）");
            if (northDoors > 0 || southDoors > 0) lines.add("+靠边列车外门：北侧 " + northDoors + " · 南侧 " + southDoors);
            else lines.add("!未检测到贴边列车外门（若要停靠站台上下车，请在 Z 最外侧放列车外门）");
            if (roomDoors > 0) lines.add("i客房锁门 " + roomDoors + " 扇");
        } else {
            TrainTemplate.Scenery sc = t.scenery();
            lines.add("i接缝 [" + sc.entry() + " → " + sc.exit() + "] · 基准 Y=" + sc.baseY() + " · 中心 Z=" + sc.centerZ());
            int intrude = 0, wrongSide = 0, nonAir = 0;
            Set<String> specialNames = new LinkedHashSet<>();
            for (BlockPos pos : box.positions()) {
                BlockPos local = box.local(pos);
                BlockPos query = edition == null ? pos : local;
                BlockState state = getter.getBlockState(query);
                if (state.isAir()) continue;
                nonAir++;
                int ry = local.getY() - sc.baseY();
                int rz = local.getZ() - sc.centerZ();
                // Standard 9-wide x 7-high train envelope: z in [-4, 4], y in [-2, 4] relative to floor Y=0.
                if (ry >= -2 && ry <= 4 && rz >= -4 && rz <= 4) intrude++;
                if ((sc.layer() == TrainTemplate.Layer.LEFT || sc.layer() == TrainTemplate.Layer.FAR_LEFT) && rz <= 4
                        || (sc.layer() == TrainTemplate.Layer.RIGHT || sc.layer() == TrainTemplate.Layer.FAR_RIGHT) && rz >= -4) {
                    wrongSide++;
                }
                if (!sc.station() && (state.getRenderShape() != RenderShape.MODEL || !state.getFluidState().isEmpty())
                        && specialNames.size() < 4) {
                    specialNames.add(state.getBlock().getName().getString());
                }
            }
            if (nonAir == 0) lines.add("-选区内全为空气，请先建造方块再使用");
            else {
                if (intrude > 0) lines.add("-有 " + intrude + " 格方块侵入标准车体净空（9×7），请移开方块或点选对齐基准");
                else lines.add("+未侵入标准车体净空（宽 9 高 7）");
                if (wrongSide > 0) lines.add("-有 " + wrongSide + " 格方块落在当前图层的相反侧，请核对图层与轨道中心 Z");
                if (!specialNames.isEmpty()) {
                    lines.add("!含特殊渲染或流体方块（普通窗景不显示流体与动态渲染）：" + String.join("、", specialNames));
                }
            }
            if (sc.station()) {
                int stop = sc.stopLine();
                if (stop < 0 || stop >= box.length()) {
                    lines.add("-停车线 X=" + stop + " 超出长度 0–" + (box.length() - 1));
                } else {
                    lines.add("+站台开门侧：" + (sc.side() == Direction.NORTH ? "北" : "南") + " · 停靠可用长度 " + (box.length() - stop) + " 格");
                }
                int expectedDelta = sc.side() == Direction.NORTH ? (box.width() - 1 - sc.centerZ()) - (-5) : (-sc.centerZ()) - 5;
                if (expectedDelta == 0) lines.add("+按 9 宽标准车厢计，站台边沿已紧贴车体");
                else lines.add("!按 9 宽标准车厢计，站台边沿偏离车体 " + Math.abs(expectedDelta) + " 格（请用“点选轨道中线”或调整中心 Z）");
            }
        }
        return List.copyOf(lines);
    }

    private void send(ServerPlayer p, Session s, boolean open) {
        if (!Workshop.allowed(p) || p.hasDisconnected()) return;
        var mine = owned(p.getUUID());
        PlanDraft d = mine.get(s.current);
        s.plans = Map.copyOf(data.plans);
        s.lines = Map.copyOf(data.routes);
        boolean focusChanged = !Objects.equals(s.templates.get(s.focus), data.templates.get(s.focus));
        s.templates = Map.copyOf(data.templates);
        if (!s.focus.isEmpty() && data.templates.containsKey(s.focus) && (focusChanged || (open && s.health.isEmpty()))) {
            focus(p, s, s.focus);
        }
        CompoundTag packet = new CompoundTag();
        packet.putBoolean("Open", open);
        packet.putBoolean("Professional", professional(p.getUUID()));
        packet.putBoolean("BoardedPreview", s.boardedPreview);
        packet.putString("Feet", p.blockPosition().toShortString());
        var back = data.returns.get(p.getUUID());
        packet.putBoolean("BackHome", back == null || back.dimension() == net.minecraft.world.level.Level.OVERWORLD);
        packet.putLong("Token", ++s.token);
        packet.putString("Status", s.result);
        packet.putBoolean("Failed", s.failed);
        packet.putBoolean("Busy", job != null && job.author.equals(p.getUUID()));
        packet.putString("Selected", data.selected);
        packet.putBoolean("Workshop", Workshop.is(p.level()));
        var frame = data.frames.get(p.getUUID());
        if (frame != null) packet.put("Frame", frame.interior().save());
        packet.putBoolean("Boarded", data.boarding.containsKey(p.getUUID()));
        packet.putString("Target", s.target);
        packet.putString("Name", s.current);
        packet.putBoolean("History", history.containsKey(s.current));
        packet.put("Report", TrainTags.strings(s.report.stream().limit(256).map(t -> t.substring(0, Math.min(t.length(), 512))).toList()));
        if (data.active != null) {
            TrainRun run = data.active;
            packet.putString("Live", run.plan.name() + " v" + run.plan.revision() + " · " + run.mode + " · " + run.phase());
            packet.putInt("Preview", run.mode == Journey.Mode.PREVIEW && run.journey.accessible() ? run.cars.size() : 0);
        }
        if (d != null) {
            packet.put("Draft", d.save());
            var changed = d.changedTemplates(data);
            packet.put("ChangedTemplates", TrainTags.strings(changed));
            boolean released = changed.isEmpty() && d.matchesRelease(data);
            packet.putBoolean("Released", released);
            if (released && p.level() == p.server.overworld()) {
                ServerLevel world = p.server.overworld();
                var currentMap = LaunchSetup.read(world, data);
                if (!currentMap.equals(s.map)) s.proposal = null;
                s.map = currentMap;
                var shownMap = s.proposal == null ? s.map : s.proposal;
                packet.putBoolean("Proposed", s.proposal != null);
                shownMap.describe(packet);
                try {
                    packet.putString("MapIssue", shownMap.problem(world, data, d.plan));
                } catch (IllegalStateException | IllegalArgumentException ex) {
                    packet.putString("MapIssue", TrainControl.message(ex));
                }
            }
            packet.putBoolean("CheckedAll", changed.isEmpty() && s.checkedAll);
            CompoundTag rooms = new CompoundTag();
            s.rooms.forEach(rooms::putInt);
            packet.put("Rooms", rooms);
            TrainPlan live = data.plans.get(d.plan.name());
            if (live != null) packet.put("Published", live.save());
            if (d.line != null) {
                packet.put("LineRefs", TrainTags.strings(data.plans.values().stream()
                        .filter(plan -> plan.route().equals(d.line.name())).map(TrainPlan::name).toList()));
            }
        }
        packet.put("Plans", TrainTags.strings(data.plans.keySet()));
        packet.put("Drafts", TrainTags.strings(mine.keySet()));
        packet.put("Routes", TrainTags.strings(data.routes.keySet()));
        Workshop.Selection selection = data.selections.get(p.getUUID());
        // A template preview also draws a box, but is not an unsaved selection.
        if (selection != null && !selection.template().isEmpty()) packet.putString("Viewing", selection.template());
        else if (selection != null && selection.second() != null) packet.put("Box", selection.box().save());
        else if (selection != null && selection.first() != null) packet.putString("FirstCorner", selection.first().toShortString());
        int carCount = 0, markedCarCount = 0, sceneryCount = 0;
        Set<String> seams = new LinkedHashSet<>();
        seams.add("open");
        seams.add("bore");
        for (TrainTemplate tmpl : data.templates.values()) {
            if (tmpl.isCar()) {
                carCount++;
                if (!tmpl.spawns().isEmpty()) markedCarCount++;
            } else {
                sceneryCount++;
                seams.add(tmpl.scenery().entry());
                seams.add(tmpl.scenery().exit());
            }
        }
        packet.putInt("CarCount", carCount);
        packet.putInt("MarkedCarCount", markedCarCount);
        packet.putInt("SceneryCount", sceneryCount);
        packet.put("Seams", TrainTags.strings(List.copyOf(seams)));
        int last = Math.max(0, (data.templates.size() - 1) / 64);
        s.page = Math.clamp(s.page, 0, last);
        packet.putInt("Page", s.page);
        packet.putInt("Last", last);
        var page = data.templates.values().stream().skip(s.page * 64L).limit(64).toList();
        var shown = new java.util.LinkedHashSet<>(page);
        if (data.templates.containsKey(s.focus)) shown.add(data.templates.get(s.focus));
        if (d != null) {
            for (String id : d.references()) if (data.templates.containsKey(id)) shown.add(data.templates.get(id));
        }
        packet.put("Library", TrainTags.strings(page.stream().map(TrainTemplate::name).toList()));
        packet.put("Templates", TrainTags.write(shown, t -> {
            CompoundTag box = t.box().save();
            box.putString("Name", t.name());
            box.putInt("Revision", t.revision());
            box.putInt("Places", t.spawns().size());
            var edition = data.yard.editions.get(t.name());
            if (edition != null) {
                box.putString("Author", edition.author);
                box.putIntArray("Allowed", edition.positions(s.current));
            }
            if (!t.isCar()) box.put("Scenery", t.scenery().save());
            return box;
        }));
        TrainTemplate t = data.templates.get(s.focus);
        if (t != null) {
            packet.put("Focus", t.save());
            var edition = data.yard.editions.get(s.focus);
            if (edition != null) packet.putString("Edition", edition.summary());
            packet.putIntArray("Image", s.thumbnail);
            packet.putString("Caption", s.caption);
            packet.put("Health", TrainTags.strings(s.health));
            packet.put("References", TrainTags.strings(data.references(s.focus)));
        }
        TrainControl.reply(p, "Editor", packet);
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        CompoundTag users = new CompoundTag();
        drafts.forEach((id, work) -> {
            if (!work.isEmpty()) users.put(id.toString(), TrainTags.write(work.values(), PlanDraft::save));
        });
        tag.put("Users", users);
        tag.put("Professional", TrainTags.write(professional, net.minecraft.nbt.NbtUtils::createUUID));
        tag.put("History", TrainTags.write(history.values(), record -> {
            CompoundTag old = record.plan.save();
            if (record.line != null) old.put("OldLine", record.line.save());
            old.put("Sources", sources(record.versions));
            return old;
        }));
        CompoundTag releases = new CompoundTag();
        releasedSources.forEach((name, versions) -> releases.put(name, sources(versions)));
        tag.put("Releases", releases);
        return tag;
    }

    private static CompoundTag sources(Map<String, Long> versions) {
        CompoundTag result = new CompoundTag();
        versions.forEach(result::putLong);
        return result;
    }

    private static Map<String, Long> versions(CompoundTag tag) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (String key : tag.getAllKeys()) result.put(key, tag.getLong(key));
        return result;
    }

    void load(CompoundTag tag) {
        tag.getList("Professional", net.minecraft.nbt.Tag.TAG_INT_ARRAY).forEach(id -> professional.add(net.minecraft.nbt.NbtUtils.loadUUID(id)));
        CompoundTag users = tag.getCompound("Users");
        for (String key : users.getAllKeys()) {
            Map<String, PlanDraft> mine = owned(UUID.fromString(key));
            for (PlanDraft draft : TrainTags.read(users, key, PlanDraft::load)) mine.put(draft.plan.name(), draft);
        }
        for (CompoundTag old : TrainTags.read(tag, "History", t -> t)) {
            TrainPlan plan = TrainPlan.load(old);
            history.put(plan.name(), new Archive(plan, old.contains("OldLine") ? RoutePlan.load(old.getCompound("OldLine")) : null,
                    versions(old.getCompound("Sources"))));
        }
        CompoundTag releases = tag.getCompound("Releases");
        for (String key : releases.getAllKeys()) releasedSources.put(key, versions(releases.getCompound(key)));
    }
}
