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
    private static Field role() { return Field.options("角色", "killer", "killer", "vigilante"); }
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

    /** Commands for WORKSHOP_PASS (工地通行证): demo creation/expansion, rollback, status. */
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

    /** Commands for TRAIN_CONTROLLER (列车选区与模板器). */
    void templateCommands(GuiGraphics g, List<String> cars, List<String> sceneries) {
        p.section(g, "模板后台查询", "在聊天栏输出列表或引用关系");
        p.row(g, info("车厢模板列表", "train car list"),
                info("景物模板列表", "train scenery list"),
                form("查车厢引用", "查看车厢模板被哪些方案引用。", "train car refs", pickId("车厢 ID", cars)),
                form("查景物引用", "查看景物模板被哪些线路引用。", "train scenery refs", pickId("景物 ID", sceneries)));
    }

    /** Command for COMPONENT_MARKER (组件与景物标记器). */
    void markerInfoCommand(GuiGraphics g, TrainTemplate focus) {
        if (focus == null) return;
        p.gap();
        p.row(g, info("在聊天栏查看模板完整参数", (focus.isCar() ? "train car info " : "train scenery info ") + focus.name()));
    }

    /** Commands for TRAIN_BLUEPRINT (列车编组蓝图). */
    void planCommands(GuiGraphics g, List<String> plans) {
        p.section(g, "方案后台命令", "查询或清理已发布方案");
        p.row(g, info("全部已发布方案", "train plan list"),
                form("查看方案详情", "在聊天栏显示已发布方案的编组与坐标。", "train plan info", pickId("方案 ID", plans)),
                form("删除已发布方案", "若该方案被选为下一局需先取消选图。", "train plan delete", pickId("方案 ID", plans)),
                apply("取消模块化选图", "下一局改回旧地图复制规则，不影响已发布方案。", "train unselect"));
    }

    /** Commands for ROUTE_PLANNER (线路与窗景规划书). */
    void routeCommands(GuiGraphics g, List<String> routes) {
        p.section(g, "线路后台命令", "查询、接缝检查或删除已发布线路");
        p.row(g, info("全部已发布线路", "train route list"),
                form("查看线路详情", "在聊天栏显示线路模式与全部片段。", "train route info", pickId("线路 ID", routes)),
                form("线路接缝检查", "快速验证该线路的接缝衔接与样例长度。", "train route check", pickId("线路 ID", routes)),
                form("删除线路", "被方案引用的线路会拒绝删除。", "train route delete", pickId("线路 ID", routes)));
    }

    /** Commands for TRAIN_REMOTE (行车与观景遥控器): visuals, timer, status. */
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
                form("旧图视觉速度", "仅用于非模块化旧图，模块化列车请用上方调速。", "setVisual trainSpeed", Field.number("速度", 72)),
                apply("重试回收列车", "回收异常卡住的独立运行列车。", "train end"));
    }

    private Action fault(String label, String action) {
        return fields(label, "输入车厢号和设备标记名。只修改故障状态，不重建损坏的方块。",
                a -> "train power device " + a[0] + " " + a[1] + " " + action,
                Field.number("车号", 1), Field.id("设备标记名", ""));
    }

    /** Commands for POWER_TABLET (列车能源调度器, OP 2). */
    void powerCommands(GuiGraphics g) {
        p.section(g, "管理员供电命令", "作用于主世界当前运行中的列车");
        p.row(g, info("查看供电状态", "train power status"),
                apply("启用本趟能源调度", "要求车头标有发电和牵引设备。", "train power enable"),
                form("应用供电预设", "快速切换全车电力分配方案。", "train power preset",
                        Field.options("预设", "travel", "travel", "all", "unload", "fast", "off")));
        p.row(g, form("乘客调度权限", "开启后车内乘客可自行修改供电分配。", "train power passengers", onOff()),
                form("模拟照明停电", "影响本趟受控灯具，关闭后恢复正常供电。", "train power outage", onOff()),
                form("备用电池放电", "切换是否允许备用电池向电网放电。", "train power reserve", onOff()));
        p.row(g, fault("模拟设备故障", "fail"), fault("解除设备故障", "fix"));
    }

    /** Commands for EVENT_DIRECTOR (副车与事件导演杖): side train, combat, zones, external compat. */
    void eventDirector(GuiGraphics g) {
        if (!inOverworld()) {
            p.paragraph(g, "副车接驳、交战与外设调度均作用于主世界列车，请先返回主世界。", GOLD);
            p.row(g, info("列车状态", "train status"), info("检查兼容模组", "train compat status"));
            return;
        }
        p.section(g, "双线接驳与副车", "需主世界正在运行的独立列车");
        p.row(g, info("副车状态", "train side status"),
                form("演示副车进场", "需要扩展示例 (freight) 和运行中的主车。", "train side start", Field.number("偏差 -8…8", 0)),
                form("指定副车接近", "填写副车方案及主/副车已标记的侧门名。", "train side approach",
                        Field.id("副车方案", "freight"), Field.number("主车车号", 3), Field.id("主车门", "right"),
                        Field.number("副车车号", 2), Field.id("副车门", "left"), Field.number("偏差", 0)));
        p.row(g, form("副车接驳动作", "对齐、对接、离去、取消或归还乘客。", "train side",
                Field.options("动作", "align", "align", "dock", "leave", "cancel", "return")));

        p.section(g, "交战、损伤与事件分区", "G 键瞄准射击（非和平模式）");
        p.row(g, info("损伤日志", "train combat log"),
                form("交战模式", "仅限独立运行，实战 (hostile) 会造成车体破坏。", "train combat",
                        Field.options("模式", "peace", "peace", "drill", "hostile")),
                form("切换事件分区", "要求当前运行的是事件分区模式线路。", "train zone", Field.id("分区 ID", "")));
        p.row(g, form("按日志修复损伤", "填写损伤日志中的车号与局部坐标。", "train combat repair",
                Field.options("位置", "main", "main", "guest", "air"),
                Field.number("车号", 1), Field.number("X", 0), Field.number("Y", 0), Field.number("Z", 0)));

        p.section(g, "外设与空邮兼容", "Create 电机与飞行模组");
        p.row(g, info("检查兼容模组", "train compat status"),
                info("电机状态", "train compat motor status"),
                info("空邮状态", "train compat air status"));
        p.row(g, apply("安装电机", "需要 Create 与兼容车体。", "train compat motor fit"),
                apply("拆除电机", "拆除本趟安装的电机。", "train compat motor remove"),
                form("空邮调度", "需已安装兼容飞行模组，请先检查空邮状态。", "train compat air",
                        Field.options("动作", "launch", "launch", "match", "pass", "trail", "climb", "dock", "cancel", "leave", "disable")));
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

    /** Manual map coordinate & reset commands for MATCH_FLAG Tab 0. */
    void mapCoordCommands(GuiGraphics g) {
        p.section(g, "手动坐标与旧图重置", "常规建图推荐上方一键预览场地");
        p.row(g, info("查看地图设置", "mapVariables info"),
                apply("取消模块化选图", "下一局改用旧地图复制规则，请先备份。", "train unselect"),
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
        p.row(g, area("旧图重置模板范围", "resetTemplateArea"),
                form("活动区偏移", "旧图坐标偏移会影响后续整图重置。", "mapVariables set playAreaOffset",
                        Field.number("X", 0), Field.number("Y", 0), Field.number("Z", 0)),
                form("重置粘贴偏移", "旧图坐标偏移会影响后续整图重置。", "mapVariables set resetPasteOffset",
                        Field.number("X", 0), Field.number("Y", 0), Field.number("Z", 0)));
    }

    /** Game rules, weights, manual start & player commands for MATCH_FLAG Tab 1. */
    void rulesAndPlayersCommands(GuiGraphics g) {
        if (!inOverworld()) {
            p.paragraph(g, "游戏规则与玩家操控作用于主世界，请先返回主世界。", GOLD);
            return;
        }
        stop(g);
        p.section(g, "开局与玩法规则", "全服生效，提交后在聊天栏确认");
        p.row(g, info("当前游戏规则", "gameSettings info"), info("角色权重", "gameSettings weights check"));
        p.row(g, fields("默认玩法与时段", "用于自动开局，立即更新地图效果。",
                        a -> "mapVariables set gameModeAndMapEffect appletrain:" + a[0] + " appletrain:harpy_express_" + a[1],
                        Field.options("玩法", "discovery", "discovery", "loose_ends", "murder", "secret_murder"), time()),
                form("自动开局倒计时", "0 关闭，1–60 秒。人数足够会自动开局并处理背包。", "gameSettings set autoStart", Field.number("秒", 0)));
        p.row(g, form("活动边界", "切换玩家边界限制。", "gameSettings set bounds", onOff()),
                form("玩法限制", "更改服务器玩法限制。", "gameSettings set restrictions", onOff()));
        p.row(g, form("暗杀局概率", "输入 0 到 1 的小数。", "gameSettings set secretMurderRoundChance", new Field("概率", "0.1")),
                form("误杀反噬概率", "每次误杀的概率增量，0 到 1。", "gameSettings set backfireChancePerInnocentKill", new Field("增量", "0.1")));
        p.row(g, form("角色人数比例", "每多少名玩家分配一个该角色，最少 3。", "gameSettings set roleDividend", role(), Field.number("人数", 6)),
                form("调整抽取权重", "更新指定角色的累计轮数。", "gameSettings weights set", role(), player(), Field.number("轮数", 0)));
        p.row(g, form("启用/停用权重", "切换时将重置所有权重。", "gameSettings set weights", onOff()),
                apply("重置全部权重", "清空全部玩家的角色权重。", "gameSettings weights reset"));

        p.section(g, "玩家操控与手动开局", "对局测试与房间门管理");
        p.row(g, form("指定下局角色", "为指定玩家安排下一局角色。", "forceRole", role(), player()),
                form("设置商店余额", "覆盖该玩家的商店金币。", "setMoney", Field.number("金额", 0), player()));
        p.row(g, fields("给自己客房钥匙", "输入完整锁名。", a -> "giveRoomKey \"" + a[0] + "\"", new Field("锁名", "")),
                apply("切换附近小门", "翻转附近 250 格水平、上下 10 格内已加载的小门。", "updateDoors"));
        p.row(g, fields("命令行直接开局", "使用当前已选地图直接启动对局（探索模式至少 1 人）。",
                        a -> "start appletrain:" + a[0] + " appletrain:harpy_express_" + a[1] + " " + a[2],
                        Field.options("玩法", "discovery", "discovery", "loose_ends", "murder", "secret_murder"),
                        time(), Field.number("分钟", 5)),
                warn("强制结算", () -> confirmCommand("强制结束", "仅在正常结算失败时使用。所有参赛者将被强制结算。", "stop force")));
    }

    /** Personal yard authorization and submission review commands for YARD_PASS admin tab. */
    void yardAdminCommands(GuiGraphics g, List<String> plans) {
        p.section(g, "个人车间授权", "不授予玩家 OP 权限");
        p.row(g, form("授权个人车间", "允许该玩家进入隔离个人车间建车与试跑。", "train yard grant", player()),
                form("收回造车资格", "收回入口权限，保留玩家原作。", "train yard revoke", player()));
        p.section(g, "玩家投稿审核与管理", "审核后可将车厢加入正式方案随机池");
        var edition = Field.id("作品版本 ID", "");
        var plan = pickId("正式方案", plans);
        var slot = Field.number("车号", 1);
        var revision = Field.number("方案版本号", 1);
        p.row(g, info("作品列表", "train yard list"),
                form("查看作品影响", "查看作品被哪些方案引用。", "train yard impact", edition));
        p.row(g, form("复核作品", "先看作品列表，核对绑定位置与方案版本号。", "train yard review", edition, plan, slot),
                form("批准加入候选", "检查通过后自动更新正式方案。", "train yard approve", edition, plan, slot, revision),
                form("回退候选版本", "使用旧版作品重新检查并发布。", "train yard rollback", edition, plan, slot, revision));
        p.row(g, form("撤回投稿", "先核对影响。已引用的编组需更新候选。", "train yard withdraw", edition),
                form("删除投稿副本", "清除共享副本，保留作者原作。", "train yard delete", edition));
    }
}
