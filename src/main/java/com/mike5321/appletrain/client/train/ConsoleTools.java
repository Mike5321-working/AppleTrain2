package com.mike5321.appletrain.client.train;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;
import java.util.function.Function;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** Fixed command forms use vanilla's command connection and the existing permission-checked Brigadier tree. */
final class ConsoleTools {
    private final ControlPanel p;
    private int category = -1;
    private static final List<String> GROUPS = List.of("场地与坐标", "开局与规则", "画面与时间", "玩家与车间", "双线与维修", "外设与空邮", "演示与恢复");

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
                if (!value.matches("[a-zA-Z0-9_.:+-]+")) {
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
        var list = Minecraft.getInstance().getConnection().getOnlinePlayers().stream()
                .map(entry -> entry.getProfile().getName()).sorted().toList();
        return list.isEmpty() ? new Field("玩家名", "") : new Field("在线玩家", list.getFirst(), list);
    }

    void stop(GuiGraphics g) {
        var live = p.screen.dispatch().data;
        if (live.getBoolean("Overworld") && !live.getString("Round").equals("INACTIVE"))
            p.row(g, warn("结束本局", () -> confirmCommand("结束对局", "全体玩家进入正常结算。开局准备期间会取消开局。", "stop")));
    }

    void render(GuiGraphics g) {
        if (!p.screen.dispatch().data.getBoolean("Overworld")) {
            p.paragraph(g, "这些操作影响主世界。请先返回主世界再打开管理工具。", GOLD);
            return;
        }
        p.paragraph(g, "选择一类操作。提交后面板关闭，服务器在聊天栏显示结果。按 K 返回管理中心。", DIM);
        stop(g);
        if (category == -1) {
            for (int i = 0; i < GROUPS.size(); i++) {
                int n = i;
                p.item(g, GROUPS.get(n), "展开  ›", false, () -> { category = n; p.home(); });
            }
            return;
        }
        p.row(g, act("‹ 所有工具", () -> { category = -1; p.home(); }), info("列车状态", "train status"));
        p.section(g, GROUPS.get(category), "");
        switch (category) {
            case 0 -> map(g);
            case 1 -> rules(g);
            case 2 -> visuals(g);
            case 3 -> players(g);
            case 4 -> railway(g);
            case 5 -> external(g);
            case 6 -> recovery(g);
        }
    }

