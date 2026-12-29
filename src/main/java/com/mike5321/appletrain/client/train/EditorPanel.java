package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.train.Itinerary;
import com.mike5321.appletrain.train.RoutePlan;
import com.mike5321.appletrain.train.TrainBox;
import com.mike5321.appletrain.train.TrainPlan;
import com.mike5321.appletrain.train.TrainTemplate;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** The client edits by intent. Only the server can validate, persist and activate a plan. */
final class EditorPanel extends ControlPanel {
    private final Map<String, TrainTemplate> index = new LinkedHashMap<>();
    private final Map<String, Integer> places = new LinkedHashMap<>();
    private final Map<String, String> authors = new LinkedHashMap<>();
    private final Map<String, int[]> allowed = new LinkedHashMap<>();
    private TrainPlan plan, published;
    private RoutePlan route;
    private TrainTemplate focus;
    private List<String> library = List.of(), chosen = List.of();
    private Itinerary path;
    private String lineError = "";
    private int filter, slot, step, meter;
    private int nextSlot = -1, nextStep = -1;
    private List<String> options;
    private Consumer<String> pick;
    private String prompt;

    EditorPanel(ControlScreen screen, CompoundTag tag) {
        super(screen, "edit", tag, "templates", "markers", "formation", "route", "review");
        receive(tag);
    }

    @Override void receive(CompoundTag tag) {
        super.receive(tag);
        index.clear();
        places.clear();
        authors.clear();
        allowed.clear();
        for (Tag entry : data.getList("Templates", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) entry;
            TrainTemplate model = new TrainTemplate(t.getString("Name"), t.getInt("Revision"), TrainBox.load(t),
                    null, List.of(), List.of(), t.contains("Scenery") ? TrainTemplate.Scenery.load(t.getCompound("Scenery")) : null);
            index.put(model.name(), model);
            places.put(model.name(), t.getInt("Places"));
            if (t.contains("Author")) {
                authors.put(model.name(), t.getString("Author"));
                allowed.put(model.name(), t.getIntArray("Allowed"));
            }
        }
        library = strings(data, "Library");
        focus = data.contains("Focus") ? TrainTemplate.load(data.getCompound("Focus")) : null;
        CompoundTag draft = data.getCompound("Draft");
        plan = draft.contains("Plan") ? TrainPlan.load(draft.getCompound("Plan")) : null;
        published = data.contains("Published") ? TrainPlan.load(data.getCompound("Published")) : null;
        route = draft.contains("Line") ? RoutePlan.load(draft.getCompound("Line")) : null;
        // The old snapshot can be drawn for many frames before a remote edit is accepted.
        if (!tag.getBoolean("Failed")) {
            if (nextSlot >= 0) slot = nextSlot;
            if (nextStep >= 0) step = nextStep;
        }
        nextSlot = nextStep = -1;
        slot = Math.clamp(slot, 0, plan == null ? 0 : Math.max(0, plan.slots().size() - 1));
        step = Math.clamp(step, 0, route == null ? 0 : Math.max(0, route.steps().size() - 1));
        long seed = draft.getLong("Seed");
        path = null;
        chosen = new ArrayList<>();
        lineError = "";
        if (plan != null && !plan.slots().isEmpty()) {
            chosen = new ArrayList<>(plan.draw(seed));
            CompoundTag picks = draft.getCompound("Picks");
            for (String key : picks.getAllKeys()) chosen.set(Integer.parseInt(key) - 1, picks.getString(key));
        }
        if (route != null) {
            try {
                path = route.resolve(index, seed);
                meter = Math.clamp(meter, 0, path.length());
            } catch (IllegalArgumentException ex) { lineError = ex.getMessage(); }
        }
    }

    @Override String subtitle() {
        return plan == null ? "未打开方案" : plan.name() + (published == null ? "  ·  新草稿" : "  ·  v" + published.revision()
                + (plan.equals(published) ? "" : "  + 草稿"));
    }
    private int pickerPage;
    void cancelPicker() { options = null; }

    @Override void change(int page) {
        cancelPicker();
        super.change(page);
    }

    private void choose(String title, List<String> ids, Consumer<String> action) {
        pickerPage = screen.clickedPage;
        prompt = title;
        options = ids;
        pick = action;
        home();
    }

