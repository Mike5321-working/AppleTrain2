package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.train.TrainPlan;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;

import java.util.List;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** Dedicated tool pages for WORKSHOP_PASS (workshop) and MATCH_FLAG (launch & rules). */
final class CreatorPanel extends ControlPanel {
    private final EditorPanel edit;
    private final ConsoleTools tools;

    CreatorPanel(ControlScreen screen, EditorPanel editor) {
        super(screen, "create", new CompoundTag(), "workshop", "launch", "rules");
        edit = editor;
        tools = new ConsoleTools(this);
    }

    @Override String subtitle() {
        return switch (tab) {
            case 0 -> edit.data.getBoolean("Workshop") ? "当前在建造世界" : "当前在出发世界";
            case 2 -> "全服对局规则与玩家操控";
            default -> edit.subtitle();
        };
    }

    @Override void send(String op, String... values) { edit.send(op, values); }

    private void openPlanDialog(boolean releasedOnly) {
        List<String> list = releasedOnly ? strings(edit.data, "Plans") : edit.allPlans();
        if (list.isEmpty()) return;
        form(releasedOnly ? "选择已发布方案" : "打开已有方案",
                releasedOnly ? "仅列出已发布方案，选中后即可配置场地或开局。" : "优先继续同名私人草稿，无草稿则从发布版载入。",
                a -> send("load", a[0]),
                new Field("方案 ID", list.getFirst(), list));
    }

    @Override void body(GuiGraphics g) {
        data = edit.data;
        if (data.getBoolean("Failed")) paragraph(g, data.getString("Status"), RED);
        switch (tab) {
            case 0 -> workshop(g);
            case 1 -> launch(g);
            default -> tools.rulesAndPlayersCommands(g);
        }
    }

    private void workshop(GuiGraphics g) {
        boolean inside = data.getBoolean("Workshop");
        boolean boarded = screen.dispatch() != null && screen.dispatch().data.getBoolean("Boarded");
        section(g, "建造世界传送", inside ? "当前位于 appletrain:workshop" : "虚空工地 · 保存原建筑模板");
        paragraph(g, "潜行右键【建造工地通行证】可不打开界面直接进出建造世界。进入时若背包未带选区工具会自动发放。", DIM);
        if (inside) {
            row(g, good(data.getBoolean("BackHome") ? "返回主世界" : "返回出发世界", edit::leaveWorkshop));
        } else if (boarded) {
            row(g, warn("先离车并返回", screen::leaveTrain));
        } else {
            row(g, good("进入建造世界", () -> send("enter")));
        }

        TrainPlan plan = edit.plan();
        List<String> allPlans = edit.allPlans();
        section(g, "当前列车草稿", plan == null ? "尚未打开方案" : plan.name() + " · " + plan.slots().size() + " 节车");
        Action create = good("新建我的列车", () -> edit.position(true));
        if (plan == null) {
            if (allPlans.isEmpty()) row(g, create);
            else row(g, create, act("打开已有方案", () -> openPlanDialog(false)));
            paragraph(g, "建好车厢和窗景模板后，请使用【列车编组蓝图】编组发布、用【线路与窗景规划书】排布窗景。", DIM);
        } else {
            row(g, create, act("切换方案", () -> openPlanDialog(false)),
                    act("调整主世界起点", () -> edit.position(false)));
            paragraph(g, "当前起点 " + plan.origin().toShortString() + " · 线路 "
                    + (plan.route().isEmpty() ? "未关联" : plan.route()), MINT);
        }

        if (strings(data, "Plans").contains("demo")) {
            section(g, "分区演示草稿", "雪原 → 隧道 → 森林 → 车站");
            row(g, act("基于 demo 创建分区草稿", () ->
                    form("创建分区草稿 · 保留原雪线", a -> screen.tour(a[0]), Field.id("方案与线路 ID", "tour"))));
        }

        tools.workshopDemo(g);
    }

