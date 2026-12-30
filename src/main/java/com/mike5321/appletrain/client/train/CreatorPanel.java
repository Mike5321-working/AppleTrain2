package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.train.TrainBox;
import com.mike5321.appletrain.train.TrainPlan;
import com.mike5321.appletrain.train.TrainTemplate;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** One next action from the server's current draft, with optional detail kept below it. */
final class CreatorPanel extends ControlPanel {
    private final EditorPanel edit;
    private final ConsoleTools tools;
    private boolean more, animate = true;

    CreatorPanel(ControlScreen screen, EditorPanel editor) {
        super(screen, "create", new CompoundTag(), "course", "launch", "tools");
        edit = editor;
        tools = new ConsoleTools(this);
    }

    @Override String subtitle() { return tab == 2 ? "按用途展开" : edit.subtitle(); }
    @Override void send(String op, String... values) { edit.send(op, values); }
    private Action pro(String label, int index) { return act(label, () -> screen.professional("edit", index)); }
    private Action enter() { return good("进入建造世界", () -> send("enter")); }

    private void step(GuiGraphics g, int step, String title, String help) {
        if (tab == 0) CreatorArt.progress(this, g, step);
        section(g, (tab == 0 ? step + " / 9   " : "") + title, "");
        paragraph(g, help, DIM);
    }