    private void chooseTemplate(int position, String title, Consumer<String> action) {
        choose(title, library.stream().filter(id -> index.get(id).isCar() == (position > 0))
                .filter(id -> !allowed.containsKey(id) || Arrays.stream(allowed.get(id)).anyMatch(n -> n == position))
                .toList(), action);
    }

    private String description(TrainTemplate t) {
        return (authors.containsKey(t.name()) ? "只读 · " + authors.get(t.name()) : type(t)) + "   " + dims(t);
    }

    private void name(String title, String action) {
        form(title, args -> send(action, args), new Field("标识符 ID", ""));
    }

    private void position(boolean create) {
        var pos = create ? new BlockPos(0, 100, 64) : plan.origin();
        List<Field> fields = new ArrayList<>();
        if (create) fields.add(new Field("方案 ID", "map1"));
        fields.add(new Field("车头 X", pos.getX()));
        fields.add(new Field("地板 Y", pos.getY()));
        fields.add(new Field("轨道中心 Z", pos.getZ()));
        form(create ? "新方案 · 主世界起点" : "调整主世界起点", args -> send(create ? "new" : "origin", args), fields.toArray(Field[]::new));
    }

    @Override void body(GuiGraphics g) {
        if (options != null && tab == pickerPage) {
            section(g, prompt, options.size() + " 项");
            row(g, act("‹ 返回", () -> { options = null; home(); }));
            if (options.isEmpty()) line(g, "当前页没有匹配项，请先在模板库或线路页创建", DIM);
            for (String id : options) {
                TrainTemplate t = index.get(id);
                item(g, id, t == null ? "选择  ›" : description(t), false, () -> {
                    options = null;
                    pick.accept(id);
                    home();
                });
            }
            return;
        }
        switch (tab) {
            case 0 -> library(g);
            case 1 -> markers(g);
            case 2 -> formation(g);
            case 3 -> timeline(g);
            case 4 -> review(g);
        }
    }

    private static String type(TrainTemplate t) {
        return t.isCar() ? "车厢" : t.scenery().station() ? "站台" : switch (t.scenery().layer()) {
            case SLICE -> "整段景物";
            case TRACK -> "轨道";
            case LEFT -> "左侧";
            case RIGHT -> "右侧";
            case FAR_LEFT -> "左远景";
            case FAR_RIGHT -> "右远景";
        };
    }

    private static String dims(TrainTemplate t) {
        TrainBox b = t.box();
        return b.length() + "×" + b.height() + "×" + b.width();
    }

