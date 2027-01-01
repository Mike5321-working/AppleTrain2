package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.train.TrainTemplate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;
import java.util.function.Function;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** Fixed command forms use vanilla's command connection and the existing permission-checked Brigadier tree. */
final class ConsoleTools {
    private final ControlPanel p;

    ConsoleTools(ControlPanel p) { this.p = p; }

    private void execute(String command) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        p.screen.onClose();
        connection.sendCommand("appletrain:" + command);
    }

    void confirmCommand(String title, String description, String command) {
        p.confirm(title, description + " 执行后请看聊天栏。", () -> execute(command));
    }

    private Action info(String label, String path) { return act(label, () -> execute(path)); }
    private Action apply(String label, String hint, String path) { return act(label, () -> confirmCommand(label, hint, path)); }

    private Action fields(String label, String hint, Function<String[], String> path, Field... fields) {
        return act(label, () -> p.form(label, hint, values -> {
            StringBuilder summary = new StringBuilder();
            for (int i = 0; i < fields.length; i++) {
                String value = values[i];
                if (!value.matches("[\\p{IsHan}a-zA-Z0-9_.:+-]+")) {
                    p.form("请检查输入", fields[i].name() + " 需要单个名称或数值，不支持空格和选择器。", a -> {});
                    return;
                }
                summary.append(fields[i].name()).append(" ").append(fields[i].display(value)).append("  ");
            }
            confirmCommand(label, summary + "。 " + hint, path.apply(values));
        }, fields));
    }

    private Action form(String label, String hint, String path, Field... fields) {
        return fields(label, hint, a -> path + " " + String.join(" ", a), fields);
    }

    private static Field onOff() { return Field.options("设置", "true", "true", "false"); }
    private static Field time() { return Field.options("时段", "day", "day", "sundown", "night"); }
    private static Field player() {
        var conn = Minecraft.getInstance().getConnection();
        var list = conn == null ? List.<String>of() : conn.getOnlinePlayers().stream()
                .map(entry -> entry.getProfile().getName()).sorted().toList();
        return list.isEmpty() ? new Field("玩家名", "") : new Field("在线玩家", list.getFirst(), list);
    }

    private static Field pickId(String label, List<String> choices) {
        return choices.isEmpty() ? Field.id(label, "") : new Field(label, choices.getFirst(), choices);
    }

    private boolean inOverworld() {
        var d = p.screen.dispatch();
        return d == null || d.data.getBoolean("Overworld");
    }

    void stop(GuiGraphics g) {
        var d = p.screen.dispatch();
        if (d != null && d.data.getBoolean("Overworld") && !d.data.getString("Round").equals("INACTIVE")) {
            p.row(g, warn("结束本局", () -> confirmCommand("结束对局", "全体玩家进入正常结算。开局准备期间会取消开局。", "stop")));
        }
    }

    /** Demo creation/expansion, rollback, and train status commands (Rules & Tools tab). */
    void workshopDemo(GuiGraphics g) {
        p.section(g, "演示工程与工地维护", "提交后在聊天栏查看结果");
        p.row(g, info("列车与存档状态", "train status"),
                form("创建基础演示车", "在建造世界和主世界生成基础雪线演示工程（请确认空地）。", "train demo create",
                        Field.number("工地 X", 0), Field.number("工地 Y", 80), Field.number("工地 Z", 0),
                        Field.number("车头 X", 0), Field.number("地板 Y", 100), Field.number("中线 Z", 64)),
                form("创建扩展示例", "额外生成双线副车与能源示例。默认工地 Z=168 避免与基础演示重叠。", "train demo expand",
                        Field.number("工地 X", 0), Field.number("工地 Y", 80), Field.number("工地 Z", 168),
                        Field.number("车头 X", 0), Field.number("地板 Y", 100), Field.number("中线 Z", 64)));
        p.row(g, apply("重试演示回滚", "仅回收未完成的演示工程。", "train demo rollback"),
                apply("重试回收列车", "回收卡住的独立运行列车，请确认全员已撤离。", "train end"));
    }

    /** Template query commands (Templates tab). */
    void templateCommands(GuiGraphics g, List<String> cars) {
        p.section(g, "模板后台查询", "在聊天栏输出列表或引用关系");
        p.row(g, info("车厢模板列表", "train car list"),
                form("查车厢引用", "查看车厢模板被哪些方案引用。", "train car refs", pickId("车厢 ID", cars)));
    }

    /** Template parameter lookup (Markers tab). */
    void markerInfoCommand(GuiGraphics g, TrainTemplate focus) {
        if (focus == null) return;
        p.gap();
        p.row(g, info("在聊天栏查看模板完整参数", "train car info " + focus.name()));
    }

    /** Published plan commands (Formation tab). */
    void planCommands(GuiGraphics g, List<String> plans) {
        p.section(g, "方案后台命令", "查询或清理已发布方案");
        p.row(g, info("全部已发布方案", "train plan list"),
                form("查看方案详情", "在聊天栏显示已发布方案的编组与坐标。", "train plan info", pickId("方案 ID", plans)),
                form("删除已发布方案", "若该方案被选为下一局需先取消选图。", "train plan delete", pickId("方案 ID", plans)),
                apply("取消模块化选图", "清除当前选定的模块化列车方案，不影响已发布方案。", "train unselect"));
    }

    /** Visuals, timer, and status commands (Dispatch tab). */
    void visualCommands(GuiGraphics g) {
        p.section(g, "画面、天气与计时", "提交后在聊天栏显示结果");
        if (!inOverworld()) {
            p.paragraph(g, "画面与计时设置影响主世界，请返回主世界后再执行。", GOLD);
            p.row(g, info("列车状态", "train status"));
            return;
        }
        p.row(g, info("画面状态", "setVisual info"), info("剩余时间", "setTimer info"), info("列车状态", "train status"));
        p.row(g, form("切换时段", "修改列车视野中的时段。", "setVisual time", time()),
                form("设置对局计时", "修改当前对局计时，设为 0 可能立即结束本局。", "setTimer",
                        Field.number("分钟 0–240", 5), Field.number("秒 0–59", 0)));
        p.row(g, form("雪景", "修改全服视觉效果。", "setVisual snow", onOff()),
                form("雾效", "修改全服视觉效果。", "setVisual fog", onOff()),
                form("显示仪表", "切换列车 HUD。", "setVisual hud", onOff()));
        p.row(g, apply("重置画面预设", "恢复当前地图预设的视觉效果。", "setVisual resetMapEffects"),
                apply("重试回收列车", "回收异常卡住的独立运行列车。", "train end"));
    }

    /** Side-train docking & event zone commands (Dispatch tab). */
    void eventDirector(GuiGraphics g) {
        if (!inOverworld()) {
            p.paragraph(g, "副车接驳与事件分区作用于主世界列车，请先返回主世界。", GOLD);
            p.row(g, info("列车状态", "train status"));
            return;
        }
        p.section(g, "接驳调试指令", "随机配对请用上方「NPC 列车库」");
        p.row(g, info("副车状态", "train side status"),
                form("演示副车进场", "需要扩展示例 (freight) 和运行中的主车。", "train side start", Field.number("偏差 -8…8", 0)),
                form("指定副车接近", "调试已发布方案。两车的指定侧门下均须有对接方块。", "train side approach",
                        Field.id("副车方案", "freight"), Field.number("主车车号", 3), Field.id("主车门", "right"),
                        Field.number("副车车号", 2), Field.id("副车门", "left"), Field.number("偏差", 0)));
        p.row(g, form("副车接驳动作", "对齐、对接、离去、取消或归还乘客。", "train side",
                Field.options("动作", "align", "align", "dock", "leave", "cancel", "return")));

        p.section(g, "事件分区", "要求当前运行的是事件分区模式线路");
        p.row(g, form("切换事件分区", "要求当前运行的是事件分区模式线路。", "train zone", Field.id("分区 ID", "")));
    }

    private Action area(String label, String key) {
        var at = Minecraft.getInstance().player.blockPosition();
        // Vec3Argument centers integer X/Z values. Decimal notation keeps the requested block boundaries.
        return fields(label, "填写范围最小角和最大角。最大角不包含在内。例如 0 到 5 覆盖第 0 至 4 格。", a ->
                "mapVariables set " + key + " " + a[0] + ".0 " + a[1] + " " + a[2] + ".0 " + a[3] + ".0 " + a[4] + " " + a[5] + ".0",
                Field.number("起点 X", at.getX()), Field.number("起点 Y", at.getY()), Field.number("起点 Z", at.getZ()),
                Field.number("终点 X", at.getX() + 5), Field.number("终点 Y", at.getY() + 4), Field.number("终点 Z", at.getZ() + 5));
    }

    private Action point(String label, String key) {
        var me = Minecraft.getInstance().player;
        return form(label, "默认取你当前的站位和朝向。修改后会影响全服。", "mapVariables set " + key,
                new Field("X", me.getX()), new Field("Y", me.getY()), new Field("Z", me.getZ()),
                new Field("水平角", me.getYRot()), new Field("俯仰角", me.getXRot()));
    }

    /** Manual map coordinate commands (Setup & Launch advanced collapsible). */
    void mapCoordCommands(GuiGraphics g) {
        p.section(g, "手动场地坐标", "推荐用【标定杖】在主世界直接点选");
        p.row(g, info("查看地图设置", "mapVariables info"),
                apply("取消模块化选图", "清除当前选定的模块化列车方案，开局前需重新选定。", "train unselect"),
                warn("强制结算", () -> confirmCommand("强制结束", "仅在正常结算失败时使用。所有参赛者将被强制结算。", "stop force")));
        if (!inOverworld()) {
            p.paragraph(g, "手动修改场地坐标需回到主世界。", GOLD);
            return;
        }
        if (p.screen.running() || (p.screen.dispatch() != null && !"INACTIVE".equals(p.screen.dispatch().data.getString("Round")))) {
            p.paragraph(g, "请先结束对局并回收列车，再手动调整场地坐标。", GOLD);
            return;
        }
        p.row(g, point("大厅返回点", "spawnPosition"), point("旁观点", "spectatorSpawnPosition"));
        p.row(g, area("准备区", "readyArea"), area("活动区", "playArea"));
    }

    /** Game rules, manual start & player commands (Rules & Tools tab). */
    void rulesAndPlayersCommands(GuiGraphics g) {
        if (!inOverworld()) {
            p.paragraph(g, "游戏规则与玩家操控作用于主世界，请先返回主世界。", GOLD);
            return;
        }
        stop(g);
        p.section(g, "开局与玩法规则", "全服生效，提交后在聊天栏确认");
        p.row(g, info("当前游戏规则", "gameSettings info"));
        p.row(g, fields("默认玩法与时段", "用于自动开局，立即更新地图效果。",
                        a -> "mapVariables set gameModeAndMapEffect appletrain:" + a[0] + " appletrain:harpy_express_" + a[1],
                        Field.options("玩法", "journey", "journey"), time()),
                form("自动开局倒计时", "0 关闭，1–60 秒。人数足够会自动开局并分发人物卡。", "gameSettings set autoStart", Field.number("秒", 0)));
        p.row(g, form("活动边界", "切换玩家边界限制。", "gameSettings set bounds", onOff()),
                form("玩法限制", "更改服务器玩法限制。", "gameSettings set restrictions", onOff()));

        p.section(g, "玩家操控与命令行开局", "对局测试与房间门管理");
        p.row(g, fields("给自己客房钥匙", "输入完整锁名。", a -> "giveRoomKey \"" + a[0] + "\"", new Field("锁名", "")),
                apply("切换附近小门", "翻转附近 250 格水平、上下 10 格内已加载的小门。", "updateDoors"));
        p.row(g, fields("命令开单人/测试局", "使用已选列车启动 1–40 人测试局。",
                        a -> "start test appletrain:harpy_express_" + a[0] + " " + a[1],
                        time(), Field.number("分钟", 10)),
                fields("命令开正式局", "使用已选模块化列车方案启动白榆线正式局（6–40 人）。",
                        a -> "start appletrain:" + a[0] + " appletrain:harpy_express_" + a[1] + " " + a[2],
                        Field.options("玩法", "journey", "journey"),
                        time(), Field.number("分钟", 10)),
                warn("强制结算", () -> confirmCommand("强制结束", "仅在正常结算失败时使用。所有参赛者将被强制结算。", "stop force")));
    }
}
