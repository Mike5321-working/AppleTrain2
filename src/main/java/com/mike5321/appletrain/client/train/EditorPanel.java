package com.mike5321.appletrain.client.train;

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
import java.util.function.Function;
import java.util.function.ToIntFunction;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** The client edits by intent. Only the server can validate, persist and activate a plan. */
final class EditorPanel extends ControlPanel {
    private final Map<String, TrainTemplate> index = new LinkedHashMap<>();
    private final Map<String, Integer> places = new LinkedHashMap<>();
    private final Map<String, String> authors = new LinkedHashMap<>();
    private final Map<String, int[]> allowed = new LinkedHashMap<>();
    private TrainPlan plan, published;
    private List<TrainPlan> npcPlans = List.of();
    private String selectedNpc = "";
    private TrainTemplate focus;
    private List<String> library = List.of(), chosen = List.of();
    private int slot;
    private int nextSlot = -1;
    private List<String> options;
    private Function<String, String> optionLabel;
    private Consumer<String> pick;
    private String prompt;
    private final ConsoleTools tools;
    private boolean showSpecs = false;
    private int pickerPage;

    EditorPanel(ControlScreen screen, CompoundTag tag) {
        super(screen, "edit", tag, "templates", "markers", "formation", "route", "review", "npc");
        tools = new ConsoleTools(this);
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
                    null, List.of(), List.of(), null);
            index.put(model.name(), model);
            places.put(model.name(), t.getInt("Places"));
            if (t.contains("Author")) {
                authors.put(model.name(), t.getString("Author"));
                allowed.put(model.name(), t.getIntArray("Allowed"));
            }
        }
        library = strings(data, "Library");
        npcPlans = data.getList("NpcPlans", Tag.TAG_COMPOUND).stream()
                .map(t -> TrainPlan.load((CompoundTag) t)).toList();
        focus = data.contains("Focus") ? TrainTemplate.load(data.getCompound("Focus")) : null;
        CompoundTag draft = data.getCompound("Draft");
        plan = draft.contains("Plan") ? TrainPlan.load(draft.getCompound("Plan")) : null;
        published = data.contains("Published") ? TrainPlan.load(data.getCompound("Published")) : null;
        // The old snapshot can be drawn for many frames before a remote edit is accepted.
        if (!tag.getBoolean("Failed")) {
            if (nextSlot >= 0) slot = nextSlot;
        }
        nextSlot = -1;
        slot = Math.clamp(slot, 0, plan == null ? 0 : Math.max(0, plan.slots().size() - 1));
        long seed = draft.getLong("Seed");
        chosen = new ArrayList<>();
        if (plan != null && !plan.slots().isEmpty()) {
            chosen = new ArrayList<>(plan.draw(seed));
            CompoundTag picks = draft.getCompound("Picks");
            for (String key : picks.getAllKeys()) chosen.set(Integer.parseInt(key) - 1, picks.getString(key));
        }
    }

    @Override String subtitle() {
        if (tab == 5) return "手动测试 · 随机配对";
        return plan == null ? "未打开方案" : plan.name() + (published == null ? "  ·  新草稿" : "  ·  v" + published.revision()
                + (data.getBoolean("Released") ? "  ·  已发布" : "  ·  有改动"));
    }

    TrainPlan plan() { return plan; }
    TrainTemplate focus() { return focus; }
    void cancelPicker() {
        options = null;
        optionLabel = null;
    }

    @Override void change(int page) {
        cancelPicker();
        super.change(page);
    }

    private void choose(int page, String title, List<String> ids, Function<String, String> labeler, Consumer<String> action) {
        pickerPage = page;
        prompt = title;
        options = ids;
        optionLabel = labeler;
        pick = action;
        screen.jump(prefix, page);
    }

    private List<String> templateChoices() {
        if (focus == null || library.contains(focus.name()) || !index.containsKey(focus.name())) return library;
        var ids = new ArrayList<>(library);
        ids.addFirst(focus.name());
        return ids;
    }

    private List<String> carIds() {
        return index.values().stream().filter(TrainTemplate::isCar).map(TrainTemplate::name).toList();
    }

    private void chooseFocus() {
        choose(1, "选择要标注的车厢模板", templateChoices(),
                id -> index.containsKey(id) ? description(index.get(id)) : "", id -> send("focus", id));
    }

    private void chooseTemplate(int position, String title, Consumer<String> action) {
        choose(tab, title, templateChoices().stream().filter(id -> index.get(id).isCar())
                .filter(id -> !allowed.containsKey(id) || Arrays.stream(allowed.get(id)).anyMatch(n -> n == position))
                .toList(), id -> description(index.get(id)) + " · 出生点 " + places.get(id), action);
    }

    private String description(TrainTemplate t) {
        if (authors.containsKey(t.name())) return "只读 · " + authors.get(t.name()) + "   " + dims(t);
        return type(t) + "   " + dims(t);
    }

    private void name(String title, String action) {
        form(title, args -> send(action, args), Field.id("新 ID", unusedId("train_", allPlans())));
    }

    void position(boolean create) {
        var pos = create ? new BlockPos(0, 100, 64) : plan.origin();
        List<Field> fields = new ArrayList<>();
        if (create) fields.add(Field.id("方案 ID", unusedId("train_", allPlans())));
        fields.add(Field.number("车头 X", pos.getX()));
        fields.add(Field.number("地板 Y", pos.getY()));
        fields.add(Field.number("轨道中心 Z", pos.getZ()));
        form(create ? "新建我的列车 · 主世界起点" : "调整主世界起点",
                "可用中文、字母、数字或下划线命名。坐标是主世界车头的地板中心，车尾向东延伸。新超平坦世界可先用默认值。",
                args -> send(create ? "new" : "origin", args), fields.toArray(Field[]::new));
    }

    @Override void body(GuiGraphics g) {
        if (options != null && tab == pickerPage) {
            section(g, prompt, options.size() + " 项");
            row(g, act("‹ 返回", () -> { cancelPicker(); home(); }));
            if (options.isEmpty()) {
                paragraph(g, "本页没有符合条件的模板。请先切到「模板管理」在建造世界生成骨架或框选保存。", GOLD);
            }
            for (String id : options) {
                String rightText = optionLabel.apply(id);
                item(g, id, rightText, false, () -> {
                    Consumer<String> cb = pick;
                    cancelPicker();
                    cb.accept(id);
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
            case 5 -> renderNpcInline(g, this);
            case 4 -> review(g);
        }
    }

    void renderNpcInline(GuiGraphics g, ControlPanel host) {
        var live = screen.dispatch().data;
        var names = npcPlans.stream().map(TrainPlan::name).toList();
        var cars = templateChoices().stream().filter(id -> !authors.containsKey(id)).toList();
        boolean inside = data.getBoolean("Workshop");
        host.section(g, "制作接驳车厢", inside ? "建造世界 · 自动登记为模板" : "在建造世界搭建原车");
        if (inside) {
            host.row(g, good("生成 NPC 车厢", () -> host.form("生成 NPC 车厢 · 南门",
                            "自带对接方块、地板基准和出生点。生成后在下方新建或追加到 NPC 列车。",
                            a -> send("guide", "npc", a[0], a[1], "true"), Field.id("车厢 ID", suggestId("npc_car")),
                            new Field("长度", "16", "16", "20", "24"))),
                    act("生成主车车厢", this::carFrame), act("离开建造区", this::leaveWorkshop));
        } else if (!live.getBoolean("Boarded")) {
            host.row(g, act("进入建造世界", () -> send("enter")));
        }
        host.paragraph(g, "手搭时把列车外门正下方的地板换成【车厢对接方块】，两车门朝向相反。NPC 接驳厢要有地板基准和出生点。", DIM);
        host.section(g, "NPC 列车库", "独立保存 · 最多 8 节、112 米");
        int page = data.getInt("Page");
        if (data.getInt("Last") > 0) host.row(g, act("上一页模板", () -> send("library", "" + (page - 1))),
                act("下一页模板", () -> send("library", "" + (page + 1))));
        if (!cars.isEmpty()) {
            host.row(g, good("新建 NPC 列车", () -> host.form("新建 NPC 列车", "保存后可追加更多车厢。同一模板可重复使用。",
                    a -> { selectedNpc = a[0]; send("npcNew", a); },
                    Field.id("列车 ID", unusedId("npc_", names)),
                    new Field("第 1 节", focus != null && cars.contains(focus.name()) ? focus.name() : cars.getFirst(), cars))));
        } else host.paragraph(g, "本页暂无可用模板。请先生成 NPC 车厢或保存手搭车厢。", GOLD);
        if (npcPlans.isEmpty()) return;
        if (!names.contains(selectedNpc)) selectedNpc = names.contains(live.getString("SideName"))
                ? live.getString("SideName") : names.getFirst();
        var plan = npcPlans.get(names.indexOf(selectedNpc));
        String name = plan.name();
        host.row(g, act("选择列车 · " + name, () -> host.form("切换 NPC 列车", a -> selectedNpc = a[0],
                new Field("列车", name, names))), warn("删除编组", () -> host.confirm("删除 " + name,
                "保留工地上的所有原作和模板。", () -> send("npcDelete", name))));
        var slots = plan.draw(0);
        host.paragraph(g, "车头   " + String.join("  →  ", slots) + "   车尾", MINT);
        if (!cars.isEmpty() && slots.size() < 8) host.row(g, act("追加车厢", () ->
                host.form("追加到 " + name, a -> send("npcAppend", name, a[0]), new Field("车厢", cars.getFirst(), cars))));
        if (slots.size() > 1) host.row(g, act("调整顺序", () -> host.form("移动一节车厢",
                a -> send("npcMove", name, a[0], a[1]), Field.number("原车号", 1), Field.number("新车号", 2))),
                act("移除一节", () -> host.form("移出编组 · 保留模板", a -> send("npcMove", name, a[0], "0"),
                        Field.number("车号", slots.size()))));
        host.section(g, "手动接驳测试", "随机选择一对可用的对接方块");
        if (!live.getBoolean("Overworld") || !live.getBoolean("Ready") || live.getBoolean("Ended")
                || "PREVIEW".equals(live.getString("Mode"))) {
            host.paragraph(g, "请回主世界准备独立列车或开始正式对局。草稿预览不支持接驳。", GOLD);
            return;
        }
        String run = live.getString("Run");
        String phase = live.getString("SidePhase");
        if (!live.getString("SideProblem").isEmpty()) host.paragraph(g, live.getString("SideProblem"), RED);
        if (live.contains("SideStatus")) host.paragraph(g, live.getString("SideStatus"), MINT);
        if (live.getBoolean("PreparingSide")) {
            host.row(g, warn("取消匹配", () -> screen.dispatch().send("sideCancel", run)));
        } else if (phase.isEmpty() || phase.equals("AWAY") && name.equals(live.getString("SideName"))) {
            host.row(g, good("触发接驳 · " + name, () -> host.confirm("接驳 " + name,
                    "自动追齐、架桥并开门。请等到可通行再过桥。同一趟再次接驳会保留副车物资和损伤。",
                    () -> send("npcTest", name, run))));
        } else if (phase.equals("AWAY")) {
            host.paragraph(g, "本趟只能再次接驳 " + live.getString("SideName") + "，更换列车请开启新行程。", GOLD);
        } else if (!List.of("DEPARTING", "REMOVING", "EVACUATING").contains(phase)) {
            host.row(g, warn(phase.equals("OPEN") ? "通知撤离并收桥" : "取消接驳", () -> screen.dispatch().send("sideCancel", run)));
        }
    }

    List<String> allPlans() {
        var ids = new LinkedHashSet<>(strings(data, "Drafts"));
        ids.addAll(strings(data, "Plans"));
        return List.copyOf(ids);
    }

    private static String unusedId(String prefix, List<String> ids) {
        int number = 1;
        while (ids.contains(prefix + number)) number++;
        return prefix + number;
    }

    void openPlan() {
        choose(tab, "打开方案 · 优先继续同名草稿", allPlans(), id ->
                strings(data, "Drafts").contains(id) ? "我的草稿" : "从发布版创建草稿", id -> send("load", id));
    }

    void leaveWorkshop() {
        if (data.contains("Box") || data.contains("FirstCorner")) {
            confirm("离开建造区", "未保存的选区会清除，建筑和草稿都会保留。确认离开？", () -> send("return"));
        } else send("return");
    }

    void carFrame() {
        skeletonForm("car", "生成车厢 · 宽 9 格，高 7 格",
                "在附近空地生成可装修的车厢。自动登记会同时设好地板、出生点、北侧门和对接方块。", "car");
    }

    void saveCar() { form("保存车厢 · 车头朝西", "保存后可切到「组件标记」页或用标定杖设地板基准和出生点。",
            a -> send("saveCar", a), Field.id("车厢 ID", suggestId("car"))); }
    void appendCar() {
        chooseTemplate(plan.slots().size() + 1, "选择要加到车尾的车厢", id -> {
            nextSlot = plan.slots().size();
            send("slot", "" + (nextSlot + 1), id);
        });
    }

    private static String type(TrainTemplate t) {
        return "车厢";
    }

    private static String dims(TrainTemplate t) {
        TrainBox b = t.box();
        return b.length() + "×" + b.height() + "×" + b.width();
    }

    String suggestId(String prefix) {
        for (int i = 1; i < 999; i++) {
            String candidate = prefix + "_" + i;
            if (!index.containsKey(candidate)) return candidate;
        }
        return prefix;
    }

    private void skeletonForm(String kind, String title, String hint, String defaultPrefix) {
        String id = suggestId(defaultPrefix);
            form(title, hint, a -> send("guide", kind, a[0], a[1], String.valueOf(a[2].equals("自动登记为模板"))),
                    Field.id("模板 ID", id),
                    new Field("车厢长度", "16", "16", "20", "24"),
                    new Field("保存方式", "自动登记为模板", "自动登记为模板", "仅放骨架不登记"));
    }

    private void drawSpecs(GuiGraphics g) {
        if (!showSpecs) {
            row(g, act("查看建造规格与方块说明 ▾", () -> showSpecs = true));
            return;
        }
        section(g, "建造规格与方块说明", "点击下方收起");
        paragraph(g, "【车厢】车头朝西(-X)、车尾朝东(+X)。两端必须有对齐的可站立开口(≥1宽×2高)，选框紧贴车体切勿多框空气。", TEXT);
        paragraph(g, "• 列车外门(TrainDoorBlock，如深蓝/无烟煤钢门)：靠站上下车必需，须放在车厢 Z 最外侧边沿。", MINT);
        paragraph(g, "• 客房小门(SmallDoorBlock)：设锁名自动配房间钥匙；车轮(WheelBlock)放在底盘 Y=0。", DIM);
        paragraph(g, "• 霓虹灯柱(NEON_PILLAR)：配合 DEVICE:lamp 联动供电与停电；吧凳/沙发/餐盘可直接交互。", DIM);
        row(g, act("收起建造规格 ▴", () -> showSpecs = false));
    }

    private void drawHealth(GuiGraphics g) {
        List<String> health = strings(data, "Health");
        if (health.isEmpty()) return;
        section(g, "模板即时体检", "保存或刷新侧视时自动更新");
        for (String item : health) {
            if (item.isEmpty()) continue;
            char kind = item.charAt(0);
            String body = item.substring(1);
            switch (kind) {
                case '+' -> paragraph(g, "✓  " + body, MINT);
                case '!' -> paragraph(g, "⚠  " + body, GOLD);
                case '-' -> paragraph(g, "✗  " + body, RED);
                default -> paragraph(g, "·  " + body, DIM);
            }
        }
    }

    void woolFrame(ControlPanel panel, GuiGraphics g, TrainBox selection) {
        TrainBox frame = data.contains("Frame") ? TrainBox.load(data.getCompound("Frame")) : null;
        panel.section(g, "羊毛边框", frame == null ? "真实方块 · 所有人可见 · 每人一组" : frame.dimensions() + "  @" + frame.min().toShortString());
        int third = panel.w / 3;
        String[] labels = {"西 · 车头 / 出口", "东 · 车尾 / 入口", "南北 · 两侧"};
        int[] colors = {0xff89c936, 0xffffd345, 0xff58bde9};
        for (int i = 0; i < 3; i++) {
            int left = panel.x + i * third;
            g.fill(left, panel.y + 3, left + 9, panel.y + 12, colors[i]);
            panel.put(g, labels[i], left + 13, panel.y + 4, third - 15, TEXT);
        }
        panel.y += 18;
        if (frame != null) {
            panel.paragraph(g, "在上下两圈羊毛之间、四面边框以内搭建。边框不计入尺寸，离开后仍保留。", DIM);
            panel.row(g, good("选中边框内侧", () -> send("selectFrame")),
                    warn("清理我的羊毛边框", () -> confirm("清理羊毛边框", "只回收你在 " + frame.min().toShortString()
                            + " 周围生成的羊毛，保留内部建筑和选区。", () -> send("clearFrame"))));
        } else {
            List<Action> actions = new ArrayList<>();
            if (selection != null) {
                actions.add(good("给选区加边框", () -> confirm("标出选区外沿", "沿选区外一格放置两圈羊毛和四根角柱。遇到障碍会取消放置。",
                        () -> send("frame", ""))));
            } else if (focus != null) {
                String id = focus.name();
                actions.add(good("给模板加边框", () -> confirm("标出 " + id + " 的范围", "在原建筑外一格放置两圈羊毛和四根角柱。不会修改模板。",
                        () -> send("frame", id))));
            }
            actions.add(act("新建空白羊毛框", () -> form("从零搭建 · 框内尺寸",
                    "在附近空地放置真实羊毛并选中内侧。默认可搭标准车厢。原选区会被替换。",
                    a -> send("blankFrame", a), Field.number("长 X · 1–96", 16), Field.number("高 Y · 1–32", 7), Field.number("宽 Z · 1–48", 9))));
            panel.row(g, actions.toArray(Action[]::new));
        }
    }

    private void library(GuiGraphics g) {
        boolean inside = data.getBoolean("Workshop");
        TrainBox box = data.contains("Box") ? TrainBox.load(data.getCompound("Box")) : null;
        String firstCorner = data.getString("FirstCorner");
        String statusText = data.contains("Viewing") ? "查看中 · " + data.getString("Viewing") : box != null ? "已锁定 " + box.dimensions() + "  @" + box.min().toShortString()
                : !firstCorner.isEmpty() ? "已定第 1 角 @" + firstCorner + " · 请选第 2 角"
                : inside ? "手持【标定杖】右键方块选两角，或在下方生成车厢" : "先进入建造世界即可制作车厢模板";
        section(g, "建造世界与选区", statusText);
        if (!inside) {
            if (data.contains("Frame")) paragraph(g, "建造世界里还有你的羊毛边框。进入后可继续搭建或清理。", GOLD);
            row(g, good("进入建造世界（自动领标定杖）", () -> send("enter")),
                    act("前往编组与发布 ›", () -> change(2)));
        } else {
            row(g, good("生成标准车厢（推荐）", this::carFrame),
                    act("领标定杖 / 清选区", () -> send("tool")),
                    act("离开建造世界", this::leaveWorkshop));
            row(g, good(firstCorner.isEmpty() || box != null ? "以脚下定第 1 角" : "以脚下定第 2 角", () -> send("corner")),
                    act("前往组件标记 ›", () -> change(1)),
                    act("前往编组与发布 ›", () -> change(2)));
            if (box != null) {
                row(g, good("保存选区为车厢模板", this::saveCar));
            }
            woolFrame(this, g, box);
        }
        drawSpecs(g);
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
            drawHealth(g);
            line(g, "引用   " + String.join("   ", strings(data, "References")), DIM);
            row(g, call("定位原建筑", "locate", id, "-1"),
                    act("去标地板/出生点 ›", () -> change(1)),
                    act("复制模板", () -> form("复制引用 · 保留相同原建筑", a -> send("copyTemplate", id, a[0]), Field.id("新 ID", ""))));
            if (focus.isCar() && (focus.anchor() == null || focus.spawns().isEmpty())) {
                paragraph(g, "提示：请切到「组件标记」页或用【标定杖】设好地板基准与玩家出生点。", GOLD);
            }
            Action delete = warn("删除模板", () -> confirm("删除 " + id, "有引用时拒绝删除。原建筑会保留。", () -> send("deleteTemplate", id)));
            if (box != null) row(g, act("用选区更新模板", () -> confirm("更新共用模板", "将移动选框，标记保持原世界位置。请核对关联方案。", () -> send("reselect", id))), delete);
            else row(g, delete);
        }
        section(g, "模板库", library.size() + " 项   ·   点击查看侧视、体检、接缝与位置");
        for (String id : library) {
            var t = index.get(id);
            item(g, id + "    v" + t.revision(), description(t), focus != null && id.equals(focus.name()),
                    () -> { send("focus", id); home(); });
        }
        if (data.getInt("Last") > 0) {
            int page = data.getInt("Page");
            row(g, call("上一页", "library", "" + (page - 1)), call("下一页", "library", "" + (page + 1)));
        }
        gap();
        tools.templateCommands(g, carIds());
    }

    private void markers(GuiGraphics g) {
        if (focus == null) {
            section(g, "车厢组件定位", "尚未选中模板");
            paragraph(g, "在建造世界手持【标定杖】潜行+滚轮切到【点地板基准 / 点出生点 / 查组件】，直接右键已保存车厢即可生效；也可从下方列表选择。", DIM);
            row(g, good("选择车厢模板", this::chooseFocus),
                    act("切标定杖到点出生点", () -> send("giveWand", "spawn")),
                    act("返回模板管理", () -> change(0)));
            return;
        }
        String id = focus.name();
        row(g, act("切换模板 · 当前：" + id, this::chooseFocus), call("刷新体检", "focus", id), act("去编组与发布 ›", () -> change(2)));
        section(g, "车厢标记 · " + id, "地板基准 " + (focus.anchor() == null ? "最低点(含车轮)" : focus.anchor().toShortString()) + "   " + focus.box());
        if (!data.getBoolean("Workshop")) {
            paragraph(g, "先前往建造世界原建筑，再手持【标定杖】右键点选地板基准、出生点或端口标记。", DIM);
            row(g, good("前往原建筑", () -> send("locate", id, "-1")));
            tools.markerInfoCommand(g, focus);
            return;
        }
        paragraph(g, "点按钮后手持【标定杖】右键地板。基准决定拼接高度，出生点记录你的朝向，可连续添加。", DIM);
        row(g, good("① 点选地板基准", () -> send("anchor", id)),
                call("恢复最低点基准", "clearAnchor", id),
                good("② 点选出生点", () -> send("spawn", id)));
        row(g, call("查看全部标记", "locate", id, "-1"), act("③ 新建端口/设备标记", () -> form("组件标记 · 右键定位",
                "端窗(END_WINDOW)用于自动封住整列首尾敞开口；设备(DEVICE)名如 lamp/alternator/battery/drive。",
                a -> send("marker", id, a[0], a[1], a[2], a[3], a[4], a[5]),
                Field.id("名称", "right"), new Field("用途", "SIDE", Arrays.stream(TrainTemplate.Purpose.values()).map(Enum::name).toList(), true),
                Field.options("朝向", "NORTH", "NORTH", "SOUTH", "UP", "DOWN", "WEST", "EAST"),
                new Field("宽度", 1), new Field("高度", 2), new Field("外侧净空", 3))));
        drawHealth(g);
        section(g, "出生点 (" + focus.spawns().size() + ")", "局部坐标 · 从选框最小角起算");
        for (int i = 0; i < focus.spawns().size(); i++) {
            String n = "" + i;
            item(g, "#" + (i + 1) + "    " + focus.spawns().get(i).feet().toShortString(), "移除", false,
                    () -> confirm("移除出生点", "原建筑保持不变", () -> send("removeSpawn", id, n)));
        }
        section(g, "设备与端口 (" + focus.markers().size() + ")", "仅登记位置，通行和供电须在运行中确认");
        drawMarkerList(g, id);
        tools.markerInfoCommand(g, focus);
    }

    private void drawMarkerList(GuiGraphics g, String id) {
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
        var ids = allPlans();
        Action create = good("新建我的列车", () -> position(true));
        Action open = act("打开已有方案", this::openPlan);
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
        if (plan == null) {
            paragraph(g, "新建或打开方案后即可按顺序添加车厢，并在此直接检查、发布和设为当前列车。", DIM);
            gap();
            tools.planCommands(g, strings(data, "Plans"));
            return;
        }
        CompoundTag rooms = data.getCompound("Rooms");
        section(g, plan.name(), "起点 " + plan.origin().toShortString() + "    " + (plan.route().isEmpty() ? "自动线路" : plan.route()));
        line(g, "长度 " + range(this::length) + " m    出生 " + range(id -> places.getOrDefault(id, -1))
                + "    房间 " + range(id -> rooms.contains(id) ? rooms.getInt(id) : -1), MINT);
        cars(g);
        row(g, good("+ 追加车厢", this::appendCar),
                act("拿标定杖放主世界起点", () -> send("giveWand", com.mike5321.appletrain.item.TrainToolItem.MODE_TRAIN_ORIGIN)));
        if (!plan.slots().isEmpty()) {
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
        gap();
        review(g);
        gap();
        tools.planCommands(g, strings(data, "Plans"));
    }

    @Override void drop(String group, int from, int to) {
        if (group.equals("car")) { nextSlot = to; send("move", "" + (from + 1), "" + (to + 1)); }
    }

    private void timeline(GuiGraphics g) {
        section(g, "自动生成沿途风景", "随列车里程更新");
        paragraph(g, "发车后自动生成山谷、林地、隧道和水电站。同一趟车的乘客共享路线，停车后从原地继续。", TEXT);
        if (plan != null) {
            line(g, "行车安排   " + (plan.route().isEmpty() ? "无限行驶" : plan.route()), MINT);
            row(g, good("返回列车编组", () -> change(2)));
        } else row(g, good("打开方案", this::openPlan));
    }

    void refreshSources() {
        confirm("刷新模板", "请先核对原建筑。确认后草稿会采用最新模板，需重新检查车厢与线路。", () -> send("refreshSources"));
    }

    void publish(boolean andSelect) {
        var draft = data.getCompound("Draft");
        var refs = strings(data, "LineRefs");
        boolean shared = !refs.isEmpty() && !Objects.equals(draft.get("BaseLine"), draft.get("Line"));
        confirm(andSelect ? "检查、发布并选用 " + plan.name() : "发布 " + plan.name(),
                (shared ? "共用线路会同步影响 " + String.join("、", refs) + "。" : "")
                        + (andSelect ? "将自动复核整列车、发布正式版、选为当前列车并同步活动区。" : "服务器会重新检查并保存正式方案。"),
                () -> send(andSelect ? "publishAndSelect" : "publish"));
    }

    private void review(GuiGraphics g) {
        if (plan == null) return;
        var draft = data.getCompound("Draft");
        String seed = "" + draft.getLong("Seed");
        boolean running = screen.running();
        boolean ready = !plan.slots().isEmpty();
        section(g, "检查、试车与一键发布", data.getBoolean("Released") ? "✓ 已发布（下一局：" + data.getString("Selected") + "）" : "未发布草稿");
        if (data.getBoolean("Failed")) paragraph(g, data.getString("Status"), RED);
        else if (data.getBoolean("CheckedAll")) paragraph(g, "✓ 整列检查已通过。修改原建筑后请重新检查。", MINT);
        if (!chosen.isEmpty() && chosen.stream().noneMatch(id -> places.getOrDefault(id, 0) > 0)) {
            paragraph(g, "⚠ 当前编组没有出生点，无法上车。请切到「组件标记」页添加出生点。", GOLD);
        }
        if (ready && !data.getBoolean("Busy")) {
            if (!data.getBoolean("Released")) {
                row(g, good("★ 一键检查、发布并选用", () -> publish(true)),
                        act("仅检查全部", () -> send("check")),
                        act("仅发布", () -> publish(false)));
            } else {
                row(g, good("前往向导与开局 ›", () -> screen.jump("create", 0)),
                        good("设为当前列车", () -> send("select")),
                        act("重新检查全部", () -> send("check")));
            }
            List<Action> testRow = new ArrayList<>();
            if (running) {
                testRow.add(good("前往行车控制 ›", () -> screen.jump("dispatch", 0)));
            } else if (data.getBoolean("Workshop")) {
                testRow.add(act("返回主世界试车", this::leaveWorkshop));
            } else {
                testRow.add(act("启动草稿试车", screen::preview));
            }
            testRow.add(call("只查 #" + (slot + 1) + " 接缝", "seams", Integer.toString(slot + 1)));
            testRow.add(act("试车种子 " + seed, () -> form("设置随机种子", "同一种子可复现随机车厢。", a -> send("seed", a), new Field("种子", seed))));
            row(g, testRow.toArray(Action[]::new));
        } else if (data.getBoolean("Busy")) {
            paragraph(g, "正在复核，请稍候…", GOLD);
        }
        if (!data.getString("Target").isEmpty() && !authors.containsKey(data.getString("Target"))) {
            row(g, warn("定位错误原建筑 · " + data.getString("Target"), () -> send("locateFault", data.getString("Target"))));
        }
        List<Action> history = new ArrayList<>();
        history.add(act("刷新模板", this::refreshSources));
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