    private void library(GuiGraphics g) {
        boolean inside = data.getBoolean("Workshop");
        TrainBox box = data.contains("Box") ? TrainBox.load(data.getCompound("Box")) : null;
        section(g, "建造区", box == null ? (inside ? "用控制器右键选区的两个对角" : "进入后可领取控制器，框选建筑") : box.dimensions() + "   @" + box.min().toShortString());
        if (!inside) row(g, good("进入建造区", () -> send("enter")), act("前往列车编组", () -> change(2)));
        else {
            row(g, call("领取控制器", "tool"), call("离开建造区", "return"));
            if (box != null) row(g, good("保存车厢模板", () -> name("将选区保存为车厢", "saveCar")),
                    act("保存景物模板", () -> scenery(null)));
        }
        if (focus != null) {
            String id = focus.name();
            section(g, type(focus) + "  " + id, "v" + focus.revision() + "    " + dims(focus) + "    @" + focus.box().min().toShortString());
            int[] pixels = data.getIntArray("Image");
            if (pixels.length > 0) {
                int len = focus.box().length(), h = focus.box().height();
                double scale = Math.min(6, Math.min((double)(w - 6) / len, 52.0 / h));
                int ox = x + (int)((w - len * scale) / 2);
                int sh = (int)Math.ceil(h * scale);
                g.fill(x, y, x + w, y + sh + 6, INK);
                for (int i = 0; i < pixels.length; i++) if (pixels[i] != 0) {
                    int col = i % len, row = i / len;
                    g.fill(ox + (int)(col * scale), y + 3 + (int)(row * scale),
                            ox + (int)Math.ceil((col + 1) * scale), y + 3 + (int)Math.ceil((row + 1) * scale), pixels[i]);
                }
                y += sh + 8;
            } else line(g, data.getString("Caption"), DIM);
            line(g, "引用   " + String.join("   ", strings(data, "References")), DIM);
            if (data.contains("Edition")) {
                paragraph(g, "只读副本   " + data.getString("Edition"), GOLD);
                row(g, act("查看组件", () -> change(1)), call("刷新侧视", "focus", id));
            } else {
                row(g, call("定位原建筑", "locate", id, "-1"), act("组件标记", () -> change(1)),
                        focus.isCar() ? call("刷新侧视", "focus", id) : act("环境参数", () -> scenery(focus)),
                        act("复制模板", () -> form("复制引用 · 保留相同原建筑", a -> send("copyTemplate", id, a[0]), new Field("新 ID", ""))));
                row(g, act("用选区更新模板", () -> confirm("更新共用模板", "将移动选框，标记保持原世界位置。请核对关联方案。", () -> send("reselect", id))),
                        warn("删除模板", () -> confirm("删除 " + id, "有引用时拒绝删除。原建筑会保留。", () -> send("deleteTemplate", id))));
            }
        }
        section(g, "模板库", library.size() + " 项   ·   点击查看侧视、引用与位置");
        row(g, filter, act("全部", () -> filter = 0), act("车厢", () -> filter = 1), act("分层景物", () -> filter = 2),
                act("整段景物", () -> filter = 3), act("站台", () -> filter = 4));
        for (String id : library) {
            var t = index.get(id);
            if (filter != 0 && filter != (t.isCar() ? 1 : t.scenery().station() ? 4 :
                    t.scenery().layer() == TrainTemplate.Layer.SLICE ? 3 : 2)) continue;
            item(g, id + "    v" + t.revision(), description(t), focus != null && id.equals(focus.name()),
                    () -> { send("focus", id); home(); });
        }
        if (data.getInt("Last") > 0) {
            int page = data.getInt("Page");
            row(g, call("上一页", "library", "" + (page - 1)), call("下一页", "library", "" + (page + 1)));
        }
    }

    private void scenery(TrainTemplate t) {
        TrainTemplate.Scenery s = t == null ? null : t.scenery();
        form("景物 · 基准和停车线使用局部坐标", a -> send(t == null ? "saveScene" : "scene", a),
                t == null ? new Field("景物 ID", "") : new Field("景物 ID", t.name(), List.of(t.name())),
                Field.options("图层", s == null ? "TRACK" : s.layer().name(), "TRACK", "LEFT", "RIGHT", "FAR_LEFT", "FAR_RIGHT", "SLICE"),
                new Field("基准 Y", s == null ? 0 : s.baseY()), new Field("中心 Z", s == null ? 0 : s.centerZ()),
                new Field("入口", s == null ? "open" : s.entry()), new Field("出口", s == null ? "open" : s.exit()),
                new Field("停车线 X", s == null ? 0 : s.stopLine()),
                Field.options("开门侧", s == null || s.side() == null ? "" : s.side().name(), "", "NORTH", "SOUTH"));
    }

