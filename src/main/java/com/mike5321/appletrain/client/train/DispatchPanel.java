package com.mike5321.appletrain.client.train;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.List;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** Only server-confirmed state is shown. A delayed click always names the original train. */
final class DispatchPanel extends ControlPanel {
    DispatchPanel(ControlScreen screen, CompoundTag tag) {
        super(screen, "dispatch", tag, "行车");
    }

    String summary() {
        if (!data.contains("Run")) return data.getBoolean("Busy") ? "准备中" : "运行区空闲";
        return data.getInt("Speed") + " km/h   ·   " + data.getLong("Metres") + " m";
    }

    @Override String subtitle() {
        if (!data.contains("Run")) return "独立运行";
        return data.getString("Plan") + "   ·   " + switch (data.getString("Mode")) {
            case "PREVIEW" -> "预览";
            case "GAME" -> "对局";
            default -> "独立运行";
        } + "   ·   " + data.getString("Route");
    }

    @Override void body(GuiGraphics g) {
        String run = data.getString("Run");
        if (run.isEmpty()) {
            if (data.getBoolean("Busy")) {
                line(g, "正在准备或核对场地，请稍候…", GOLD);
                return;
            }
            List<String> plans = strings(data, "Plans");
            if (plans.isEmpty()) {
                line(g, "先创建演示车，或在下方编组并发布方案。", DIM);
                row(g, good("创建演示车", () -> form("演示原作和主世界车头 · 请选择空地", a -> send("demo", a),
                        new Field("工地 X", 0), new Field("工地 Y", 80), new Field("工地 Z", 0),
                        new Field("车头 X", 0), new Field("地板 Y", 100), new Field("中线 Z", 64))));
            } else {
                String selected = plans.contains(data.getString("Selected")) ? data.getString("Selected") : plans.getFirst();
                row(g, good("准备列车", () -> form("独立运行 · 就绪后再发车", a -> send("run", a),
                        new Field("已发布方案", selected, plans), new Field("种子（可空）", ""))),
                        act("编辑线路", () -> screen.jump("edit", 3)), act("草稿试车", () -> screen.jump("edit", 4)));
                if (plans.contains("demo")) {
                    row(g, good("新建分区示例   ·   雪地 → 隧道 → 森林 → 车站", () ->
                            form("另建私人草稿 · 原雪线保留", a -> screen.tour(a[0]), new Field("方案与线路 ID", "tour"))));
                }
            }
            return;
        }
        long end = data.getLong("End");
        String state = switch (data.getString("Station")) {
            case "OPEN" -> "站台开放";
            case "BUILDING", "WAITING" -> "靠站中";
            case "LEAVING" -> "离站中";
            case "BLOCKED" -> "站台受阻";
            default -> switch (data.getString("Phase")) {
                case "READY" -> "就绪";
                case "RUNNING" -> "行驶中";
                case "STOPPED" -> data.getBoolean("Ended") ? "已到终点" : "已暂停";
                case "RECOVERY" -> "待恢复";
                case "RECYCLING" -> "回收中";
                default -> "准备中";
            };
        };
        int speed = data.getInt("Cruise");
        section(g, state, summary() + (end == Long.MAX_VALUE ? "    已完成 " + data.getLong("Lap") + " 圈" : "    终点 " + end + " m"));
        if (data.getBoolean("Ready") && !data.getBoolean("Ended")) {
            row(g, good("发车 / 继续 " + speed, () -> send("resume", run)),
                    call("暂停", "speed", run, "0"),
                    act("设置车速", () -> form("调整车速 · 0–360 km/h", a -> send("speed", run, a[0]), new Field("km/h", speed))));
            if (data.getInt("Target") != data.getInt("Speed")) line(g, "目标 " + data.getInt("Target") + " km/h · 受供电或进站减速影响", DIM);
        }
        if (!data.getString("Mode").equals("GAME") && (data.getBoolean("Ready") || data.getString("Phase").equals("RECOVERY"))) {
            row(g, act("上车", () -> form("上车 · 1–" + data.getInt("Cars") + " 节，0 自动选择",
                            a -> send("board", run, a[0]), new Field("车号", 0))),
                    act("离车", screen::leaveTrain),
                    warn("结束并回收", () -> confirm("结束本趟行程", "请先让所有乘客离开车体与站台。回收后本趟进度将清除。", () -> send("end", run))));
        }
        if (!data.getString("Problem").isEmpty()) paragraph(g, data.getString("Problem"), RED);
        if (data.contains("Zones") && !data.getBoolean("Ended")) {
            String current = data.getString("Zone");
            section(g, "窗景 · " + current, data.contains("Next")
                    ? "再行驶 " + data.getLong("Remaining") + " m → " + data.getString("Next")
                    : data.getBoolean("Entering") ? "正在经过入口过渡段" : "点击目标区，在前方接缝切换");
            var zones = data.getList("Zones", Tag.TAG_COMPOUND);
            for (int i = 0; i < zones.size(); i++) {
                var zone = zones.getCompound(i);
                String id = zone.getString("Id");
                boolean loop = zone.getInt("Repeat") >= 0;
                item(g, id, (loop ? "循环" : "单次") + (current.equals(id) ? "   当前" : id.equals(data.getString("Next")) ? "   已排定" : "   ›"),
                        current.equals(id), () -> send("zone", run, id));
            }
        }
    }
}