    private Action area(String label, String key) {
        var at = Minecraft.getInstance().player.blockPosition();
        // Vec3Argument centers integer X/Z values. Decimal notation keeps the requested block boundaries.
        return fields(label, "填写范围最小角和最大角。最大角不包含在内。例如 0 到 5 覆盖第 0 至 4 格。", a ->
                "mapVariables set " + key + " " + a[0] + ".0 " + a[1] + " " + a[2] + ".0 " + a[3] + ".0 " + a[4] + " " + a[5] + ".0",
                Field.number("起点 X", at.getX()), Field.number("起点 Y", at.getY()), Field.number("起点 Z", at.getZ()),
                Field.number("终点 X", at.getX()+5), Field.number("终点 Y", at.getY()+4), Field.number("终点 Z", at.getZ()+5));
    }
    private Action point(String label, String key) {
        var me = Minecraft.getInstance().player;
        return form(label, "默认取你当前的站位和朝向。修改后会影响全服。", "mapVariables set " + key,
                new Field("X", me.getX()), new Field("Y", me.getY()), new Field("Z", me.getZ()),
                new Field("水平角", me.getYRot()), new Field("俯仰角", me.getXRot()));
    }
    private void map(GuiGraphics g) {
        p.row(g, info("查看地图设置", "mapVariables info"), act("按列车推荐范围", () -> p.change(1)));
        if (p.screen.running() || !"INACTIVE".equals(p.screen.dispatch().data.getString("Round"))) {
            p.paragraph(g, "请先结束对局并回收列车，再调整场地。", GOLD);
            return;
        }
        p.row(g, point("大厅返回点", "spawnPosition"), point("旁观点", "spectatorSpawnPosition"));
        p.row(g, area("准备区", "readyArea"), area("活动区", "playArea"));
        p.section(g, "旧整图复制", "模块化列车无需设置");
        p.row(g, area("重置模板范围", "resetTemplateArea"), apply("取消模块化选图", "下一局改用旧地图复制规则，请先备份。", "train unselect"));
        for (String field : List.of("playAreaOffset", "resetPasteOffset")) {
            p.row(g, form(field.startsWith("play") ? "活动区偏移" : "重置粘贴偏移", "旧图坐标偏移会影响后续整图重置。", "mapVariables set " + field,
                    Field.number("X", 0), Field.number("Y", 0), Field.number("Z", 0)));
        }
    }
    private void rules(GuiGraphics g) {
        p.row(g, info("当前游戏规则", "gameSettings info"), info("角色权重", "gameSettings weights check"));
        p.row(g, fields("默认玩法与时段", "用于自动开局，立即更新地图效果。", a -> "mapVariables set gameModeAndMapEffect appletrain:" + a[0] + " appletrain:harpy_express_" + a[1],
                Field.options("玩法", "discovery", "discovery", "loose_ends", "murder", "secret_murder"), time()),
                form("自动开局", "0 关闭，1–60 秒。人数足够会自动开局并处理背包。", "gameSettings set autoStart", Field.number("秒", 0)));
        p.row(g, form("活动边界", "切换玩家边界限制。", "gameSettings set bounds", onOff()),
                form("玩法限制", "更改服务器玩法限制。", "gameSettings set restrictions", onOff()));
        p.row(g, form("暗杀局概率", "输入 0 到 1 的小数。", "gameSettings set secretMurderRoundChance", new Field("概率", "0.1")),
                form("误杀反噬概率", "每次误杀的概率增量，0 到 1。", "gameSettings set backfireChancePerInnocentKill", new Field("增量", "0.1")));
        p.row(g, form("角色人数比例", "每多少名玩家分配一个该角色，最少 3。", "gameSettings set roleDividend", role(), Field.number("人数", 6)),
                form("调整抽取权重", "更新指定角色的累计轮数。", "gameSettings weights set", role(), player(), Field.number("轮数", 0)));
        p.row(g, form("启用或停用权重", "切换时将重置所有权重。", "gameSettings set weights", onOff()),
                apply("重置权重", "清空全部玩家的角色权重。", "gameSettings weights reset"));
    }
    private void visuals(GuiGraphics g) {
        p.row(g, info("画面状态", "setVisual info"), info("剩余时间", "setTimer info"));
        p.row(g, form("切换时段", "修改列车视野中的时段。", "setVisual time", time()),
                form("设置计时", "修改对局计时，设为零可能立即结束本局。", "setTimer", Field.number("分钟 0–240", 5), Field.number("秒 0–59", 0)));
        p.row(g, form("雪景", "修改全服视觉效果。", "setVisual snow", onOff()), form("雾效", "修改全服视觉效果。", "setVisual fog", onOff()),
                form("显示仪表", "切换列车 HUD。", "setVisual hud", onOff()));
        p.row(g, apply("重置画面", "恢复当前地图预设。", "setVisual resetMapEffects"),
                form("旧图视觉速度", "模块化列车请用行车控制。", "setVisual trainSpeed", Field.number("速度", 72)));
    }
    private void players(GuiGraphics g) {
        p.row(g, form("授权个人车间", "允许建造个人车厢，不授予管理员权限。", "train yard grant", player()),
                form("收回造车资格", "保留玩家原作。", "train yard revoke", player()));
        var edition = Field.id("作品版本 ID", "");
        var catalogue = ControlPanel.strings(p.screen.editor().data, "Plans");
        var plan = catalogue.isEmpty() ? Field.id("正式方案", "") : new Field("正式方案", catalogue.getFirst(), catalogue);
        var slot = Field.number("车号", 1);
        var revision = Field.number("方案版本号", 1);
        p.row(g, info("作品列表", "train yard list"), form("查看影响", "查看作品被哪些方案引用。", "train yard impact", edition));
        p.row(g, form("复核作品", "先查看作品列表，核对绑定位置和版本号。", "train yard review", edition, plan, slot),
                form("批准加入候选", "检查通过后将更新正式方案。", "train yard approve", edition, plan, slot, revision),
                form("回退候选版本", "使用选定旧版作品重新检查并发布。", "train yard rollback", edition, plan, slot, revision));
        p.row(g, form("撤回投稿", "先核对影响。已引用的编组需更新候选。", "train yard withdraw", edition),
                form("删除投稿副本", "清除共享副本，保留作者原作。请先查看影响。", "train yard delete", edition));
        p.section(g, "对局与客房", "");
        p.row(g, form("指定下局角色", "为指定玩家安排下一局角色。", "forceRole", role(), player()),
                form("设置商店余额", "覆盖该玩家的余额。", "setMoney", Field.number("金额", 0), player()));
        p.row(g, form("给自己客房钥匙", "输入完整锁名。", "giveRoomKey", new Field("锁名", "")),
                apply("切换附近小门", "将翻转附近已加载区块内的小门，水平半径 250 格、上下 10 格。", "updateDoors"));
    }