    private void markers(GuiGraphics g) {
        if (focus == null) {
            section(g, "组件定位", "请从模板库选择一项");
            row(g, good("打开模板库", () -> change(0)));
            return;
        }
        String id = focus.name();
        section(g, id, "地板基准 " + (focus.anchor() == null ? "最低点" : focus.anchor().toShortString()) + "   " + focus.box());
        if (data.contains("Edition")) {
            paragraph(g, "只读副本   " + data.getString("Edition"), GOLD);
            for (var spawn : focus.spawns()) line(g, "出生点    " + spawn.feet().toShortString(), MINT);
            for (var m : focus.markers()) {
                line(g, m.name() + "    " + option(m.purpose().name()) + "    " + option(m.facing().name()) + "    @" + m.pos().toShortString()
                        + "    " + m.width() + "×" + m.height() + "    净空 " + m.clearance(), TEXT);
            }
            row(g, act("返回模板库", () -> change(0)));
            return;
        }
        if (!data.getBoolean("Workshop")) {
            paragraph(g, "先前往原建筑，再手持控制器打开组件标记页。", DIM);
            row(g, good("前往原建筑", () -> send("locate", id, "-1")), act("返回模板库", () -> change(0)));
            return;
        }
        paragraph(g, "手持控制器选择标记类型，然后右键目标方块。潜行右键可取消。", DIM);
        if (focus.isCar()) row(g, call("点选基准", "anchor", id), call("自动基准", "clearAnchor", id), call("点选出生点", "spawn", id));
        row(g, call("查看标记", "locate", id, "-1"), good("新建标记", () -> form("组件标记 · 右键定位", a ->
                        send("marker", id, a[0], a[1], a[2], a[3], a[4], a[5]),
                new Field("名称", "right"), new Field("用途", "SIDE", Arrays.stream(TrainTemplate.Purpose.values()).map(Enum::name).toList(), true),
                Field.options("朝向", "NORTH", "NORTH", "SOUTH", "UP", "DOWN", "WEST", "EAST"),
                new Field("宽度", 1), new Field("高度", 2), new Field("外侧净空", 3))));
        section(g, "出生点", "局部坐标 · 从选框最小角起算");
        for (int i = 0; i < focus.spawns().size(); i++) {
            String n = "" + i;
            item(g, "#" + (i + 1) + "    " + focus.spawns().get(i).feet().toShortString(), "移除", false,
                    () -> confirm("移除出生点", "原建筑保持不变", () -> send("removeSpawn", id, n)));
        }
        section(g, "设备与端口", "仅登记位置，通行和供电须在运行中确认");
        for (int i = 0; i < focus.markers().size(); i++) {
            var m = focus.markers().get(i);
            String n = "" + i;
            item(g, "#" + (i + 1) + "  " + m.name() + "     " + option(m.purpose().name()), option(m.facing().name()) + "   " + m.pos().toShortString(),
                    false, () -> send("locate", id, n));
            row(g, call("定位  " + m.width() + "×" + m.height() + "    净空 " + m.clearance(), "locate", id, n),
                    warn("移除标记", () -> send("removePoint", id, n)));
        }
    }

    private void plans(GuiGraphics g) {
        section(g, "列车方案", "独立草稿 · 所有修改自动保存");
        var ids = new LinkedHashSet<>(strings(data, "Drafts"));
        ids.addAll(strings(data, "Plans"));
        Action create = good("新建方案", () -> position(true));
        Action open = act("打开方案", () -> choose("已发布方案与个人草稿", List.copyOf(ids), id -> send("load", id)));
        if (plan == null) {
            if (ids.isEmpty()) row(g, create);
            else row(g, create, open);
        } else row(g, create, open, act("另存为", () -> name("保留原草稿并创建副本", "fork")), act("设置起点", () -> position(false)));
    }

    private String range(ToIntFunction<String> value) {
        int shortest = 0, longest = 0;
        for (var pos : plan.slots()) {
            var stat = pos.candidates().stream().mapToInt(value).summaryStatistics();
            if (stat.getMin() < 0) return "待检查";
            shortest += stat.getMin();
            longest += stat.getMax();
        }
        return shortest + (shortest == longest ? "" : "–" + longest);
    }

    private int length(String name) { return index.containsKey(name) ? index.get(name).box().length() : -1; }

    private void cars(GuiGraphics g) {
        int total = chosen.stream().mapToInt(n -> Math.max(1, length(n))).sum();
        if (total == 0) return;
        int dx = x;
        int end = 0;
        for (int i = 0; i < chosen.size(); i++) {
            end += Math.max(1, length(chosen.get(i)));
            int last = x + w * end / total;
            int colour = i == slot ? MINT : i % 2 == 0 ? 0xff3a6670 : 0xff477881;
            g.fill(dx, y + 1, last - 1, y + 18, colour);
            if (last - dx > 17) {
                String id = String.format(java.util.Locale.ROOT, "%02d", i + 1);
                put(g, id, dx + 3, y + 6, last - dx - 5, i == slot ? INK : TEXT);
            }
            int k = i;
            hit(dx, y, last - dx, 19, () -> slot = k, "car", i);
            dx = last;
        }
        y += 22;
    }

