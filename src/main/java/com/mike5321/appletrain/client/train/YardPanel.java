package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.train.TrainTemplate;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** Free building, inspection and release management without OP commands. */
final class YardPanel extends ControlPanel {
    private final ConsoleTools tools;
    private String order = "", line = "";

    YardPanel(ControlScreen screen, CompoundTag tag) {
        super(screen, "yard", tag, headingsFor(screen, tag));
        tools = new ConsoleTools(this);
        if (tag.getBoolean("Inside")) {
            order = String.valueOf(tag.getInt("Slot"));
            screen.jump("yard", 1);
        }
    }

    private static String[] headingsFor(ControlScreen screen, CompoundTag tag) {
        if (tag.getBoolean("Trial")) return new String[]{tag.getBoolean("Sample") ? "sample" : "trial"};
        if (tag.getBoolean("Inside")) return new String[]{"bays", "materials", "testing", "versions"};
        boolean admin = screen.isAdmin();
        if (!tag.contains("Author")) return admin ? new String[]{"yard", "yard_admin"} : new String[]{"yard"};
        return admin ? new String[]{"yard", "versions", "yard_admin"} : new String[]{"yard", "versions"};
    }

    @Override String subtitle() {
        if (data.getBoolean("Sample")) return ui("sample." + data.getString("Line"));
        if ("yard_admin".equals(headings[tab])) return "OP 2 · 授权与投稿审核";
        if (!data.contains("Author")) return "需要管理员授权";
        String suffix = data.getBoolean("Trial") ? "私人试跑" : "造车区 " + data.getInt("Author");
        return data.getString("Name") + "    /    " + suffix;
    }

    @Override void body(GuiGraphics g) {
        if ("yard_admin".equals(headings[tab])) {
            tools.yardAdminCommands(g, strings(data, "Plans"));
            return;
        }
        if (data.getBoolean("Sample")) {
            section(g, ui("sample.speed"), data.getInt("Speed") + " km/h");
            row(g, call(ui("sample.stop"), "speed", "0"), call("36 km/h", "speed", "36"),
                    call("90 km/h", "speed", "90"), call("130 km/h", "speed", "130"));
            gap();
            paragraph(g, ui("sample.restore"), DIM);
            row(g, good(ui("sample.exit"), () -> send("exit")));
        } else if (data.getBoolean("Trial")) {
            running(g);
        } else if (!data.contains("Author")) {
            section(g, "尚未开通个人车间", "");
            paragraph(g, "个人车间可以制作车厢、私人试跑并提交审核。请联系管理员为你开通工位。", TEXT);
            paragraph(g, "地图组制作整列车需要 OP 2 权限，可在创造分页【列车与创作工具】领取对应道具。", DIM);
            if (screen.isAdmin()) {
                gap();
                row(g, good("前往「车间管理」授权", () -> change(headings.length - 1)));
            }
        } else {
            switch (headings[tab]) {
                case "yard", "bays" -> bays(g);
                case "versions" -> versions(g);
                case "materials" -> {
                    if (data.contains("Car")) materials(g, TrainTemplate.load(data.getCompound("Car")));
                }
                case "testing" -> {
                    if (data.contains("Car")) testing(g, TrainTemplate.load(data.getCompound("Car")));
                }
            }
        }
    }

