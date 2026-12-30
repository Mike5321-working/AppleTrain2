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
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
    private RoutePlan route;
    private TrainTemplate focus;
    private List<String> library = List.of(), chosen = List.of(), seams = List.of("open", "bore");
    private Itinerary path;
    private String lineError = "";
    private int filter, slot, step, meter;
    private int nextSlot = -1, nextStep = -1;
    private List<String> options;
    private Function<String, String> optionLabel;
    private Consumer<String> pick;
    private String prompt;
    private boolean showWizard = true, showSpecs = false, scenePresetPicker = false;
    private int pickerPage;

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
        List<String> serverSeams = strings(data, "Seams");
        seams = serverSeams.isEmpty() ? List.of("open", "bore") : serverSeams;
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

    void cancelPicker() {
        options = null;
        optionLabel = null;
        scenePresetPicker = false;
    }

    @Override void change(int page) {
        cancelPicker();
        super.change(page);
    }

    private void choose(String title, List<String> ids, Consumer<String> action) {
        choose(title, ids, null, action);
    }

    private void choose(String title, List<String> ids, Function<String, String> labeler, Consumer<String> action) {
        pickerPage = screen.clickedPage;
        prompt = title;
        options = ids;
        optionLabel = labeler;
        pick = action;
        scenePresetPicker = false;
        home();
    }

    private void chooseTemplate(int position, String title, Consumer<String> action) {
        choose(title, library.stream().filter(id -> index.get(id).isCar() == (position > 0))
                .filter(id -> !allowed.containsKey(id) || Arrays.stream(allowed.get(id)).anyMatch(n -> n == position))
                .toList(), action);
    }

    private String description(TrainTemplate t) {
        if (authors.containsKey(t.name())) return "只读 · " + authors.get(t.name()) + "   " + dims(t);
        if (!t.isCar()) {
            var sc = t.scenery();
            return type(t) + "  [" + sc.entry() + "→" + sc.exit() + "]   " + dims(t);
        }
        return type(t) + "   " + dims(t);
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
        form(create ? "新方案 · 主世界起点" : "调整主世界起点",
                "车头朝西(-X)，车厢沿东(+X)依次排列。请确保主世界该坐标周围留出足够空地。",
                args -> send(create ? "new" : "origin", args), fields.toArray(Field[]::new));
    }

    @Override void body(GuiGraphics g) {
        if (scenePresetPicker && tab == 0) {
            drawScenePresetPicker(g);
            return;
        }
        if (options != null && tab == pickerPage) {
            section(g, prompt, options.size() + " 项");
            row(g, act("‹ 返回", () -> { cancelPicker(); home(); }));
            if (options.isEmpty()) {
                paragraph(g, "当前没有可选模板。请先前往“模板管理”进入建造区，用一键参考骨架或控制器框选保存。", GOLD);
                row(g, good("前往模板管理", () -> change(0)));
            }
            for (String id : options) {
                TrainTemplate t = index.get(id);
                String rightText = optionLabel != null ? optionLabel.apply(id) : (t == null ? "选择  ›" : description(t));
                item(g, id, rightText, false, () -> {
                    Consumer<String> cb = pick;
                    cancelPicker();
                    cb.accept(id);
                    home();
                });
            }
            return;
        }
        wizard(g);
        switch (tab) {
            case 0 -> library(g);
            case 1 -> markers(g);
            case 2 -> formation(g);
            case 3 -> timeline(g);
            case 4 -> review(g);
        }
    }

    private void wizard(GuiGraphics g) {
        int cars = data.getInt("CarCount");
        int markedCars = data.getInt("MarkedCarCount");
        int scenes = data.getInt("SceneryCount");
        boolean s1 = cars > 0;
        boolean s2 = markedCars > 0;
        boolean s3 = plan != null && !plan.slots().isEmpty();
        boolean s4 = route != null && !route.steps().isEmpty() && lineError.isEmpty();
        boolean s5 = published != null && plan != null && published.equals(plan);

        if (!showWizard) {
            row(g, act("展开创建向导 ▾   (" + (s1 ? "✓" : "○") + "车厢 " + (s2 ? "✓" : "○") + "标记 "
                    + (s3 ? "✓" : "○") + "编组 " + (s4 ? "✓" : "○") + "线路 " + (s5 ? "✓" : "○") + "发布)",
                    () -> showWizard = true));
            return;
        }
        section(g, "创建向导", "5 步跑通整列列车 · 点击步骤直达");
        row(g, tab,
                (s1 ? good("✓ 1.车厢(" + cars + ")", () -> change(0)) : act("1.造车厢", () -> change(0))),
                (s2 ? good("✓ 2.标记", () -> change(1)) : act("2.设标记", () -> change(1))),
                (s3 ? good("✓ 3.编组", () -> change(2)) : act("3.列车编组", () -> change(2))),
                (s4 ? good("✓ 4.线路", () -> change(3)) : act("4.场景线路", () -> change(3))),
                (s5 ? good("✓ 5.已发布", () -> change(4)) : act("5.试车发布", () -> change(4))));
        String tip;
        Action next;
        if (!s1) {
            tip = "下一步：进入建造区，点“一键生成车厢骨架”或用控制器右键两角保存第一节车厢模板。";
            next = data.getBoolean("Workshop") ? good("去选区/骨架", () -> change(0)) : good("进入建造区", () -> send("enter"));
        } else if (!s2) {
            tip = "下一步：选中车厢模板，前往“组件标记”点选地板基准与至少 1 个出生点。";
            next = good("前往组件标记", () -> change(1));
        } else if (!s3) {
            tip = "下一步：前往“列车编组”新建方案并添加车厢顺序（已有 " + cars + " 节车厢模板）。";
            next = good("前往列车编组", () -> change(2));
        } else if (route == null || route.steps().isEmpty()) {
            tip = scenes == 0
                    ? "下一步：可直接在“试车与发布”检查车体，或回建造区生成直道/过渡/站台景物后再串联线路。"
                    : "下一步：已有 " + scenes + " 个景物模板，前往“线路编辑”按入口→出口串联场景与过渡。";
            next = good("前往线路编辑", () -> change(3));
        } else if (!lineError.isEmpty()) {
            tip = "线路存在接缝断口或配置错误，请前往“线路编辑”查看红色断口提示。";
            next = warn("修复线路断口", () -> change(3));
        } else if (!s5) {
            tip = "准备就绪！前往“试车与发布”点“检查全部”，试车无误后点“发布”。";
            next = good("前往试车发布", () -> change(4));
        } else {
            tip = "方案已发布！可前往“行车控制”准备列车、上车并发车。";
            next = good("前往行车控制", () -> screen.jump("dispatch", 0));
        }
        paragraph(g, tip, DIM);
        row(g, next, act("收起向导 ▴", () -> showWizard = false));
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

    private String suggestId(String prefix) {
        for (int i = 1; i < 999; i++) {
            String candidate = prefix + "_" + i;
            if (!index.containsKey(candidate)) return candidate;
        }
        return prefix;
    }

    private void skeletonForm(String kind, String title, String hint, String defaultPrefix, boolean chooseLength, boolean chooseTransition) {
        String id = suggestId(defaultPrefix);
        if (chooseLength) {
            form(title, hint, a -> send("guide", kind, a[0], a[1], String.valueOf(a[2].equals("自动登记为模板"))),
                    new Field("模板 ID", id),
                    new Field("车厢长度", "16", "16", "20", "24"),
                    new Field("保存方式", "自动登记为模板", "自动登记为模板", "仅放骨架不登记"));
        } else if (chooseTransition) {
            form(title, hint, a -> send("guide", a[1].startsWith("进隧道") ? "transition_in" : "transition_out",
                            a[0], "32", String.valueOf(a[2].equals("自动登记为模板"))),
                    new Field("模板 ID", id),
                    new Field("过渡方向", "进隧道 (open→bore)", "进隧道 (open→bore)", "出隧道 (bore→open)"),
                    new Field("保存方式", "自动登记为模板", "自动登记为模板", "仅放骨架不登记"));
        } else {
            form(title, hint, a -> send("guide", kind, a[0], "0", String.valueOf(a[1].equals("自动登记为模板"))),
                    new Field("模板 ID", id),
                    new Field("保存方式", "自动登记为模板", "自动登记为模板", "仅放骨架不登记"));
        }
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
        paragraph(g, "【景物与过渡】工地从 +X(东) 进入、-X(西) 离开。3D 红框内为 9×7 车体净空禁区，勿放方块。", TEXT);
        paragraph(g, "• 普通窗景仅客户端静态渲染、无碰撞；流体、实体、箱子/告示牌/床等特殊渲染方块会被跳过。", GOLD);
        paragraph(g, "• 仅“可停靠站台”会真实落地并保留容器；站台边沿须紧贴车体，停车线后长度须 ≥ 最长编组。", MINT);
        paragraph(g, "• 过渡衔接：上一段出口接缝名须等于下一段入口接缝名（如 open → open→bore → bore → bore→open）。", DIM);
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

    private void library(GuiGraphics g) {
        boolean inside = data.getBoolean("Workshop");
        TrainBox box = data.contains("Box") ? TrainBox.load(data.getCompound("Box")) : null;
        String firstCorner = data.getString("FirstCorner");
        String statusText = box != null ? "已锁定 " + box.dimensions() + "  @" + box.min().toShortString()
                : !firstCorner.isEmpty() ? "已定第 1 角 @" + firstCorner + " · 请选第 2 角"
                : inside ? "右键方块选两角，或在下方生成骨架" : "进入建造区会自动发放控制器";
        section(g, "建造区与选区", statusText);
        if (!inside) {
            row(g, good("进入建造区（自动领控制器）", () -> send("enter")), act("前往列车编组", () -> change(2)));
        } else {
            row(g, call("领取/重置控制器", "tool"),
                    good(firstCorner.isEmpty() || box != null ? "以脚下定第 1 角" : "以脚下定第 2 角", () -> send("corner")),
                    call("离开建造区", "return"));
            if (box != null) {
                row(g, good("保存为车厢模板", () -> name("将选区保存为车厢（车头朝 -X）", "saveCar")),
                        good("保存为景物模板（向导）", () -> { scenePresetPicker = true; home(); }));
            }
            section(g, "一键参考骨架", "在附近空地生成毛坯 · 默认自动登记，也可仅放方块");
            row(g,
                    good("车厢骨架", () -> skeletonForm("car", "生成标准车厢骨架 (宽9 高7)",
                            "铺好车轮、地板、走廊、北侧外门、端面贯通口与顶灯，直接可改建装修。", "car", true, false)),
                    act("直道窗景", () -> skeletonForm("straight", "生成直道窗景骨架 (32×14×25)",
                            "铺好轨道与路基，接缝 open→open，自动避开标准车体净空。", "straight", false, false)),
                    act("过渡场景", () -> skeletonForm("transition", "生成隧道过渡骨架 (32×14×25)",
                            "+X(东) 为进入端，-X(西) 为离开端，清晰区分进出隧道方向与接缝名。", "tunnel_trans", false, true)),
                    act("北侧站台", () -> skeletonForm("station", "生成北侧站台骨架 (96×6×6)",
                            "边沿紧贴 9 宽标准车厢北门，停车线 X=12（绿色警戒块），支持停靠上下车。", "station", false, false)));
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
            if (data.contains("Edition")) {
                paragraph(g, "只读副本   " + data.getString("Edition"), GOLD);
                row(g, act("查看组件", () -> change(1)), call("刷新侧视", "focus", id));
            } else {
                row(g, call("定位原建筑", "locate", id, "-1"), act("组件与对齐", () -> change(1)),
                        focus.isCar() ? call("刷新体检", "focus", id) : act("景物与接缝", () -> sceneryForm(focus, null, null)),
                        act("复制模板", () -> form("复制引用 · 保留相同原建筑", a -> send("copyTemplate", id, a[0]), new Field("新 ID", ""))));
                if (!focus.isCar() && inside) {
                    row(g, good("点选轨道中线/基准", () -> send("sceneAlign", id)),
                            act("水平居中 Z", () -> send("sceneCenter", id)),
                            act("点选站台停车线", () -> send("sceneStop", id)),
                            call("刷新体检", "focus", id));
                }
                row(g, act("用选区更新模板", () -> confirm("更新共用模板", "将移动选框，标记保持原世界位置。请核对关联方案。", () -> send("reselect", id))),
                        warn("删除模板", () -> confirm("删除 " + id, "有引用时拒绝删除。原建筑会保留。", () -> send("deleteTemplate", id))));
            }
        }
        section(g, "模板库", library.size() + " 项   ·   点击查看侧视、体检、接缝与位置");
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

    private void drawScenePresetPicker(GuiGraphics g) {
        TrainBox box = data.contains("Box") ? TrainBox.load(data.getCompound("Box")) : null;
        section(g, "保存景物向导 · 选择场景类型", box == null ? "请先框选景物" : "选区 " + box.dimensions());
        row(g, act("‹ 返回模板管理", () -> { scenePresetPicker = false; home(); }));
        if (box == null) {
            paragraph(g, "当前没有锁定选区，请先用控制器右键两角或脚下定角。", RED);
            return;
        }
        paragraph(g, "景物从 +X(东) 进入、-X(西) 离开。保存后还可在世界里用控制器直接点选轨道中线与停车线。", DIM);
        int midZ = box.width() / 2;
        item(g, "1. 轨道 / 整段常规景物 (TRACK)", "居中 Z=" + midZ + " · open→open · 需留出 9×7 车体净空", false, () -> {
            scenePresetPicker = false;
            sceneryForm(null, new TrainTemplate.Scenery(TrainTemplate.Layer.TRACK, Math.min(4, Math.max(0, box.height() - 1)),
                            midZ, "open", "open", 0, null),
                    "常规铁轨与两侧景色。普通窗景仅显示静态模型、无碰撞，保存后可用“点选轨道中线”微调基准。");
        });
        item(g, "2. 单侧装饰层 (LEFT / RIGHT / 远景)", "可与轨道层用 + 叠加 · 同段须长度与接缝一致", false, () -> {
            scenePresetPicker = false;
            sceneryForm(null, new TrainTemplate.Scenery(TrainTemplate.Layer.RIGHT, Math.min(4, Math.max(0, box.height() - 1)),
                            box.width() + 8, "open", "open", 0, null),
                    "单侧路牌/建筑/山体层。左侧须位于轨道 +Z 侧，右侧须位于 -Z 侧；保存后可直接点选假想轨道中线对齐。");
        });
        item(g, "3. 过渡场景 (SLICE · 换地貌/进出隧道)", "居中 Z=" + midZ + " · 设置不同入口→出口接缝名", false, () -> {
            scenePresetPicker = false;
            sceneryForm(null, new TrainTemplate.Scenery(TrainTemplate.Layer.SLICE, Math.min(4, Math.max(0, box.height() - 1)),
                            midZ, "open", "bore", 0, null),
                    "用于连接两种地貌（如雪原 open → 隧道 bore）。+X 侧对应入口接缝，-X 侧对应出口接缝。");
        });
        item(g, "4. 可停靠站台 (SLICE + 开门侧)", "真实可下车保留容器 · 边沿紧贴车体 · 需设停车线", false, () -> {
            scenePresetPicker = false;
            sceneryForm(null, new TrainTemplate.Scenery(TrainTemplate.Layer.SLICE, 0,
                            box.width() + 4, "open", "open", Math.min(12, Math.max(0, box.length() - 1)), net.minecraft.core.Direction.NORTH),
                    "真实可下车站台。按 9 宽标准车厢计，北侧站台中心 Z=宽+4、南侧 Z=-5；保存后可用控制器直接点选停车线。");
        });
    }

    private void sceneryForm(TrainTemplate t, TrainTemplate.Scenery preset, String hint) {
        TrainTemplate.Scenery s = t != null ? t.scenery() : preset;
        String dialogHint = hint != null ? hint
                : "基准 Y/中心 Z 为相对选框最小角的偏移（可为负或在框外）。点“常用 ›”可切换已有接缝，也可直接输入新接缝名。";
        form(t == null ? "保存景物模板" : "编辑景物参数 · " + t.name(), dialogHint,
                a -> send(t == null ? "saveScene" : "scene", a),
                t == null ? new Field("景物 ID", suggestId("scene")) : new Field("景物 ID", t.name(), List.of(t.name())),
                Field.options("图层", s == null ? "TRACK" : s.layer().name(), "TRACK", "LEFT", "RIGHT", "FAR_LEFT", "FAR_RIGHT", "SLICE"),
                new Field("地板基准 Y", s == null ? 0 : s.baseY()),
                new Field("轨道中心 Z", s == null ? 0 : s.centerZ()),
                Field.editable("入口接缝", s == null ? "open" : s.entry(), seams),
                Field.editable("出口接缝", s == null ? "open" : s.exit(), seams),
                new Field("停车线 X", s == null ? 0 : s.stopLine()),
                Field.options("站台开门侧", s == null || s.side() == null ? "" : s.side().name(), "", "NORTH", "SOUTH"));
    }

    private void markers(GuiGraphics g) {
        if (focus == null) {
            section(g, "组件定位与景物对齐", "请先从模板库选择一项车厢或景物");
            row(g, good("打开模板库", () -> change(0)));
            return;
        }
        String id = focus.name();
        if (!focus.isCar()) {
            var sc = focus.scenery();
            section(g, "景物对齐 · " + id, type(focus) + "  [" + sc.entry() + "→" + sc.exit() + "]  Y=" + sc.baseY() + " Z=" + sc.centerZ());
            drawHealth(g);
            if (!data.getBoolean("Workshop")) {
                paragraph(g, "先前往原建筑，再手持控制器直接点选轨道中线或停车线（世界内实时显示金线与红色车体净空框）。", DIM);
                row(g, good("前往原建筑并查看 3D 净空", () -> send("locate", id, "-1")), act("返回模板库", () -> change(0)));
                return;
            }
            paragraph(g, "点选轨道中线时允许点击选框外的参照方块；红框代表标准 9×7 车体净空，金线代表地板与轨心。", DIM);
            row(g, good("点选轨道中线/基准", () -> send("sceneAlign", id)),
                    act("一键水平居中 Z", () -> send("sceneCenter", id)),
                    act("点选站台停车线", () -> send("sceneStop", id)));
            row(g, call("定位并显示 3D 净空", "locate", id, "-1"),
                    act("编辑图层与接缝", () -> sceneryForm(focus, null, null)),
                    act("前往线路编辑", () -> change(3)));
            section(g, "装饰挂点", "可选，用于记录静态装饰坐标");
            row(g, act("新建装饰标记", () -> form("组件标记 · 右键定位", a ->
                            send("marker", id, a[0], a[1], a[2], a[3], a[4], a[5]),
                    new Field("名称", "deco_1"), new Field("用途", "DECORATION", Arrays.stream(TrainTemplate.Purpose.values()).map(Enum::name).toList(), true),
                    Field.options("朝向", "UP", "NORTH", "SOUTH", "UP", "DOWN", "WEST", "EAST"),
                    new Field("宽度", 1), new Field("高度", 1), new Field("外侧净空", 0))));
            drawMarkerList(g, id);
            return;
        }
        section(g, "车厢标记 · " + id, "地板基准 " + (focus.anchor() == null ? "最低点(含车轮)" : focus.anchor().toShortString()) + "   " + focus.box());
        drawHealth(g);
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
            paragraph(g, "先前往原建筑，再手持控制器右键点选地板基准、出生点或端口标记。", DIM);
            row(g, good("前往原建筑", () -> send("locate", id, "-1")), act("返回模板库", () -> change(0)));
            return;
        }
        paragraph(g, "推荐顺序：① 点选走廊地板基准 → ② 点选至少 1 个出生点 → ③ 按需添加端窗/侧门/设备标记。潜行右键取消。", DIM);
        row(g, good("① 点选地板基准", () -> send("anchor", id)),
                call("恢复最低点基准", "clearAnchor", id),
                good("② 点选出生点", () -> send("spawn", id)));
        row(g, call("查看全部标记", "locate", id, "-1"), act("③ 新建端口/设备标记", () -> form("组件标记 · 右键定位",
                "端窗(END_WINDOW)用于自动封住整列首尾敞开口；设备(DEVICE)名如 lamp/alternator/battery/drive。",
                a -> send("marker", id, a[0], a[1], a[2], a[3], a[4], a[5]),
                new Field("名称", "right"), new Field("用途", "SIDE", Arrays.stream(TrainTemplate.Purpose.values()).map(Enum::name).toList(), true),
                Field.options("朝向", "NORTH", "NORTH", "SOUTH", "UP", "DOWN", "WEST", "EAST"),
                new Field("宽度", 1), new Field("高度", 2), new Field("外侧净空", 3))));
        section(g, "出生点 (" + focus.spawns().size() + ")", "局部坐标 · 从选框最小角起算");
        for (int i = 0; i < focus.spawns().size(); i++) {
            String n = "" + i;
            item(g, "#" + (i + 1) + "    " + focus.spawns().get(i).feet().toShortString(), "移除", false,
                    () -> confirm("移除出生点", "原建筑保持不变", () -> send("removeSpawn", id, n)));
        }
        section(g, "设备与端口 (" + focus.markers().size() + ")", "仅登记位置，通行和供电须在运行中确认");
        drawMarkerList(g, id);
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
        if (plan == null) { line(g, "新建或打开方案后即可按顺序添加车厢", DIM); return; }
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

    private record StepMeta(String entry, String exit, int length, Set<TrainTemplate.Layer> layers, boolean valid) {
        boolean transition() { return valid && !entry.equals(exit); }
        String badge() { return valid ? "[" + entry + "→" + exit + "]" : "[待核对]"; }
    }

    private StepMeta stepMeta(String raw) {
        String firstAlt = raw.split("\\|", -1)[0];
        String[] parts = firstAlt.split("\\+", -1);
        Set<TrainTemplate.Layer> layers = EnumSet.noneOf(TrainTemplate.Layer.class);
        String entry = "", exit = "";
        int len = -1;
        boolean ok = true;
        for (String id : parts) {
            TrainTemplate t = index.get(id);
            if (t == null || t.isCar()) return new StepMeta("?", "?", 0, layers, false);
            var sc = t.scenery();
            layers.add(sc.layer());
            if (len < 0) {
                len = t.box().length();
                entry = sc.entry();
                exit = sc.exit();
            } else if (len != t.box().length() || !entry.equals(sc.entry()) || !exit.equals(sc.exit())) {
                ok = false;
            }
        }
        return new StepMeta(entry, exit, Math.max(0, len), layers, ok && len > 0);
    }

    private boolean canLayerOn(StepMeta base, TrainTemplate candidate) {
        if (!base.valid || candidate.isCar()) return false;
        var sc = candidate.scenery();
        if (candidate.box().length() != base.length || !sc.entry().equals(base.entry) || !sc.exit().equals(base.exit)) return false;
        if (base.layers.contains(sc.layer())) return false;
        if (sc.layer() == TrainTemplate.Layer.SLICE) {
            return base.layers.stream().allMatch(l -> l == TrainTemplate.Layer.TRACK);
        }
        if (base.layers.contains(TrainTemplate.Layer.SLICE)) {
            return sc.layer() == TrainTemplate.Layer.TRACK;
        }
        return true;
    }

    private void editStep(String op, int n) {
        List<String> scenes = new ArrayList<>(library.stream()
                .filter(id -> index.containsKey(id) && !index.get(id).isCar()).toList());
        String requiredEntry = null;
        StepMeta overlayBase = null;
        if (op.equals("insert") && n > 0 && route != null && n - 1 < route.steps().size()) {
            StepMeta prev = stepMeta(route.steps().get(n - 1));
            if (prev.valid) requiredEntry = prev.exit;
        } else if (op.equals("replace") && n > 0 && route != null && n - 1 < route.steps().size()) {
            StepMeta prev = stepMeta(route.steps().get(n - 1));
            if (prev.valid) requiredEntry = prev.exit;
        } else if (op.equals("layer") && route != null && n < route.steps().size()) {
            overlayBase = stepMeta(route.steps().get(n));
        }

        final String wantEntry = requiredEntry;
        final StepMeta base = overlayBase;
        if (wantEntry != null) {
            scenes.sort(Comparator.comparingInt(id -> index.get(id).scenery().entry().equals(wantEntry) ? 0 : 1));
        } else if (base != null) {
            scenes.sort(Comparator.comparingInt(id -> canLayerOn(base, index.get(id)) ? 0 : 1));
        }
        String title = op.equals("layer") ? "叠加图层到 #" + (n + 1)
                : wantEntry != null ? "选择片段 #" + (n + 1) + "（需入口: " + wantEntry + "）"
                : "选择线路片段 #" + (n + 1);
        choose(title, scenes, id -> {
            TrainTemplate t = index.get(id);
            if (t == null || t.isCar()) return "选择";
            var sc = t.scenery();
            String prefix = "";
            if (wantEntry != null) prefix = sc.entry().equals(wantEntry) ? "✓可衔接  " : "需过渡  ";
            else if (base != null) prefix = canLayerOn(base, t) ? "✓可叠加  " : "不兼容  ";
            return prefix + type(t) + " [" + sc.entry() + "→" + sc.exit() + "] " + t.box().length() + "m";
        }, id -> {
            nextStep = n;
            send("step", Integer.toString(n), op, id);
        });
    }

    private Action mode(String label, String mode) {
        if (route.zones().isEmpty()) return call(label, "mode", mode);
        return act(label, () -> confirm("切换线路模式", "将清除当前草稿中的分区设置，保留所有景物片段。", () -> send("mode", mode)));
    }

    private void editZone(int first, String id, int repeat) {
        form("分区从 #" + (first + 1) + " 开始 · 过渡与循环设置",
                "入口到“循环起始段”之间的片段只经过 1 次（作为进场过渡）；从循环起始段到本区末段会持续循环。",
                a -> send("zone", a[0], Integer.toString(first + 1), a[1].equals("单次") ? "once" : a[2]),
                new Field("分区 ID", id), new Field("播放", repeat < 0 ? "单次" : "循环", "循环", "单次"),
                new Field("循环起始段", Math.max(first, repeat) + 1));
    }

    private void zones(GuiGraphics g) {
        section(g, "事件分区与切换流转", "点击已有分区可编辑过渡与循环");
        paragraph(g, "每个区 = [进场过渡(可选, 仅 1 次)] → [循环段 / 单次播完接下区]。切区要求：当前区末段出口 == 目标区首段入口。", DIM);
        int count = route.steps().size();
        for (int i = 0; i < route.zones().size(); i++) {
            var z = route.zones().get(i);
            int end = i + 1 < route.zones().size() ? route.zones().get(i + 1).first() : count;
            StepMeta outMeta = end > 0 && end <= count ? stepMeta(route.steps().get(end - 1)) : new StepMeta("?", "?", 0, EnumSet.noneOf(TrainTemplate.Layer.class), false);
            String flow = z.loops()
                    ? (z.repeat() > z.first() ? "过渡#" + (z.first() + 1) + "–" + z.repeat() + " → " : "")
                            + "循环#" + (z.repeat() + 1) + "–" + end
                    : "单次#" + (z.first() + 1) + "–" + end + (i + 1 < route.zones().size() ? " → 自动接下区" : " → 终点");
            item(g, z.id() + "   [" + (outMeta.valid ? "出口:" + outMeta.exit : "?") + "]",
                    flow, step >= z.first() && step < end, () -> editZone(z.first(), z.id(), z.repeat()));
            if (outMeta.valid && route.zones().size() > 1) {
                List<String> reachable = new ArrayList<>();
                List<String> blocked = new ArrayList<>();
                for (int j = 0; j < route.zones().size(); j++) {
                    if (j == i) continue;
                    var other = route.zones().get(j);
                    StepMeta inMeta = other.first() < count ? stepMeta(route.steps().get(other.first())) : null;
                    if (inMeta != null && inMeta.valid && outMeta.exit.equals(inMeta.entry)) reachable.add(other.id());
                    else if (inMeta != null && inMeta.valid) blocked.add(other.id() + "(需入口" + inMeta.entry + ")");
                }
                String targetLine = "   可切换 → " + (reachable.isEmpty() ? "无" : String.join("、", reachable))
                        + (blocked.isEmpty() ? "" : "   |   不可直切: " + String.join("、", blocked));
                paragraph(g, targetLine, reachable.isEmpty() ? GOLD : DIM);
            }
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
        section(g, "线路与场景过渡", route == null ? "请选择或新建线路" : route.name() + "   关联方案 " + String.join(", ", strings(data, "LineRefs")));
        Action chooseLine = act("选择线路", () -> choose("选择线路", strings(data, "Routes"), id -> send("route", id)));
        Action newLine = act("新建线路", () -> name("新建线路", "line"));
        if (route == null) {
            if (strings(data, "Routes").isEmpty()) row(g, newLine);
            else row(g, chooseLine, newLine);
            return;
        }
        row(g, chooseLine, newLine, act("另存线路", () -> name("复制线路到草稿", "lineCopy")), call("取消关联", "route", ""));
        row(g, route.mode().ordinal(), mode("固定", "FIXED"), mode("无限循环", "INFINITE"),
                mode("随机分支", "RANDOM"), call("事件分区", "mode", "EVENT"));
        String modeExplain = switch (route.mode()) {
            case FIXED -> "固定线路：按顺序播放一次直至终点（相邻段出口须等于下段入口）。";
            case INFINITE -> "无限循环：首尾相连循环播放（末段出口须等于首段入口）。";
            case RANDOM -> "随机分支：同位置可用“随机候选”设多个备选，系统仅在接缝匹配的分支间抽取。";
            case EVENT -> "事件分区：可划分多个场景区，在行车控制中实时触发切换与过渡段。";
        };
        paragraph(g, modeExplain, DIM);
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
        } else if (!lineError.isEmpty()) {
            paragraph(g, "✗ " + lineError, RED);
        }
        row(g, good("+ 追加片段", () -> editStep("insert", route.steps().size())),
                act("在 #" + (step + 1) + " 前插入", () -> editStep("insert", step)),
                act("检查与试车", () -> change(4)));
        if (route.steps().isEmpty()) {
            paragraph(g, "线路暂无片段。点“+ 追加片段”按行驶顺序加入景物，选择器会优先标出可衔接的模板。", GOLD);
            return;
        }
        if (route.mode() == RoutePlan.Mode.EVENT) zones(g);
        StepMeta curMeta = stepMeta(route.steps().get(step));
        section(g, "选中片段 #" + (step + 1) + "  " + curMeta.badge(), route.steps().get(step));
        row(g, act("替换", () -> editStep("replace", step)), act("叠加图层(+)", () -> editStep("layer", step)),
                act("随机候选(|)", () -> editStep("choice", step)), warn("移除", () -> send("stepMove", "" + step, "-1")));
        section(g, "行驶顺序与接缝链", "拖动排序 · 绿✓衔接正常 · 红✗需过渡段");
        StepMeta prevMeta = null;
        for (int i = 0; i < route.steps().size(); i++) {
            int k = i;
            StepMeta meta = stepMeta(route.steps().get(i));
            if (prevMeta != null && prevMeta.valid && meta.valid) {
                if (!prevMeta.exit.equals(meta.entry)) {
                    paragraph(g, "  ✗ 接缝断口：上段出口 [" + prevMeta.exit + "] ≠ 本段入口 [" + meta.entry
                            + "]（请在中间插入 " + prevMeta.exit + "→" + meta.entry + " 过渡段）", RED);
                } else if (prevMeta.transition()) {
                    line(g, "  ↳ 过渡完成 · 接缝 [" + meta.entry + "]", MINT);
                }
            }
            String range = meta.badge() + "  ";
            if (path != null) {
                var p = path.segments().get(i);
                range += (p.stop() < 0 ? "" : "停" + p.stop() + " ") + p.start() + "–" + p.end() + "m";
            } else if (meta.length > 0) {
                range += meta.length + "m";
            }
            String prefix = "#" + (i + 1) + "  " + (meta.transition() ? "[过渡] " : "") + route.steps().get(i);
            item(g, prefix, range, i == step, () -> { step = k; home(); }, "step", i);
            prevMeta = meta;
        }
        if (route.mode() == RoutePlan.Mode.INFINITE && route.steps().size() > 0) {
            StepMeta firstMeta = stepMeta(route.steps().getFirst());
            if (prevMeta != null && prevMeta.valid && firstMeta.valid) {
                if (!prevMeta.exit.equals(firstMeta.entry)) {
                    paragraph(g, "  ✗ 无限循环回环断口：末段出口 [" + prevMeta.exit + "] ≠ 首段入口 [" + firstMeta.entry + "]", RED);
                } else {
                    line(g, "  ↻ 首尾回环正常：[" + prevMeta.exit + "] → #1 [" + firstMeta.entry + "]", MINT);
                }
            }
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