    private void formation(GuiGraphics g) {
        plans(g);
        if (plan == null) { line(g, "新建地图后即可添加车厢", DIM); return; }
        CompoundTag rooms = data.getCompound("Rooms");
        section(g, plan.name(), "起点 " + plan.origin().toShortString() + "    " + (plan.route().isEmpty() ? "未选线路" : plan.route()));
        line(g, "长度 " + range(this::length) + " m    出生 " + range(id -> places.getOrDefault(id, -1))
                + "    房间 " + range(id -> rooms.contains(id) ? rooms.getInt(id) : -1), MINT);
        cars(g);
        row(g, good("+ 追加车厢", () -> chooseTemplate(plan.slots().size() + 1, "添加固定车厢", id -> {
                    nextSlot = plan.slots().size();
                    send("slot", "" + (nextSlot + 1), id);
                })), act("编辑线路", () -> change(3)), act("检查与试车", () -> change(4)));
        if (plan.slots().isEmpty()) return;
        var selected = plan.slots().get(slot);
        String n = "" + (slot + 1);
        section(g, "#" + n + "  " + chosen.get(slot), (selected.locked() ? "已锁定" : "可拖动排序") + "   " + selected.candidates().size() + " 个候选");
        row(g, call(selected.locked() ? "解锁位置" : "锁定位置", "lock", n),
                act("替换车厢", () -> chooseTemplate(slot + 1, "替换 #" + n, id -> send("slot", n, id))),
                act("添加候选", () -> chooseTemplate(slot + 1, "随机池 #" + n, id -> send("candidate", n, id))),
                warn("移除车厢", () -> confirm("移除 #" + n, "后续车号将改变，原模板保留。", () -> send("move", n, "0"))));
        if (selected.candidates().size() > 1) {
            String fixed = data.getCompound("Draft").getCompound("Picks").getString(n);
            for (String id : selected.candidates()) {
                if (!index.containsKey(id)) {
                    row(g, warn("移出失效候选   " + id, () -> send("removeCandidate", n, id)));
                    continue;
                }
                row(g, call((id.equals(fixed) ? "取消指定  " : "指定试车  ") + id, "pick", n, id),
                        call("移出随机池", "removeCandidate", n, id));
            }
        }
        section(g, "车头 → 车尾", "点击选中 · 拖动换序");
        for (int i = 0; i < plan.slots().size(); i++) {
            var pos = plan.slots().get(i);
            int k = i;
            item(g, "#" + (i + 1) + "  " + chosen.get(i) + (pos.locked() ? "  [锁]" : ""),
                    (length(chosen.get(i)) < 0 ? "引用失效" : length(chosen.get(i)) + " m")
                            + "    " + (pos.candidates().size() == 1 ? "固定" : "随机 ×" + pos.candidates().size()),
                    slot == i, () -> { slot = k; home(); }, "car", i);
        }
    }

    @Override void drop(String group, int from, int to) {
        if (group.equals("car")) { nextSlot = to; send("move", "" + (from + 1), "" + (to + 1)); }
        else if (group.equals("step")) { nextStep = to; send("stepMove", "" + from, "" + to); }
    }

    @Override void slide(int mouseX, int begin, int width) {
        if (path != null) meter = Math.clamp((long)(mouseX - begin) * path.length() / width, 0, path.length());
    }

    private void editStep(String op, int n) {
        chooseTemplate(0, "线路片段 #" + (n + 1), id -> {
            nextStep = n;
            send("step", Integer.toString(n), op, id);
        });
    }

    private Action mode(String label, String mode) {
        if (route.zones().isEmpty()) return call(label, "mode", mode);
        return act(label, () -> confirm("切换线路模式", "将清除当前草稿中的分区设置，保留所有景物片段。", () -> send("mode", mode)));
    }

    private void editZone(int first, String id, int repeat) {
        form("分区从 #" + (first + 1) + " 开始 · 循环前的片段只进场一次",
                a -> send("zone", a[0], Integer.toString(first + 1), a[1].equals("单次") ? "once" : a[2]),
                new Field("分区 ID", id), new Field("播放", repeat < 0 ? "单次" : "循环", "循环", "单次"),
                new Field("循环起始段", Math.max(first, repeat) + 1));
    }