    private void bays(GuiGraphics g) {
        section(g, "我的工位", "原作始终留在工位");
        for (int i = 1; i <= 3; i++) {
            int n = i;
            int length = data.getInt("Bay" + i);
            if (length == 0) {
                item(g, "工位 " + i + "    空闲", "新建  +", false, () ->
                        form("创建第 " + n + " 节车", values -> send("create", String.valueOf(n), values[0],
                                        String.valueOf(values[1].equals("观景车"))),
                                new Field("车长 12–24", "16"), new Field("起点", "观景车", "观景车", "底架")));
            } else {
                boolean here = data.getBoolean("Inside") && i == data.getInt("Slot");
                item(g, "工位 " + i + "    " + length + " × 7 × 9", here ? "回到入口" : "进入建造", here,
                        () -> send("visit", String.valueOf(n)));
            }
        }
        gap();
        section(g, "施工说明", "单人原作  /  免费建材");
        line(g, "观景车可直接改建。底架保留地板、轮组、外门与灯带。", TEXT);
        line(g, "进入前暂存背包。退出时恢复原物品、位置和游戏模式。", DIM);
        line(g, "自检通过后可以私人试跑，提交审核才会分享副本。", DIM);
        if (data.getBoolean("Inside")) {
            gap();
            row(g, call("返回主世界", "exit"));
        }
    }

    private void materials(GuiGraphics g, TrainTemplate t) {
        section(g, "工位 " + data.getInt("Slot") + "    选取建材", "右键放置  /  潜行替换  /  左键拆除");
        var materials = data.getList("Materials", Tag.TAG_COMPOUND);
        for (int i = 0; i < materials.size(); i += 4) {
            Action[] buttons = new Action[4];
            int selected = -1;
            for (int j = 0; j < buttons.length; j++) {
                var item = materials.getCompound(i + j);
                String id = item.getString("Id");
                if (id.equals(data.getString("Material"))) selected = j;
                buttons[j] = call(item.getString("Label"), "paint", id);
            }
            row(g, selected, buttons);
        }
        section(g, "控制器", "右键目标方块  /  左键取消");
        row(g, call("两角选框", "tool", "SELECT"), call("地板基准", "tool", "ANCHOR"),
                call("出生地板", "tool", "SPAWN"), act("设置车长", () ->
                        form("只改选框，保留已有方块", v -> send("resize", v[0]), new Field("车长 12–24", t.box().length()))));
        line(g, "蓝色最大轮廓 24 × 7 × 9    青色选框    绿色中央走廊", DIM);
        line(g, "车轮 Y0  Z1 / 7    地板 Y2    北侧门 (5, 3, 0)    顶灯 Y6  Z4", TEXT);
        line(g, "两角从工位原点地台选到车尾顶角。改长后请移动车轮。", DIM);
        gap();
        row(g, good("自检与试跑", () -> change(2)), call("返回主世界", "exit"));
    }

    private void layout(GuiGraphics g, TrainTemplate t) {
        int length = t.box().length();
        int scale = Math.min(7, (w - 4) / length);
        int[] cells = data.getIntArray("Floor");
        int left = x + (w - scale * length) / 2;
        g.fill(x, y, x + w, y + 8 + 9 * scale, INK);
        BlockPos fault = data.contains("Fault") ? t.box().local(BlockPos.of(data.getLong("Fault"))) : null;
        for (int z = 0; z < 9; z++) {
            for (int i = 0; i < length; i++) {
                int index = i + z * length;
                if (index >= cells.length) continue;
                int colour = z == 4 || i == 5 && z < 4 ? 0xff3f9885 : 0xff24424a;
                if (cells[index] == 2) colour = 0xff80989d;
                if (cells[index] == 1) colour = RED;
                if (i == 5 && z == 0) colour = GOLD;
                if (!t.spawns().isEmpty() && t.spawns().getFirst().feet().equals(new BlockPos(i, 3, z))) colour = MINT;
                if (fault != null && fault.getX() == i && fault.getZ() == z) colour = 0xffff5042;
                int a = left + i * scale, b = y + 4 + z * scale;
                g.fill(a, b, a + scale - 1, b + scale - 1, colour);
            }
        }
        put(g, "车头", x + 6, y + 4 * scale, left - x - 8, DIM);
        put(g, "车尾", left + scale * length + 8, y + 4 * scale, left - x - 10, DIM);
        y += 11 + 9 * scale;
    }