    private Action fault(String label, String action) {
        return fields(label, "输入电力分配页的车号和设备标记名。只修改故障状态，不重建损坏的方块。",
                a -> "train power device " + a[0] + " " + a[1] + " " + action,
                Field.number("车号", 1), Field.id("设备标记名", ""));
    }

    private void railway(GuiGraphics g) {
        p.row(g, info("副车状态", "train side status"), info("损伤日志", "train combat log"));
        p.row(g, form("演示副车进场", "需要扩展示例和运行中的主车。", "train side start", Field.number("偏差 -8…8", 0)),
                form("指定副车接近", "填写方案及两侧已标记的门。", "train side approach", Field.id("副车方案", "freight"),
                        Field.number("主车车号", 3), Field.id("主车门", "right"), Field.number("副车车号", 2), Field.id("副车门", "left"), Field.number("偏差", 0)));
        p.row(g, form("副车操作", "影响当前接驳与乘客通行。", "train side", Field.options("动作", "align", "align", "dock", "leave", "cancel", "return")),
                form("交战模式", "仅限独立运行，实战会造成破坏。", "train combat", Field.options("模式", "peace", "peace", "drill", "hostile")));
        p.row(g, form("按日志修复损伤", "填写日志里的车号和车厢局部坐标。", "train combat repair", Field.options("位置", "main", "main", "guest", "air"),
                Field.number("车号", 1), Field.number("X", 0), Field.number("Y", 0), Field.number("Z", 0)));
        p.section(g, "能源管理", "当前行程");
        p.row(g, info("查看供电状态", "train power status"), act("前往电力分配", () -> p.screen.jump("power", 0)));
        p.row(g, form("乘客调度权限", "开启后车内乘客可修改供电分配。", "train power passengers", onOff()),
                form("模拟照明停电", "影响本趟受控灯具，关闭后恢复正常供电逻辑。", "train power outage", onOff()));
        p.row(g, fault("模拟设备故障", "fail"), fault("解除设备故障", "fix"));
    }

    private void external(GuiGraphics g) {
        p.row(g, info("检查兼容模组", "train compat status"), info("电机状态", "train compat motor status"), info("空邮状态", "train compat air status"));
        p.row(g, apply("安装电机", "需要 Create 和兼容车体。", "train compat motor fit"), apply("拆除电机", "拆除本次运行安装的电机。", "train compat motor remove"));
        p.row(g, form("空邮调度", "需已安装兼容的飞行模组，请先检查空邮状态。", "train compat air",
                Field.options("动作", "launch", "launch", "match", "pass", "trail", "climb", "dock", "cancel", "leave", "disable")));
    }

    private void recovery(GuiGraphics g) {
        p.row(g, form("创建扩展示例", "占用建造世界和主世界预留区域。", "train demo expand",
                Field.number("工地 X", 0), Field.number("工地 Y", 80), Field.number("工地 Z", 0),
                Field.number("车头 X", 0), Field.number("地板 Y", 100), Field.number("中线 Z", 64)));
        p.row(g, apply("重试演示回滚", "仅回收未完成的演示工程。", "train demo rollback"),
                apply("重试回收列车", "请确认全员已撤离。", "train end"));
        p.row(g, warn("强制结算", () -> confirmCommand("强制结束", "仅在正常结算失败时使用。所有参赛者将被强制结算。", "stop force")));
    }
}