    private void zones(GuiGraphics g) {
        section(g, "事件分区", "选中下方片段可在此分区，点击已有区可修改");
        paragraph(g, "每区到下一区前结束。入口到循环起始段之前是过渡景色。单次区播完接下一区，末区单次播完到站。", DIM);
        for (int i = 0; i < route.zones().size(); i++) {
            var z = route.zones().get(i);
            int end = i + 1 < route.zones().size() ? route.zones().get(i + 1).first() : route.steps().size();
            item(g, z.id() + "   #" + (z.first() + 1) + "–" + end,
                    z.loops() ? (z.repeat() > z.first() ? "过渡 → " : "") + "循环 #" + (z.repeat() + 1) + "–" + end : "单次",
                    step >= z.first() && step < end, () -> editZone(z.first(), z.id(), z.repeat()));
        }
        var here = route.zones().stream().filter(z -> z.first() == step).findFirst();
        if (here.isEmpty()) {
            row(g, good("从 #" + (step + 1) + " 新建分区", () -> editZone(step, "zone_" + (step + 1), step)));
        } else if (step > 0) {
            row(g, warn("并入前区", () -> confirm("合并分区", "将移除 " + here.get().id() + " 的分区入口，保留景物。",
                    () -> send("mergeZone", Integer.toString(step + 1)))));
        }
    }

    private void timeline(GuiGraphics g) {
        if (plan == null) { row(g, act("前往列车编组，新建或打开方案", () -> change(2))); return; }
        section(g, "线路", route == null ? "请选择或新建" : route.name() + "   关联方案 " + String.join(", ", strings(data, "LineRefs")));
        Action chooseLine = act("选择线路", () -> choose("选择线路", strings(data, "Routes"), id -> send("route", id)));
        Action newLine = act("新建线路", () -> name("新建线路", "line"));
        if (route == null) {
            if (strings(data, "Routes").isEmpty()) row(g, newLine);
            else row(g, chooseLine, newLine);
            return;
        }
        row(g, chooseLine, newLine, act("另存线路", () -> name("复制线路到草稿", "lineCopy")), call("取消关联", "route", ""));
        row(g, route.mode().ordinal(), mode("固定", "FIXED"), mode("无限", "INFINITE"),
                mode("随机", "RANDOM"), call("事件分区", "mode", "EVENT"));
        if (path != null) {
            int len = path.length();
            int tail = meter - chosen.stream().mapToInt(this::length).sum() + 1;
            section(g, meter + " / " + len + " m", "拖动时间轴   ·   金色表示站台");
            for (int i = 0; i < path.segments().size(); i++) {
                var p = path.segments().get(i);
                int left = x + w * p.start() / len, right = x + w * p.end() / len;
                g.fill(left, y, Math.max(left + 1, right - 1), y + 13, p.stop() >= 0 ? GOLD : i % 2 == 0 ? 0xff477881 : 0xff355b62);
            }
            int cursor = x + w * meter / len;
            g.fill(cursor - 1, y - 2, cursor + 1, y + 15, TEXT);
            hit(x, y, w, 15, () -> {}, "distance", 0);
            y += 17;
            line(g, "车头   " + String.join(" + ", path.segments().get(path.rawIndex(meter)).layers()), MINT);
            line(g, "车尾   " + String.join(" + ", path.segments().get(path.rawIndex(tail)).layers()), DIM);
        } else line(g, lineError, RED);
        row(g, good("+ 追加片段", () -> editStep("insert", route.steps().size())),
                act("在前面插入", () -> editStep("insert", step)), act("检查与试车", () -> change(4)));
        if (route.steps().isEmpty()) return;
        if (route.mode() == RoutePlan.Mode.EVENT) zones(g);
        section(g, "#" + (step + 1), route.steps().get(step));
        row(g, act("替换", () -> editStep("replace", step)), act("叠加图层", () -> editStep("layer", step)),
                act("随机候选", () -> editStep("choice", step)), warn("移除", () -> send("stepMove", "" + step, "-1")));
        for (int i = 0; i < route.steps().size(); i++) {
            int k = i;
            String range = "";
            if (path != null) {
                var p = path.segments().get(i);
                range = (p.stop() < 0 ? "" : "停 " + p.stop() + "    ") + p.start() + "–" + p.end() + " m";
            }
            item(g, "#" + (i + 1) + "   " + route.steps().get(i), range, i == step, () -> { step = k; home(); }, "step", i);
        }
    }