    private void testing(GuiGraphics g, TrainTemplate t) {
        section(g, "工位 " + data.getInt("Slot") + "    " + t.box().length() + " 格", "金色外门    绿色走廊    红色待修正");
        layout(g, t);
        line(g, "地板 Y2   净空 2 格   端窗 2   侧门 1   顶灯 1 路   出生 " + (t.spawns().isEmpty() ? "未设置" : t.spawns().getFirst().feet().toShortString()), DIM);
        if (data.contains("Fault")) {
            paragraph(g, data.getString("Status"), RED);
            row(g, call("重新检查", "check"), good("查看问题位置", () -> send("locate")));
        } else {
            row(g, good("检查原作", () -> send("check")), act("提交审核", () ->
                    confirm("提交本次改建", "管理员可将通过检查的副本加入指定地图的候选池。", () -> send("submit"))));
        }
        gap();
        var routes = strings(data, "Lines");
        if (routes.isEmpty() || !data.getBoolean("Engine")) {
            section(g, "试跑线路尚未就绪", "请管理员创建演示车头");
            return;
        }
        if (!routes.contains(line)) line = routes.getFirst();
        section(g, "私人试跑", "车头   →   " + (order.isEmpty() ? "选择工位" : String.join("   →   ", order.split(""))));
        var actions = new ArrayList<Action>();
        for (int i = 1; i <= 3; i++) {
            int n = i;
            if (data.contains("Bay" + i)) actions.add(act("+ 工位 " + i, () -> { if (order.length() < 3) order += n; }));
        }
        actions.add(act("退一节", () -> { if (!order.isEmpty()) order = order.substring(0, order.length() - 1); }));
        row(g, actions.toArray(Action[]::new));
        row(g, routes.indexOf(line), routes.stream().map(r -> act(r.equals("auto") ? "自动线路" : r.equals("snow_line") ? "经停站台" : "双线 · 循环",
                () -> line = r)).toArray(Action[]::new));
        if (!order.isEmpty()) row(g, good("生成试跑副本", () -> send("trial", order, line)));
    }

    private void running(GuiGraphics g) {
        section(g, data.getString("Line"), data.getInt("Speed") + " km/h    " + data.getInt("Metres") + " m    " + data.getString("Station"));
        row(g, call("停车", "speed", "0"), call("36 km/h", "speed", "36"),
                call("90 km/h", "speed", "90"), call("130 km/h", "speed", "130"));
        section(g, "查看车厢", "试跑副本与公共行程隔离");
        List<String> cars = strings(data, "Cars");
        for (int i = 0; i < cars.size(); i++) {
            int n = i + 1;
            item(g, cars.get(i), "前往", false, () -> send("seat", String.valueOf(n)));
        }
        line(g, "停靠后等车门打开再下车。回到车内后选择速度离站。", DIM);
        gap();
        row(g, call("刷新", "refresh"), good("返回工位", () -> send("return")), call("返回主世界", "exit"));
    }

    private void versions(GuiGraphics g) {
        section(g, "提交记录", "只读副本    /    点击查看影响");
        var versions = data.getList("Mine", Tag.TAG_COMPOUND);
        if (versions.isEmpty()) {
            line(g, "还没有提交。可从检查与试跑页向管理员分享当前工位的副本。", DIM);
            return;
        }
        for (int i = versions.size() - 1; i >= 0; i--) {
            var t = versions.getCompound(i);
            String id = t.getString("Id");
            boolean selected = id.equals(data.getString("Selected"));
            item(g, id, t.getString("Label"), selected, () -> send("impact", id));
            if (selected) {
                paragraph(g, data.getString("Impact"), GOLD);
                if (!t.getBoolean("Withdrawn")) {
                    row(g, warn("撤回此版本", () -> confirm("撤回 " + id, "正在运行的副本不变。被引用的方案需替换候选才能再发车。",
                            () -> send("withdraw", id))));
                }
            }
        }
    }
}
