package com.mike5321.appletrain.train;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Server-side editor. A view is disposable, a draft is private SavedData, a release is the command catalogue. */
final class TrainEditor {
    private final TrainData data;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Map<String, PlanDraft>> drafts = new LinkedHashMap<>();
    private final Map<String, Archive> history = new LinkedHashMap<>();
    private final Map<String, Map<String, Long>> releasedSources = new LinkedHashMap<>();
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
        String result = "";
        boolean failed;
        int[] thumbnail = new int[0];
        String caption = "";
        String target = "";
        @Nullable BlockPos targetBlock;
        void reset() {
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

    private Map<String, PlanDraft> owned(UUID id) {
        return drafts.computeIfAbsent(id, unused -> new LinkedHashMap<>());
    }

    void open(ServerPlayer player) {
        if (!Workshop.allowed(player) || !data.available()) return;
        Session s = sessions.computeIfAbsent(player.getUUID(), unused -> new Session());
        var mine = owned(player.getUUID());
        if (s.current.isEmpty() && !mine.isEmpty()) s.current = mine.keySet().iterator().next();
        if (s.current.isEmpty() && !data.plans.isEmpty()) {
            s.current = data.plans.keySet().iterator().next();
            mine.put(s.current, PlanDraft.open(data, s.current));
            s.checked = releasedSources.getOrDefault(s.current, Map.of());
            data.setDirty();
        }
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
                case "library" -> s.page = Math.clamp(Integer.parseInt(args.getFirst()), 0, data.templates.size() / 64);
                case "focus" -> focus(p, s, args.getFirst());
                case "enter", "return", "tool", "board", "leave", "locate", "locateFault", "anchor", "spawn", "marker" -> {
                    executeInWorld(p, s, op, args);
                    return;
                }
                case "saveCar", "saveScene", "reselect", "copyTemplate", "removeSpawn", "removePoint",
                        "clearAnchor", "scene", "deleteTemplate" -> {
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
                    mine.put(name, created);
                    s.current = name;
                    s.reset();
                }
                case "load", "reload" -> {
                    String name = args.getFirst();
                    if (!mine.containsKey(name) && mine.size() >= 64) throw new IllegalStateException("草稿已满");
                    if (!mine.containsKey(name) || op.equals("reload")) {
                        if (!Objects.equals(data.plans.get(name), s.plans.get(name))) throw new IllegalStateException("方案又有更新，请确认");
                        mine.put(name, PlanDraft.open(data, name));
                    }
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
                    data.service.preview(world, d.release(), d.line, d.seed, d.picks, m -> progress(p, m));
                }
                case "retract" -> {
                    data.service.end(world, Journey.Mode.PREVIEW);
                    s.result = "正在回收预览";
                }
                case "select" -> {
                    require(d);
                    d.validate(data);
                    if (d.base == null || !d.base.equals(d.plan) || !Objects.equals(d.baseLine, d.line)) {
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
                    d.edit(data, op, args);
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
                if (task.operation.equals("publish")) throw new IllegalStateException("原作有改建 " + changes + "，请查看差异后再发布");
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

    private void executeInWorld(ServerPlayer p, Session s, String op, List<String> a) {
        switch (op) {
            case "enter" -> Workshop.enter(p);
            case "return" -> Workshop.leave(p);
            case "tool" -> {
                Workshop.selection(p);
                if (!p.getInventory().contains(stack -> stack.is(ModItems.TRAIN_CONTROLLER))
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
                    Workshop.locate(p, t, pos);
                } else {
                    Workshop.selection(p);
                    if (!p.isHolding(ModItems.TRAIN_CONTROLLER.get())) throw new IllegalStateException("请先手持控制器");
                    if (!t.isCar() && !op.equals("marker")) throw new IllegalArgumentException("请选择车厢");
                    Workshop.ToolMode mode = op.equals("anchor") ? Workshop.ToolMode.ANCHOR :
                            op.equals("spawn") ? Workshop.ToolMode.SPAWN : Workshop.ToolMode.MARKER;
                    TrainTemplate.Marker marker = mode != Workshop.ToolMode.MARKER ? null : new TrainTemplate.Marker(
                            a.get(1), TrainTemplate.Purpose.valueOf(a.get(2)), BlockPos.ZERO, Direction.valueOf(a.get(3)),
                            Integer.parseInt(a.get(4)), Integer.parseInt(a.get(5)), Integer.parseInt(a.get(6)));
                    Workshop.mark(p, t, mode, marker);
                    p.displayClientMessage(Component.literal("右键目标方块，潜行右键取消"), true);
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
                case "deleteTemplate" -> {
                    var refs = data.references(id);
                    if (!refs.isEmpty()) throw new IllegalStateException("仍被引用 " + refs);
                    data.templates.remove(id);
                    s.focus = "";
                    return;
                }
                default -> throw new IllegalArgumentException("未知模板操作");
            }
        }
        data.yard.editable(changed.name());
        changed.box().checkWorld(data.service.source(p.server.overworld()), changed.name());
        data.templates.put(changed.name(), changed);
        data.setDirty();
        s.templates = Map.copyOf(data.templates);
        focus(p, s, changed.name());
    }

    private static TrainTemplate.Scenery scene(List<String> a) {
        return new TrainTemplate.Scenery(TrainTemplate.Layer.valueOf(a.get(1)),
                Integer.parseInt(a.get(2)), Integer.parseInt(a.get(3)), a.get(4), a.get(5),
                Integer.parseInt(a.get(6)), a.get(7).isEmpty() ? null : Direction.valueOf(a.get(7)));
    }

    /** A side elevation made from map colours. No block entity tags or inventories cross the wire. */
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
    }

    private void send(ServerPlayer p, Session s, boolean open) {
        if (!Workshop.allowed(p) || p.hasDisconnected()) return;
        var mine = owned(p.getUUID());
        PlanDraft d = mine.get(s.current);
        s.plans = Map.copyOf(data.plans);
        s.lines = Map.copyOf(data.routes);
        if (!Objects.equals(s.templates.get(s.focus), data.templates.get(s.focus))) {
            s.thumbnail = new int[0];
            s.caption = "原作已更新，点击刷新";
        }
        s.templates = Map.copyOf(data.templates);
        CompoundTag packet = new CompoundTag();
        packet.putBoolean("Open", open);
        packet.putLong("Token", ++s.token);
        packet.putString("Status", s.result);
        packet.putBoolean("Failed", s.failed);
        packet.putBoolean("Busy", job != null && job.author.equals(p.getUUID()));
        packet.putString("Selected", data.selected);
        packet.putBoolean("Workshop", Workshop.is(p.level()));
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
        if (selection != null && selection.second() != null) packet.put("Box", selection.box().save());
        int last = Math.max(0, (data.templates.size() - 1) / 64);
        s.page = Math.clamp(s.page, 0, last);
        packet.putInt("Page", s.page);
        packet.putInt("Last", last);
        var page = data.templates.values().stream().skip(s.page * 64L).limit(64).toList();
        var shown = new java.util.LinkedHashSet<>(page);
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