    @Override void body(GuiGraphics g) {
        if (tab == 2) { tools.render(g); return; }
        data = edit.data;
        TrainPlan plan = edit.plan();
        boolean inside = data.getBoolean("Workshop");
        if (data.getBoolean("Failed")) paragraph(g, data.getString("Status"), RED);
        if (tab == 1) { launch(g); return; }
        TrainTemplate focus = edit.focus();
        if (plan == null) {
            step(g, 1, "先给第一列车建一份草稿", "草稿记录用哪几节车、窗外看什么。建造世界保存原作，主世界生成试车副本。第一次建议使用创造模式和超平坦新存档。");
            Action create = good("新建我的列车", () -> edit.position(true));
            if (strings(data, "Plans").isEmpty() && strings(data, "Drafts").isEmpty())
                row(g, 0, create, act("查看制作步骤", screen::toggleGuide));
            else row(g, 0, create, act("打开已有方案", edit::openPlan));
            if (inside) paragraph(g, "你已在建造世界。现在新建草稿会保留当前选区。", MINT);
            else paragraph(g, "想先看场地？点顶部「进入建造世界」，自动领取控制器。按 K 回到这里。", MINT);
            CreatorArt.car(this, g);
            paragraph(g, "先完成一节车厢和一段窗景，试车后再设置大厅和开局。上方进度条中，金色是当前步骤，绿色是已走过的步骤。", DIM);
        } else if (data.getBoolean("Busy")) {
            step(g, 5, "服务器正在复核", "正在检查候选、接缝和放车位置。完成后此页自动更新。");
        } else if (!strings(data, "ChangedTemplates").isEmpty()) {
            step(g, 5, "原模板已更新", "请与组员核对 " + String.join("、", strings(data, "ChangedTemplates")) + "，刷新后重新检查。");
            row(g, good("核对后刷新", edit::refreshSources), pro("查看模板", 0));
        } else if (inside && (data.contains("Box") || data.contains("FirstCorner"))) {
            boolean scene = !plan.slots().isEmpty();
            step(g, scene ? 4 : 2, "保存自己的建筑", data.contains("Box") ?
                    "选区已锁定。先关闭面板完成建筑，再按 K 保存。若用了羊毛框，底层与顶层分别和两圈羊毛齐平。"
                    : "已选第一角。用控制器右键建筑另一端的对角方块，再按 K。");
            if (data.contains("Box")) row(g, scene ? 1 : 0, good("保存为车厢", edit::saveCar), good("保存为景物", edit::saveScene));
            else row(g, call("用脚下位置定第二角", "corner"));
            row(g, act("取消选区，保留建筑", () -> confirm("清除选区", "原建筑和羊毛会保留。", () -> send("tool"))));
            if (scene) sceneLesson(g); else carLesson(g);
        } else if (plan.slots().isEmpty()) {
            boolean car = focus != null && focus.isCar() && !data.contains("Edition");
            if (!car) {
                step(g, 2, "制作第一节车厢", inside ? "生成标准车厢可直接改建。想自己搭建，在下方新建羊毛框。已有建筑可手持控制器右键两角。"
                        : "建造世界是虚空工地。进入后按 K，选择生成标准车厢或用羊毛框从零搭建。");
                row(g, 0, inside ? good("生成标准车厢", edit::carFrame) : enter(), act("选已有车厢", edit::appendCar));
            } else if (focus.anchor() == null || focus.spawns().isEmpty()) {
                boolean anchor = focus.anchor() == null;
                step(g, 2, anchor ? "对齐地板高度" : "标出玩家出生点", anchor ?
                        "点击下方按钮，手持控制器右键走廊地板。用这一层对齐前后车厢。" :
                        "面向玩家上车后要看的方向，右键坚实地板。可连续添加，潜行右键结束，再按 K。");
                row(g, inside ? call(anchor ? "点选地板基准" : "点选出生点", anchor ? "anchor" : "spawn", focus.name())
                        : call("前往原建筑", "locate", focus.name(), "-1"), act("换一节车厢", edit::appendCar));
            } else {
                step(g, 3, "把 " + focus.name() + " 加入编组", "地板基准已设置，有 " + focus.spawns().size() + " 个出生点。编组决定从车头到车尾的顺序。");
                row(g, 0, call("加入第 1 节", "slot", "1", focus.name()), act("选其他车厢", edit::appendCar));
                if (inside) row(g, call("继续添加出生点", "spawn", focus.name()), call("定位原建筑", "locate", focus.name(), "-1"));
            }
            carLesson(g);
        } else if (!edit.hasSpawn()) {
            step(g, 3, "编组缺少出生点", "请打开车厢标记页，选择车厢，在有两格净空的地板上标出出生点。");
            row(g, pro("车厢标记", 1), pro("调整编组", 2));
        } else if (data.getBoolean("Released")) {
            launch(g);
        } else if (data.getBoolean("CheckedAll")) {
            boolean tested = data.getBoolean("BoardedPreview");
            step(g, tested ? 7 : 6, tested ? "试车已回收，发布给地图组" : "检查通过，上车试跑",
                    tested ? "发布会更新共用方案。接下来可以设置地图和正式开局。" :
                    inside ? "先返回主世界，再按 K 启动草稿试车。原建筑和草稿会保留。" :
                    "列车就绪后点「直接上车」，再按 K 发车。检查车门和窗景后，离车并回收。");
            Action test = inside ? good("返回出发世界", edit::leaveWorkshop) : good("启动草稿试车", screen::preview);
            row(g, tested ? 1 : 0, test, act(tested ? "发布草稿" : "跳过试车并发布", edit::publish));
            row(g, call("重新检查", "check"), pro("查看检查详情", 4));
        } else if (!edit.linked()) {
            boolean loop = focus != null && !focus.isCar() && !focus.scenery().station()
                    && focus.scenery().entry().equals(focus.scenery().exit());
            step(g, 4, "制作窗外的地图", loop ? focus.name() + " 的入口和出口相同，可以循环。改建原作后请重新检查。"
                    : "已编入 " + plan.slots().size() + " 节车。生成一段直道，或沿轨道搭建自己的景物。");
            row(g, 0, loop ? good("用它创建循环线路", () -> edit.loop(focus.name())) :
                    inside ? good("生成直道窗景", edit::landscape) : enter(), call("不加窗景，检查车体", "check"));
            if (loop) row(g, call("前往原作加景物", "locate", focus.name(), "-1"), pro("拼接多段窗景", 3));
            else row(g, act("追加车厢", edit::appendCar), pro("编辑线路", 3));
            sceneLesson(g);
        } else {
            step(g, 5, "检查整列车和线路", plan.slots().size() + " 节车 · 线路 " + plan.route() + "。服务器会检查接缝、窗景净空和主世界放车位置。");
            row(g, 0, call("检查全部", "check"), act("调整主世界起点", () -> edit.position(false)));
            if (!data.getString("Target").isEmpty()) row(g, call("定位错误原作", "locateFault", data.getString("Target")));
            row(g, pro("修改线路", 3), pro("调整编组", 2), pro("检查详情", 4));
            sceneLesson(g);
        }
        if (inside && (data.contains("Frame") || plan == null || !data.getBoolean("Released"))) {
            edit.woolFrame(this, g, data.contains("Box") ? TrainBox.load(data.getCompound("Box")) : null);
        }
        gap();
        row(g, act(more ? "收起更多操作" : "更多操作  ▾", () -> more = !more));
        if (more) {
            row(g, act("新建列车", () -> edit.position(true)), act("切换方案", edit::openPlan), pro("模板库", 0));
            if (plan != null) row(g, act("调整起点", () -> edit.position(false)), pro("试车与发布", 4));
            row(g, pro("组件标记", 1), pro("列车编组", 2), pro("线路编辑", 3));
            row(g, act("行车与示例", () -> screen.professional("dispatch", 0)), act("管理工具", () -> screen.professional("create", 2)));
            if (inside) row(g, call("重新领控制器并清空选区", "tool"));
        }
    }