    private void review(GuiGraphics g) {
        if (plan == null) { row(g, act("前往列车编组，新建或打开方案", () -> change(2))); return; }
        var draft = data.getCompound("Draft");
        String seed = "" + draft.getLong("Seed");
        section(g, "检查与试车", "运行区    " + (data.contains("Live") ? data.getString("Live") : "空闲"));
        row(g, act("种子 " + seed, () -> form("设置随机种子", a -> send("seed", a), new Field("种子", seed))),
                call("#" + (slot + 1) + " 接缝", "seams", Integer.toString(slot + 1)),
                good("检查全部", () -> send("check")));
        row(g, good("启动草稿试车", screen::preview), act("前往行车控制", () -> screen.jump("dispatch", 0)));
        if (data.getBoolean("Boarded")) row(g, call("离车并返回", "leave"));
        else if (data.getInt("Preview") > 0) {
            row(g, call("登上第 " + (slot + 1) + " 节", "board", "" + (slot + 1)),
                    warn("结束草稿试车", () -> confirm("结束草稿试车", "请先让所有乘客离车。试车进度将清除，草稿会保留。", () -> send("retract"))));
        }
        if (!data.getString("Target").isEmpty() && !authors.containsKey(data.getString("Target"))) {
            row(g, call("定位错误   " + data.getString("Target"), "locateFault", data.getString("Target")));
        }
        section(g, "本次试车编组", draft.getCompound("Picks").isEmpty() ? "按种子" : "含指定候选 · 仅用于试车");
        cars(g);
        line(g, String.join("   ›   ", chosen), TEXT);
        if (published == null) line(g, "新方案   " + plan.name(), MINT);
        else {
            int changed = Math.abs(published.slots().size() - plan.slots().size());
            for (int i = 0; i < Math.min(published.slots().size(), plan.slots().size()); i++) {
                if (!published.slots().get(i).equals(plan.slots().get(i))) changed++;
            }
            line(g, "发布版 v" + published.revision() + "   ·   变动 " + changed + " 处   ·   " + published.route() + " → " + plan.route(), DIM);
            if (!published.origin().equals(plan.origin())) line(g, "起点   " + published.origin().toShortString() + " → " + plan.origin().toShortString(), GOLD);
        }
        boolean changedLine = !Objects.equals(draft.get("BaseLine"), draft.get("Line"));
        if (changedLine) paragraph(g, "线路已改   ·   同步影响 " + strings(data, "LineRefs"), GOLD);
        row(g, good("发布", () -> confirm("发布 " + plan.name(), changedLine ? "将更新共用线路。当前车上的旅客不会移动。" :
                        "重新检查所有候选后更新正式方案。当前行程保持原版。", () -> send("publish"))),
                call("选为下一局", "select"), call("刷新模板", "refreshSources"), call("刷新状态", "refresh"));
        section(g, "草稿与历史", "下一局   " + (data.getString("Selected").isEmpty() ? "默认地图" : data.getString("Selected")));
        List<Action> history = new ArrayList<>();
        history.add(act("另存草稿", () -> name("保留草稿另存", "fork")));
        if (published != null) history.add(act("还原正式版", () -> confirm("还原正式版",
                "将替换本人的当前草稿。保留改动请先另存。", () -> send("reload", plan.name()))));
        if (data.getBoolean("History")) history.add(act("恢复上一版", () -> confirm("恢复到草稿",
                "将替换当前草稿。原建筑可能已改建，请重新检查。", () -> send("restore"))));
        history.add(warn("删除草稿", () -> confirm("删除草稿", "只删除你自己的草稿，正式方案不变。", () -> send("drop"))));
        row(g, history.toArray(Action[]::new));
        var report = strings(data, "Report");
        if (!report.isEmpty()) {
            section(g, "检查详情", report.size() + " 条");
            for (String line : report.reversed()) paragraph(g, line, DIM);
        }
    }
}
