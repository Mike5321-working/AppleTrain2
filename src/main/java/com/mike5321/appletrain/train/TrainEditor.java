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
        Map<String, TrainPlan> plans = Map.of(), npcPlans = Map.of();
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
                    TrainPlan activePlan = d != null && d.matchesRelease(data)
                            ? d.plan : (!data.selected.isEmpty() ? data.plans.get(data.selected) : null);
                    if (activePlan == null) throw new IllegalStateException("请先发布并选定列车方案，或点击「一键初始化体验环境」");
                    LaunchSetup currentMap = LaunchSetup.read(world, data);
                    if (s.map != null && !currentMap.equals(s.map)) {
                        s.proposal = null;
                        throw new IllegalStateException("其他管理员已更改地图设置，请重新核对");
                    }
                    s.map = currentMap;
                    if (op.equals("mapPreview")) {
                        s.proposal = LaunchSetup.suggest(data, activePlan, p.blockPosition(), p.getYRot());
                        s.result = "已预览推荐范围，尚未修改地图";
                    } else if (op.equals("mapApply")) {
                        if (s.proposal == null || !activePlan.name().equals(s.proposal.selected()))
                            throw new IllegalStateException("请先预览地图设置");
                        if (world.getData(ModAttachments.AUTO_START).isAutoStartActive())
                            throw new IllegalStateException("请先关闭自动开局，以免换图时触发倒计时");
                        s.proposal.apply(world, data, activePlan);
                        s.proposal = null;
                        TrainNetwork.arenaGuide(p, data, activePlan, null, 20 * 30);
                        s.result = "✓ 地图已保存，下一局使用 " + activePlan.name();
                    } else {
                        s.map.start(world, data, activePlan, args);
                        s.result = "正在检查和拼装列车，请留在准备区等待上车…";
                    }
                }
                case "quickInit" -> {
                    if (p.level() != world) throw new IllegalStateException("请先返回主世界大厅平地再执行一键初始化");
                    quickInit(p, s, world);
                }
                case "syncPlayArea" -> {
                    if (p.level() != world) throw new IllegalStateException("请先回到主世界");
                    LaunchSetup.idle(world);
                    TrainPlan activePlan = !data.selected.isEmpty() ? data.plans.get(data.selected)
                            : (d != null && d.matchesRelease(data) ? d.plan : null);
                    if (activePlan == null) throw new IllegalStateException("请先发布并选定列车方案");
                    LaunchSetup.syncArenaForPlan(world, data, activePlan);
                    s.proposal = null;
                    TrainNetwork.arenaGuide(p, data, activePlan, null, 20 * 30);
                    s.result = "✓ 已按列车 " + activePlan.name() + " 自动同步活动区与旁观点";
                }
                case "selectPublished" -> {
                    LaunchSetup.idle(world);
                    String name = args.getFirst();
                    TrainPlan chosen = data.plan(name);
                    data.selected = chosen.name();
                    if (!mine.containsKey(name)) mine.put(name, PlanDraft.open(data, name));
                    mine.putFirst(name, mine.get(name));
                    s.current = name;
                    s.reset();
                    LaunchSetup.syncArenaForPlan(world, data, chosen);
                    TrainNetwork.arenaGuide(p, data, chosen, null, 20 * 20);
                    s.result = "✓ 已选定列车 " + name + " 并自动同步活动区";
                }
                case "readyToAdventure" -> {
                    if (p.level() != world) throw new IllegalStateException("请先回到主世界");
                    LaunchSetup.idle(world);
                    if (world.getData(ModAttachments.AUTO_START).isAutoStartActive())
                        throw new IllegalStateException("请先关闭自动开局，以免切模式后立即触发倒计时");
                    var readyBox = world.getData(ModAttachments.MAP_VARIABLES).getReadyArea();
                    int switched = 0;
                    for (ServerPlayer candidate : world.players()) {
                        if (candidate.isCreative() && readyBox.contains(candidate.position())) {
                            candidate.setGameMode(net.minecraft.world.level.GameType.ADVENTURE);
                            candidate.displayClientMessage(Component.literal("管理员已将你切换为冒险模式，已计入准备人数"), true);
                            switched++;
                        }
                    }
                    if (switched == 0) throw new IllegalStateException("准备区内没有处于创造模式的玩家");
                    s.result = "✓ 已将准备区内 " + switched + " 名创造玩家切换为冒险模式";
                }
                case "giveWand" -> {
                    String wantMode = args.isEmpty() ? "" : args.getFirst();
                    giveWandMode(p, wantMode);
                    return;
                }
                case "showArena" -> {
                    if (p.level() != world) throw new IllegalStateException("请先回到主世界查看场地线框");
                    TrainNetwork.arenaGuide(p, data, activePlanFor(p), data.arenaFirstCorner.get(owner), 20 * 30);
                    TrainControl.reply(p, "Dismiss", new CompoundTag());
                    return;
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
                    if (p.level() != world || !p.isCreative())
                        throw new IllegalStateException("请先回到主世界并使用创造模式");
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
                case "npcNew", "npcAppend", "npcMove", "npcDelete", "npcTest" -> {
                    String name = TrainTemplate.id(args.getFirst());
                    TrainPlan prior = data.npcPlans.get(name);
                    if (!Objects.equals(prior, s.npcPlans.get(name))) throw new IllegalStateException("NPC 编组已更改，请重新确认");
                    if (op.equals("npcNew")) {
                        if (prior != null) throw new IllegalArgumentException("已有同名 NPC 列车");
                        prior = new TrainPlan(name, 0, BlockPos.ZERO, List.of(), "");
                    } else if (prior == null) throw new IllegalArgumentException("没有 NPC 列车 " + name);
                    if (op.equals("npcTest")) {
                        if (p.level() != world || data.active == null || !data.active.id.toString().equals(args.get(1)))
                            throw new IllegalStateException("请在主世界确认当前行程");
                        data.service.side.trigger(world, prior);
                        s.result = "正在随机匹配对接方块，请查看接驳状态";
                    } else if (op.equals("npcDelete")) {
                        data.npcPlans.remove(name);
                        s.result = "已删除 NPC 编组，车厢模板保留";
                    } else {
                        TrainPlan next;
                        if (op.equals("npcMove")) {
                            next = prior.move(Integer.parseInt(args.get(1)), Integer.parseInt(args.get(2)));
                        } else {
                            String car = args.get(1);
                            if (!data.template(car, true).equals(s.templates.get(car)))
                                throw new IllegalStateException("请选择有效的建造区模板");
                            next = prior.set(prior.slots().size() + 1, List.of(car));
                        }
                        Docking.formation(data, next, 0);
                        data.npcPlans.put(name, next);
                        s.result = "已保存 NPC 列车 " + name + " · " + next.slots().size() + " 节";
                    }
                }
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
                        "anchor", "spawn", "marker" -> {
                    executeInWorld(p, s, op, args);
                    return;
                }
                case "saveCar", "reselect", "copyTemplate", "removeSpawn", "removePoint",
                        "clearAnchor", "deleteTemplate" -> {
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
                case "check", "seams", "publish", "publishAndSelect" -> {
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
                    LaunchSetup.syncArenaForPlan(world, data, data.plan(s.current));
                    s.result = "✓ 下一局使用 " + s.current + "（活动区已同步）";
                }
                default -> {
                    require(d);
                    d.edit(data, op, args);
                    s.reset();
                }
            }
            data.setDirty();
        } catch (RuntimeException e) {
            problem(s, e);
        }
        TrainConsole.refreshStatus(p, data);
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
            boolean publishing = task.operation.equals("publish") || task.operation.equals("publishAndSelect");
            Map<String, Long> versions = task.assembly.versions();
            List<String> changes = versions.keySet().stream().filter(k -> task.expected.containsKey(k)
                    && !Objects.equals(versions.get(k), task.expected.get(k))).toList();
            if (!partial) {
                s.rooms = task.assembly.rooms();
                s.checked = versions;
            }
            if (!changes.isEmpty()) {
                task.report.add("原作与上次记录不同 " + changes);
                if (publishing) throw new IllegalStateException("原建筑发生变化，请核对 "
                        + String.join("、", changes) + "，点「检查全部」后再发布");
            }
            if (partial) {
                s.result = "相邻接缝检查通过 · 未检查整列、线路与场地";
            } else if (publishing) {
                publish(task.draft, versions);
                PlanDraft fresh = PlanDraft.open(data, s.current);
                fresh.seed = task.draft.seed;
                fresh.picks.putAll(task.draft.picks);
                owned(task.author).put(s.current, fresh);
                if (task.operation.equals("publishAndSelect")) {
                    boolean idle = world.getData(ModAttachments.GAME_STATE).getGameStatus() == com.mike5321.appletrain.state.world.GameState.GameStatus.INACTIVE
                            && !TrainService.occupied(world);
                    if (idle) {
                        data.selected = s.current;
                        LaunchSetup.syncArenaForPlan(world, data, fresh.plan);
                        data.setDirty();
                        if (player.level() == world) {
                            TrainNetwork.arenaGuide(player, data, fresh.plan, null, 20 * 20);
                        }
                        s.result = "✓ 已发布并选定 " + s.current + " v" + fresh.plan.revision() + "，活动区已自动同步";
                    } else {
                        s.result = "已发布 " + s.current + " v" + fresh.plan.revision() + "（当前行程结束后请选为下一局）";
                    }
                } else {
                    s.result = "已发布 " + s.current + " v" + fresh.plan.revision() + " · 当前行程保持原版";
                }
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
        if (template == null || !template.isCar() || !template.equals(s.templates.get(name))) {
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

    @Nullable TrainPlan activePlanFor(ServerPlayer p) {
        if (!data.selected.isEmpty() && data.plans.containsKey(data.selected)) {
            return data.plans.get(data.selected);
        }
        Session s = sessions.get(p.getUUID());
        if (s != null && !s.current.isEmpty()) {
            PlanDraft draft = owned(p.getUUID()).get(s.current);
            if (draft != null) return draft.plan;
        }
        return data.plans.isEmpty() ? null : data.plans.values().iterator().next();
    }

    TrainPlan setOriginFromWand(ServerPlayer p, BlockPos origin) {
        ServerLevel world = p.server.overworld();
        new TrainBox(origin, origin).checkWorld(world, "origin");
        TrainPlan target = activePlanFor(p);
        if (target == null) {
            throw new IllegalStateException("尚无列车方案。请先打开【列车总控台】新建列车或点击「一键初始化体验环境」");
        }
        TrainPlan updated = target;
        if (data.plans.containsKey(target.name())) {
            TrainPlan pub = data.plans.get(target.name());
            updated = new TrainPlan(pub.name(), pub.revision() + 1, origin, pub.slots(), pub.route());
            data.plans.put(updated.name(), updated);
        }
        PlanDraft draft = owned(p.getUUID()).get(target.name());
        if (draft != null) {
            draft.plan = new TrainPlan(draft.plan.name(), draft.plan.revision(), origin, draft.plan.slots(), draft.plan.route());
            if (!data.plans.containsKey(target.name())) updated = draft.plan;
        }
        data.setDirty();
        return updated;
    }

    private void quickInit(ServerPlayer p, Session s, ServerLevel world) {
        LaunchSetup.idle(world);
        if (world.getData(ModAttachments.AUTO_START).isAutoStartActive()) {
            world.getData(ModAttachments.AUTO_START).setStartTime(0);
        }
        BlockPos lobby = findSafeLobbyFloor(world, p.blockPosition());
        if (lobby == null) {
            throw new IllegalStateException("请先站到稳固平地上（脚下有方块、头顶留 2 格空气）再执行一键初始化");
        }
        TrainPlan chosenPlan;
        if (data.plans.isEmpty()) {
            ServerLevel workshop = data.service.source(world);
            String headId = uniqueName("starter_head", data.templates.keySet());
            String coachId = uniqueName("starter_coach", data.templates.keySet());
            String planId = uniqueName("starter_train", data.plans.keySet());
            WorkshopGuide.buildInLevel(workshop, data, new BlockPos(0, 80, 0), "car", headId, 16, true);
            WorkshopGuide.buildInLevel(workshop, data, new BlockPos(24, 80, 0), "car", coachId, 16, true);
            BlockPos origin = findClearOverworldOrigin(world, lobby, 32, 7, 9);
            chosenPlan = new TrainPlan(planId, 1, origin, List.of(
                    new TrainPlan.Slot(List.of(headId)),
                    new TrainPlan.Slot(List.of(coachId))), "");
            install(chosenPlan, null, Map.of());
            data.selected = chosenPlan.name();
            var mine = owned(p.getUUID());
            mine.putFirst(planId, PlanDraft.open(data, planId));
            s.current = planId;
            s.reset();
        } else {
            String pickName = !data.selected.isEmpty() && data.plans.containsKey(data.selected)
                    ? data.selected
                    : (!s.current.isEmpty() && data.plans.containsKey(s.current) ? s.current : data.plans.keySet().iterator().next());
            data.selected = pickName;
            chosenPlan = data.plan(pickName);
            var mine = owned(p.getUUID());
            if (!mine.containsKey(pickName)) mine.putFirst(pickName, PlanDraft.open(data, pickName));
            s.current = pickName;
        }
        LaunchSetup.syncArenaForPlan(world, data, chosenPlan);
        var map = world.getData(ModAttachments.MAP_VARIABLES);
        var playArea = map.getPlayArea();
        if (playArea.contains(net.minecraft.world.phys.Vec3.atBottomCenterOf(lobby))) {
            // Shift the train origin safely above the lobby if an existing plan overlapped the player's ground.
            BlockPos shifted = findClearOverworldOrigin(world, lobby, 32, 7, 9);
            chosenPlan = new TrainPlan(chosenPlan.name(), chosenPlan.revision() + 1, shifted, chosenPlan.slots(), chosenPlan.route());
            data.plans.put(chosenPlan.name(), chosenPlan);
            LaunchSetup.syncArenaForPlan(world, data, chosenPlan);
            playArea = map.getPlayArea();
        }
        map.setSpawnPos(new com.mike5321.appletrain.state.world.MapVariablesState.PosWithOrientation(
                net.minecraft.world.phys.Vec3.atBottomCenterOf(lobby), p.getYRot(), 0));
        net.minecraft.world.phys.AABB readyZone = pickNonOverlappingReadyZone(lobby, playArea);
        map.setReadyArea(readyZone);
        data.setDirty();
        s.proposal = null;
        ensureWand(p, com.mike5321.appletrain.item.TrainToolItem.MODE_READY_AREA);
        TrainNetwork.arenaGuide(p, data, chosenPlan, null, 20 * 30);
        s.result = "✓ 一键初始化完成！列车 " + chosenPlan.name() + " 与大厅/准备区已就绪，现在可直接试车或开单人测试局";
    }

    private static String uniqueName(String base, Set<String> existing) {
        if (!existing.contains(base)) return base;
        for (int i = 2; i < 999; i++) {
            String candidate = base + "_" + i;
            if (!existing.contains(candidate)) return candidate;
        }
        return base + "_" + System.currentTimeMillis() % 1000;
    }

    private static @Nullable BlockPos findSafeLobbyFloor(ServerLevel world, BlockPos around) {
        if (TemplateSnapshot.safe(world, around)) return around.immutable();
        // If flying in creative, drop straight down to solid ground.
        for (int dy = 1; dy <= 24; dy++) {
            BlockPos below = around.below(dy);
            if (!world.isInWorldBounds(below)) break;
            if (TemplateSnapshot.safe(world, below)) return below.immutable();
        }
        for (BlockPos candidate : BlockPos.withinManhattan(around, 4, 4, 4)) {
            if (world.isInWorldBounds(candidate) && TemplateSnapshot.safe(world, candidate)) return candidate.immutable();
        }
        return null;
    }

    private static BlockPos findClearOverworldOrigin(ServerLevel world, BlockPos lobby, int length, int height, int width) {
        int baseY = Math.max(lobby.getY() + 24, 100);
        int maxY = world.getMaxBuildHeight() - height - 6;
        int halfW = width / 2;
        for (int y = baseY; y <= maxY; y += 8) {
            BlockPos origin = new BlockPos(lobby.getX(), y, lobby.getZ() + 20);
            TrainBox check = new TrainBox(origin.offset(0, -2, -halfW), origin.offset(length - 1, height - 2, halfW));
            if (!world.isInWorldBounds(check.min()) || !world.isInWorldBounds(check.max())) continue;
            boolean clear = true;
            for (BlockPos pos : check.positions()) {
                if (!world.getBlockState(pos).isAir()) {
                    clear = false;
                    break;
                }
            }
            if (clear) return origin;
        }
        return new BlockPos(lobby.getX(), Math.min(baseY, maxY), lobby.getZ() + 20);
    }

    private static net.minecraft.world.phys.AABB pickNonOverlappingReadyZone(BlockPos lobby, net.minecraft.world.phys.AABB playArea) {
        Direction[] dirs = {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH};
        for (Direction d : dirs) {
            BlockPos centre = lobby.relative(d, 4);
            var candidate = net.minecraft.world.phys.AABB.encapsulatingFullBlocks(centre.offset(-2, 0, -2), centre.offset(2, 3, 2));
            if (!playArea.intersects(candidate)) return candidate;
        }
        BlockPos fallback = lobby.east(4);
        return net.minecraft.world.phys.AABB.encapsulatingFullBlocks(fallback.offset(-2, 0, -2), fallback.offset(2, 3, 2));
    }

    static ItemStack ensureWand(ServerPlayer p, @Nullable String overworldMode) {
        ItemStack found = ItemStack.EMPTY;
        if (ModItems.isTrainWand(p.getMainHandItem())) found = p.getMainHandItem();
        else if (ModItems.isTrainWand(p.getOffhandItem())) found = p.getOffhandItem();
        else {
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack candidate = p.getInventory().getItem(i);
                if (ModItems.isTrainWand(candidate)) {
                    found = candidate;
                    break;
                }
            }
        }
        if (found.isEmpty()) {
            found = new ItemStack(ModItems.TRAIN_WAND.get());
            if (!p.addItem(found)) {
                p.sendSystemMessage(Component.literal("背包已满，请腾出一格后从创造分页【列车与创作工具】领取【场地与车厢标定杖】。"));
                return ItemStack.EMPTY;
            }
        }
        if (overworldMode != null && !overworldMode.isEmpty()) {
            com.mike5321.appletrain.item.TrainToolItem.setOverworldMode(found, overworldMode);
        }
        return found;
    }

    private void giveWandMode(ServerPlayer p, String wantMode) {
        if (Workshop.is(p.level())) {
            ensureWand(p, null);
            Workshop.ToolMode wm = switch (wantMode) {
                case "anchor" -> Workshop.ToolMode.ANCHOR;
                case "spawn" -> Workshop.ToolMode.SPAWN;
                case "marker" -> Workshop.ToolMode.MARKER;
                default -> Workshop.ToolMode.SELECT;
            };
            Workshop.select(p, new Workshop.Selection(null, null, wm, "", 0, null));
            p.displayClientMessage(Component.literal("工地标定杖已切换为【" + Workshop.workshopModeLabel(wm) + "】"), true);
        } else {
            String owMode = switch (wantMode) {
                case com.mike5321.appletrain.item.TrainToolItem.MODE_LOBBY -> com.mike5321.appletrain.item.TrainToolItem.MODE_LOBBY;
                case com.mike5321.appletrain.item.TrainToolItem.MODE_TRAIN_ORIGIN -> com.mike5321.appletrain.item.TrainToolItem.MODE_TRAIN_ORIGIN;
                default -> com.mike5321.appletrain.item.TrainToolItem.MODE_READY_AREA;
            };
            ensureWand(p, owMode);
            data.arenaFirstCorner.remove(p.getUUID());
            TrainNetwork.arenaGuide(p, data, activePlanFor(p), null, 20 * 30);
            p.displayClientMessage(Component.literal("标定杖已切换为【" + Workshop.overworldModeLabel(owMode) + "】· 潜行+滚轮可切模式"), true);
        }
        TrainControl.reply(p, "Dismiss", new CompoundTag());
    }

    private void executeInWorld(ServerPlayer p, Session s, String op, List<String> a) {
        switch (op) {
            case "enter" -> {
                Workshop.enter(p);
                ensureWand(p, null);
                p.sendSystemMessage(Component.literal("已进入建造世界 · 手持【场地与车厢标定杖】右键方块选两角，右键空气打开总控台。"));
            }
            case "return" -> Workshop.leave(p);
            case "tool" -> {
                Workshop.selection(p);
                if (ensureWand(p, null).isEmpty()) throw new IllegalStateException("背包已满");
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
                    ensureWand(p, null);
                    Workshop.locate(p, t, pos);
                } else {
                    Workshop.selection(p);
                    ensureWand(p, null);
                    if (!t.isCar()) throw new IllegalArgumentException("请选择车厢");
                    {
                        Workshop.ToolMode mode = op.equals("anchor") ? Workshop.ToolMode.ANCHOR :
                                op.equals("spawn") ? Workshop.ToolMode.SPAWN : Workshop.ToolMode.MARKER;
                        TrainTemplate.Marker marker = mode != Workshop.ToolMode.MARKER ? null : new TrainTemplate.Marker(
                                a.get(1), TrainTemplate.Purpose.valueOf(a.get(2)), BlockPos.ZERO, Direction.valueOf(a.get(3)),
                                Integer.parseInt(a.get(4)), Integer.parseInt(a.get(5)), Integer.parseInt(a.get(6)));
                        Workshop.mark(p, t, mode, marker);
                        String hint = switch (mode) {
                            case ANCHOR -> "请手持标定杖右键【走廊地板】设定基准，潜行右键取消";
                            case SPAWN -> "请手持标定杖依次右键【可站立地板】添加出生点，潜行右键结束";
                            default -> "请手持标定杖右键目标方块放置标记，潜行右键取消";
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
        TrainTemplate changed;
        if (op.startsWith("save")) {
            if (data.templates.containsKey(id)) throw new IllegalArgumentException("已有模板 " + id);
            TrainBox box = Workshop.selection(p).box();
            changed = TrainTemplate.car(id, box);
        } else {
            TrainTemplate t = current(s, id);
            if (!t.isCar()) throw new IllegalArgumentException("请选择车厢");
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

    private void focus(ServerPlayer p, Session s, String name) {
        TrainTemplate t = current(s, name);
        s.focus = name;
        s.thumbnail = new int[0];
        s.caption = "定位到原作后刷新缩略图";
        ServerLevel source = data.service.source(p.server.overworld());
        TrainBox box = t.box();
        if (!source.hasChunksAt(box.min(), box.max()) || box.volume() > 65_536) {
            if (box.volume() > 65_536) s.caption = "大模板请使用世界预览";
            s.health = basicHealth(t, box.volume() > 65_536);
            return;
        }
        int[] pixels = new int[box.length() * box.height()];
        for (BlockPos pos : box.positions()) {
            var block = source.getBlockState(pos);
            if (block.isAir()) continue;
            int x = pos.getX() - box.min().getX();
            int y = box.max().getY() - pos.getY();
            int colour = block.getMapColor(source, pos).col;
            pixels[x + y * box.length()] = 0xff000000 | (colour == 0 ? 0x9bced3 : colour);
        }
        s.thumbnail = pixels;
        s.caption = "工地侧视 · " + box.dimensions();
        s.health = inspect(source, t);
    }

    private static List<String> basicHealth(TrainTemplate t, boolean tooLarge) {
        List<String> lines = new ArrayList<>();
        if (t.isCar()) {
            lines.add(t.anchor() != null ? "+已设地板基准 Y=" + t.anchor().getY() : "!未设地板基准（默认取最低非空气方块，含车轮）");
            lines.add(t.spawns().isEmpty() ? "-尚未设置出生点（上车和对局必需）" : "+已设 " + t.spawns().size() + " 个出生点");
        }
        lines.add(tooLarge ? "i模板体积超过 65,536 格，请用“检查全部”完整体检" : "i定位到原建筑后可自动扫描方块体检");
        return List.copyOf(lines);
    }

    static List<String> inspect(ServerLevel source, TrainTemplate t) {
        List<String> lines = new ArrayList<>();
        TrainBox box = t.box();
        if (t.isCar()) {
            lines.add(t.anchor() != null ? "+地板基准已设（局部 Y=" + t.anchor().getY() + "）" : "!未设地板基准（默认取最低方块，若有车轮建议点选走廊地板）");
            lines.add(t.spawns().isEmpty() ? "-尚未设置出生点（试车上车与对局必需）" : "+已设 " + t.spawns().size() + " 个出生点");
            int frontOpen = 0, rearOpen = 0, northDoors = 0, southDoors = 0, roomDoors = 0;
            boolean frontAny = false, rearAny = false;
            int len = box.length(), h = box.height(), w = box.width();
            for (int y = 0; y < h; y++) {
                for (int z = 0; z < w; z++) {
                    BlockPos fQuery = box.world(new BlockPos(0, y, z));
                    BlockPos rQuery = box.world(new BlockPos(len - 1, y, z));
                    if (!source.getBlockState(fQuery).isAir()) frontAny = true;
                    if (!source.getBlockState(rQuery).isAir()) rearAny = true;
                    if (y >= 1 && y < h - 1) {
                        if (TemplateSnapshot.safe(source, fQuery)) frontOpen++;
                        if (TemplateSnapshot.safe(source, rQuery)) rearOpen++;
                    }
                }
            }
            for (BlockPos pos : box.positions()) {
                BlockPos local = box.local(pos);
                BlockState state = source.getBlockState(pos);
                if (!(state.getBlock() instanceof SmallDoorBlock) || state.getValue(SmallDoorBlock.HALF) != DoubleBlockHalf.LOWER) continue;
                if (state.getBlock() instanceof TrainDoorBlock) {
                    Direction face = state.getValue(SmallDoorBlock.FACING);
                    if (face == Direction.NORTH && local.getZ() == 0) northDoors++;
                    else if (face == Direction.SOUTH && local.getZ() == w - 1) southDoors++;
                } else if (source.getBlockEntity(pos) instanceof SmallDoorBlockEntity be && !be.getKeyName().isBlank()) {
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
        }
        return List.copyOf(lines);
    }

    private void send(ServerPlayer p, Session s, boolean open) {
        if (!Workshop.allowed(p) || p.hasDisconnected()) return;
        var mine = owned(p.getUUID());
        PlanDraft d = mine.get(s.current);
        s.plans = Map.copyOf(data.plans);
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
        if (p.level() == p.server.overworld()) {
            ServerLevel world = p.server.overworld();
            var currentMap = LaunchSetup.read(world, data);
            if (!currentMap.equals(s.map)) s.proposal = null;
            s.map = currentMap;
            var shownMap = s.proposal == null ? s.map : s.proposal;
            packet.putBoolean("Proposed", s.proposal != null);
            TrainPlan activePlan = !data.selected.isEmpty() ? data.plans.get(data.selected)
                    : (d != null && d.matchesRelease(data) ? d.plan : null);
            shownMap.writeChecklist(world, data, activePlan, packet);
            if (activePlan != null) {
                packet.putString("ActivePlanName", activePlan.name());
                packet.putString("ActivePlanOrigin", activePlan.origin().toShortString());
                try {
                    packet.putString("MapIssue", shownMap.problem(world, data, activePlan));
                } catch (IllegalStateException | IllegalArgumentException ex) {
                    packet.putString("MapIssue", TrainControl.message(ex));
                }
            }
        }
        if (d != null) {
            packet.put("Draft", d.save());
            var changed = d.changedTemplates(data);
            packet.put("ChangedTemplates", TrainTags.strings(changed));
            boolean released = changed.isEmpty() && d.matchesRelease(data);
            packet.putBoolean("Released", released);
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
        s.npcPlans = Map.copyOf(data.npcPlans);
        packet.put("NpcPlans", TrainTags.write(data.npcPlans.values(), TrainPlan::save));
        packet.put("Plans", TrainTags.strings(data.plans.keySet()));
        packet.put("Drafts", TrainTags.strings(mine.keySet()));
        Workshop.Selection selection = data.selections.get(p.getUUID());
        // A template preview also draws a box, but is not an unsaved selection.
        if (selection != null && !selection.template().isEmpty()) packet.putString("Viewing", selection.template());
        else if (selection != null && selection.second() != null) packet.put("Box", selection.box().save());
        else if (selection != null && selection.first() != null) packet.putString("FirstCorner", selection.first().toShortString());
        var cars = data.templates.values().stream().filter(TrainTemplate::isCar).toList();
        packet.putInt("CarCount", cars.size());
        packet.putInt("MarkedCarCount", (int) cars.stream().filter(t -> !t.spawns().isEmpty()).count());
        int last = Math.max(0, (cars.size() - 1) / 64);
        s.page = Math.clamp(s.page, 0, last);
        packet.putInt("Page", s.page);
        packet.putInt("Last", last);
        var page = cars.stream().skip(s.page * 64L).limit(64).toList();
        var shown = new java.util.LinkedHashSet<>(page);
        if (data.templates.containsKey(s.focus)) shown.add(data.templates.get(s.focus));
        if (d != null) {
            for (String id : d.references()) if (data.templates.containsKey(id)) shown.add(data.templates.get(id));
        }
        shown.removeIf(t -> !t.isCar());
        packet.put("Library", TrainTags.strings(page.stream().map(TrainTemplate::name).toList()));
        packet.put("Templates", TrainTags.write(shown, t -> {
            CompoundTag box = t.box().save();
            box.putString("Name", t.name());
            box.putInt("Revision", t.revision());
            box.putInt("Places", t.spawns().size());
            return box;
        }));
        TrainTemplate t = data.templates.get(s.focus);
        if (t != null) {
            packet.put("Focus", t.save());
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
            for (PlanDraft draft : TrainTags.read(users, key, PlanDraft::load)) {
                if (draft.line != null) draft.line = draft.line.migrate(data.templates);
                if (draft.baseLine != null) draft.baseLine = draft.baseLine.migrate(data.templates);
                draft.watched.keySet().retainAll(draft.references());
                mine.put(draft.plan.name(), draft);
            }
        }
        for (CompoundTag old : TrainTags.read(tag, "History", t -> t)) {
            TrainPlan plan = TrainPlan.load(old);
            history.put(plan.name(), new Archive(plan, old.contains("OldLine") ? RoutePlan.load(old.getCompound("OldLine")).migrate(data.templates) : null,
                    versions(old.getCompound("Sources"))));
        }
        CompoundTag releases = tag.getCompound("Releases");
        for (String key : releases.getAllKeys()) releasedSources.put(key, versions(releases.getCompound(key)));
    }
}