    private void carLesson(GuiGraphics g) {
        section(g, "标准车厢侧视图", "西端车头  ←  16 × 7 × 9  →  东端车尾");
        CreatorArt.car(this, g);
        paragraph(g, "从底部往上两格铺地板。首尾各留至少 1 格宽、2 格高的贯通口。侧门贴外墙，朝向站台。出生点上方留两格空气。", DIM);
    }

    private void sceneLesson(GuiGraphics g) {
        section(g, "轨道剖面与车窗示意", "车体固定在主世界");
        CreatorArt.scenery(this, g, animate);
        paragraph(g, "标准直道长 32、高 14、宽 25。以最小角为零，地板 Y=4、中线 Z=12。红框内 Y=2…8、Z=8…16 留空。树木、灯柱放两侧。", DIM);
        paragraph(g, "东端是入口，西端是出口。上一段出口名要与下一段入口名相同。直道 → 进隧道 → 出隧道可接回直道。", DIM);
        row(g, act(animate ? "暂停窗景示意" : "播放窗景示意", () -> animate = !animate));
    }

    private void launch(GuiGraphics g) {
        var draft = edit.data;
        var live = screen.dispatch().data;
        if (!live.getBoolean("Overworld")) {
            step(g, 8, "回主世界布置大厅", "在大厅安全地面打开 K，选择地图设置。原建筑留在建造世界。");
            if (draft.getBoolean("Workshop")) row(g, good("离开建造世界", edit::leaveWorkshop));
            return;
        }
        if (screen.running() || !"INACTIVE".equals(live.getString("Round"))) {
            paragraph(g, "场地已占用，结束行程并等待回收后再设置地图。", GOLD);
            row(g, act("前往行车控制", () -> screen.jump("dispatch", 0)));
            tools.stop(g);
            return;
        }
        if (!draft.getBoolean("Released")) {
            paragraph(g, "请打开已发布的方案，或先检查并发布自己的草稿。", GOLD);
            row(g, act("打开方案", edit::openPlan), pro("试车与发布", 4));
            return;
        }
        boolean preview = draft.getBoolean("Proposed");
        String issue = draft.getString("MapIssue");
        boolean ready = !preview && issue.isEmpty();
        String id = edit.plan().name();
        step(g, ready ? 9 : 8, ready ? "核对玩家并开局" : preview ? "核对推荐范围" : "布置大厅与准备区",
                ready ? "下一局使用 " + id + "。让玩家以冒险模式站进准备区，留在原地直到上车。角色由玩法分配，上车位置取自车厢出生点。" :
                preview ? "以下为待保存的主世界坐标。会替换全服四项地图设置并选用 " + id + "，不会放置方块或立即开局。"
                        : "请在安全地面站好。脚下作大厅返回点，向东 4 格是准备区中心，周围留出 5×5 平地。活动区按最长编组和站台计算。");
        if (!issue.isEmpty()) paragraph(g, issue, GOLD);
        if (live.getInt("AutoStart") > 0) {
            paragraph(g, "已启用自动开局，人数足够时会自动倒计时。改地图前请先关闭。", RED);
            row(g, warn("关闭自动开局", () -> tools.confirmCommand("关闭自动开局", "全服将改为手动开局。", "gameSettings set autoStart 0")));
        }
        if (!preview && !ready) row(g, 0, call("按脚下位置预览地图", "mapPreview"),
                act("保留原场地，只选图", () -> confirm("下一局选用 " + id, "保留全服现有地图坐标。选图后请核对活动区。", () -> send("select"))));
        if (ready) {
            int waiting = live.getInt("Waiting");
            section(g, "准备区内 " + waiting + " 人", live.getBoolean("InZone") ?
                    live.getBoolean("Eligible") ? "你已计入人数" : "你在区内，创造和旁观不计入人数" : "你在准备区外");
            paragraph(g, "准备范围   " + draft.getString("ReadyArea") + "   ·   你在 " + draft.getString("Feet"), MINT);
            Action show = good("显示准备区 30 秒", TrainClient::showReadyZone);
            if (live.getBoolean("Creative")) row(g, show, act("仅我切换到冒险模式", () -> confirm("切换自己的游戏模式",
                    "请先落地。你会失去创造飞行能力，进入准备区后将计入开局人数。", () -> send("playMode"))));
            else row(g, show, act("仅我恢复创造模式", () -> confirm("恢复自己的创造模式",
                    "退出准备人数统计，恢复建造能力。请在对局结束后使用。", () -> send("buildMode"))));
            if (waiting > 0) row(g, 0, good("选择玩法并开局", () -> start(id)), call("刷新场地", "refresh"));
            else paragraph(g, "至少需要 1 人。单人可选择探索模式。站进准备区再按 K，人数会自动刷新。", GOLD);
        }
        section(g, preview ? "待保存的地图" : "当前全服设置", preview ? "尚未应用" : "下一局  " + (draft.getString("Selected").isEmpty() ? "默认地图" : draft.getString("Selected")));
        paragraph(g, "大厅  " + draft.getString("Lobby") + "     旁观  " + draft.getString("Observer"), TEXT);
        if (!ready) paragraph(g, "准备区  " + draft.getString("ReadyArea"), TEXT);
        paragraph(g, "活动区  " + draft.getString("PlayArea"), TEXT);
        if (preview) {
            if (issue.isEmpty() && live.getInt("AutoStart") == 0) row(g, good("保存场地并选为下一局", () -> confirm("更新全服地图",
                    "覆盖大厅、准备区、活动区、旁观点，并将下一局改为 " + id + "。请已建图的团队先备份原坐标。", () -> send("mapApply"))));
            row(g, call("重新取脚下位置", "mapPreview"), call("取消预览", "mapCancel"));
        } else if (ready) row(g, call("重新预览场地", "mapPreview"), act("自由运行", () -> screen.professional("dispatch", 0)));
        if (tab == 1) row(g, act("自定义坐标与规则", () -> change(2)), call("刷新", "refresh"));
    }

    private void start(String id) {
        form("正式开局 · " + id, "探索适合单人体验。多人推理请选对应玩法。请先备份背包和世界。", a -> {
            int count = screen.dispatch().data.getInt("Waiting");
            int min = switch (a[0]) { case "discovery" -> 1; case "loose_ends" -> 2; default -> 6; };
            if (count < min || Integer.parseInt(a[2]) < 1) {
                form("尚不能开局", "所选玩法至少需要 " + min + " 人，当前 " + count + " 人。时长至少 1 分钟。确认后重新选择。", unused -> start(id));
                return;
            }
            confirm("确认正式开局 · " + id, option(a[0]) + " · " + option(a[1]) + " · " + a[2] + " 分钟 · 当前 " + count
                    + " 人。将拼车、传送准备区玩家并按规则处理背包。请留在准备区直到上车。",
                    () -> send("mapStart", a[0], a[1], a[2], "" + count));
        }, Field.options("玩法", "discovery", "discovery", "loose_ends", "murder", "secret_murder"),
                Field.options("时段", "day", "day", "sundown", "night"), Field.number("分钟", 5));
    }
}