    private void launch(GuiGraphics g) {
        var draft = edit.data;
        var live = screen.dispatch().data;
        if (!live.getBoolean("Overworld")) {
            section(g, "请先返回主世界", "场地与开局配置仅在主世界生效");
            paragraph(g, "请站到大厅安全地面后再右键【场地与对局旗帜】。原建筑留在建造世界。", DIM);
            if (draft.getBoolean("Workshop")) row(g, good("离开建造世界", edit::leaveWorkshop));
            tools.mapCoordCommands(g);
            return;
        }
        if (screen.running() || !"INACTIVE".equals(live.getString("Round"))) {
            section(g, "场地占用中", "请先结束行程或对局");
            paragraph(g, "结束本局或用【行车与观景遥控器】回收列车后，再调整场地与开局。", GOLD);
            tools.stop(g);
            tools.mapCoordCommands(g);
            return;
        }
        if (!draft.getBoolean("Released")) {
            List<String> publishedPlans = strings(draft, "Plans");
            section(g, "先选择已发布方案", publishedPlans.isEmpty() ? "暂无已发布方案" : publishedPlans.size() + " 个已发布方案");
            paragraph(g, publishedPlans.isEmpty()
                    ? "请先用【列车编组蓝图】检查并发布列车方案，再回来布置大厅与开局。"
                    : "请选择一个已发布方案，或先用【列车编组蓝图】发布当前草稿。", GOLD);
            if (!publishedPlans.isEmpty()) row(g, good("选择已发布方案", () -> openPlanDialog(true)));
            tools.mapCoordCommands(g);
            return;
        }
        boolean preview = draft.getBoolean("Proposed");
        String issue = draft.getString("MapIssue");
        boolean ready = !preview && issue.isEmpty();
        String id = edit.plan().name();
        section(g, ready ? "核对玩家并开局 · " + id : preview ? "核对推荐场地范围 · " + id : "布置大厅与准备区 · " + id,
                ready ? "就绪" : preview ? "尚未保存" : "按脚下生成");
        paragraph(g, ready
                ? "下一局使用 " + id + "。让玩家以冒险模式站进准备区并保持不动直到上车。"
                : preview
                ? "以下为推荐主世界坐标，确认后覆盖全服四项地图设置并选用 " + id + "（不会放置方块）。"
                : "站到大厅安全地面：脚下为返回点，向东 4 格为准备区中心（留 5×5 平地），活动区按编组自动计算。", DIM);
        if (!issue.isEmpty()) paragraph(g, issue, GOLD);
        if (live.getInt("AutoStart") > 0) {
            paragraph(g, "已启用自动开局，人数足够时会自动倒计时。改地图前请先关闭。", RED);
            row(g, warn("关闭自动开局", () -> tools.confirmCommand("关闭自动开局", "全服将改为手动开局。", "gameSettings set autoStart 0")));
        }
        if (preview) {
            if (issue.isEmpty() && live.getInt("AutoStart") == 0) {
                row(g, good("保存场地并选为下一局", () -> confirm("更新全服地图",
                        "覆盖大厅、准备区、活动区、旁观点，并将下一局改为 " + id + "。请已建图的团队先备份原坐标。", () -> send("mapApply"))));
            }
            row(g, call("重新取脚下位置", "mapPreview"), call("取消预览", "mapCancel"));
        } else if (!ready) {
            row(g, 0, call("按脚下位置预览地图", "mapPreview"),
                    act("保留原场地，只选图", () -> confirm("下一局选用 " + id, "保留全服现有地图坐标。选图后请核对活动区。", () -> send("select"))),
                    act("切换已发布方案", () -> openPlanDialog(true)));
        } else {
            int waiting = live.getInt("Waiting");
            section(g, "准备区内 " + waiting + " 人", live.getBoolean("InZone")
                    ? (live.getBoolean("Eligible") ? "你已计入人数" : "你在区内，创造和旁观不计入人数")
                    : "你在准备区外");
            paragraph(g, "准备范围   " + draft.getString("ReadyArea") + "   ·   你在 " + draft.getString("Feet"), MINT);
            Action show = good("显示准备区 30 秒", TrainClient::showReadyZone);
            if (live.getBoolean("Creative")) {
                row(g, show, act("仅我切换到冒险模式", () -> confirm("切换自己的游戏模式",
                        "请先落地。你会失去创造飞行能力，进入准备区后将计入开局人数。", () -> send("playMode"))));
            } else {
                row(g, show, act("仅我恢复创造模式", () -> confirm("恢复自己的创造模式",
                        "退出准备人数统计，恢复建造能力。请在对局结束后使用。", () -> send("buildMode"))));
            }
            if (waiting > 0) row(g, 0, good("选择玩法并开局", () -> start(id)), call("刷新场地", "refresh"));
            else paragraph(g, "至少需要 1 人（单人可选探索模式）。站进准备区后再右键【场地与对局旗帜】刷新人数。", GOLD);
            row(g, call("重新预览场地", "mapPreview"), act("切换已发布方案", () -> openPlanDialog(true)), call("刷新", "refresh"));
        }
        section(g, preview ? "待保存的地图坐标" : "当前全服地图坐标",
                preview ? "尚未应用" : "下一局  " + (draft.getString("Selected").isEmpty() ? "默认地图" : draft.getString("Selected")));
        paragraph(g, "大厅  " + draft.getString("Lobby") + "     旁观  " + draft.getString("Observer"), TEXT);
        if (!ready) paragraph(g, "准备区  " + draft.getString("ReadyArea"), TEXT);
        paragraph(g, "活动区  " + draft.getString("PlayArea"), TEXT);

        tools.mapCoordCommands(g);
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
