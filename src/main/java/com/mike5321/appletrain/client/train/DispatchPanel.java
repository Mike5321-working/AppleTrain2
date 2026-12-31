package com.mike5321.appletrain.client.train;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.List;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** Only server-confirmed state is shown. A delayed click always names the original train. */
final class DispatchPanel extends ControlPanel {
    private final ConsoleTools tools;

    DispatchPanel(ControlScreen screen, CompoundTag tag) {
        super(screen, "dispatch", tag, "dispatch");
        tools = new ConsoleTools(this);
    }

    String summary() {
        if (!data.contains("Run")) return data.getBoolean("Busy") ? "准备中" : "暂无列车";
        return data.getInt("Speed") + " km/h   ·   " + data.getLong("Metres") + " m";
    }

    @Override String subtitle() {
        if (!data.contains("Run")) return data.getBoolean("Busy") ? "请稍候…" : ui("idle");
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
            if (!"INACTIVE".equals(data.getString("Round"))) tools.stop(g);
            samples(g);
            List<String> plans = strings(data, "Plans");
            gap();
            section(g, "主世界列车", plans.isEmpty() ? "暂无已发布的方案" : "准备列车 → 上车 → 发车");
            if (plans.isEmpty()) {
                paragraph(g, "暂无已发布方案。可用【建造工地通行证】生成演示车，或用【列车编组蓝图】检查并发布自建列车。", DIM);
                row(g, act("快速创建演示车", () -> form("创建演示车 · 两处都需要留出空地", a -> send("demo", a),
                        Field.number("建造区 X", 0), Field.number("建造区 Y", 80), Field.number("建造区 Z", 0),
                        Field.number("车头 X", 0), Field.number("地板 Y", 100), Field.number("中线 Z", 64))));
            } else {
                String selected = plans.contains(data.getString("Selected")) ? data.getString("Selected") : plans.getFirst();
                row(g, good("准备列车", () -> form("准备列车 · 就绪后可上车", a -> send("run", a),
                        new Field("已发布方案", selected, plans), new Field("种子（可选）", ""))));
            }
            gap();
            tools.visualCommands(g);
            return;
        }
        if (data.getString("Mode").equals("GAME")) {
            paragraph(g, switch (data.getString("Round")) {
                case "ACTIVE" -> "正式对局已开始。玩家已按出生点上车并分配角色。";
                case "STOPPING" -> "正在结算。请等玩家离场并完成回收。";
                default -> "正在准备正式对局，请留在准备区，等待上车。";
            }, MINT);
            tools.stop(g);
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
        if (data.getBoolean("Ready") && !data.getString("Mode").equals("GAME")) {
            boolean underway = data.getLong("Metres") > 0 || data.getInt("Target") > 0;
            if (data.getBoolean("Boarded")) {
                paragraph(g, data.getBoolean("Ended") ? "已到终点。离车后再右键遥控器确认回收。"
                        : underway ? "关闭界面检查走廊、车门和窗景。试完点「离车并返回」，再回收列车。"
                        : "已上车。点「发车」，关闭界面检查走廊、车门和窗景。", DIM);
            } else if (data.getBoolean("Overworld")) {
                paragraph(g, data.getBoolean("Ended") ? "已到终点。确认全员离车后，点「结束并回收」。"
                        : underway ? "点「直接上车」查看车内。试车结束后，确认全员离车再点「结束并回收」。"
                        : "点「直接上车」前往空闲出生点，再右键遥控器发车。", MINT);
            } else if (screen.editor() != null && screen.editor().data.getBoolean("Workshop")) {
                paragraph(g, "列车在主世界。离开建造区后再右键遥控器上车。", GOLD);
                row(g, good("离开建造区", () -> screen.editor().leaveWorkshop()));
            } else paragraph(g, "请先回主世界上车。", GOLD);
        }
        if (data.getBoolean("Ready") && !data.getBoolean("Ended")) {
            boolean moving = data.getInt("Target") > 0 && data.getString("Station").equals("NONE");
            row(g, moving ? call("暂停行驶", "speed", run, "0")
                            : good((data.getLong("Metres") == 0 ? "发车 " : "继续行驶 ") + speed + " km/h", () -> send("resume", run)),
                    act("设置车速", () -> form("调整车速 · 0–360 km/h", a -> send("speed", run, a[0]), Field.number("km/h", speed))));
            if (data.getInt("Target") != data.getInt("Speed")) line(g, "目标 " + data.getInt("Target") + " km/h · 受供电或进站减速影响", DIM);
        }
        if (!data.getString("Mode").equals("GAME") && (data.getBoolean("Ready") || data.getString("Phase").equals("RECOVERY"))) {
            Action endRide = warn("结束并回收", () -> confirm("结束本趟行程", "请先让所有乘客离开列车和站台。回收后将清除本趟进度。", () -> send("end", run)));
            if (data.getBoolean("Boarded")) {
                row(g, act("离车并返回", screen::leaveTrain));
                line(g, "要回收列车，请先离车，再右键【行车与观景遥控器】。", DIM);
            } else if (data.getBoolean("Ready") && data.getBoolean("Overworld")) {
                row(g, good("直接上车", () -> send("board", run, "0")),
                        act("选择车厢", () -> form("选择第 1–" + data.getInt("Cars") + " 节车厢",
                                a -> send("board", run, a[0]), Field.number("车厢号", 1))), endRide);
            } else row(g, endRide);
        }
        if (!data.getString("Problem").isEmpty()) paragraph(g, data.getString("Problem"), RED);
        if (data.contains("Zones") && data.getBoolean("Ready") && !data.getBoolean("Ended")) {
            renderZones(g, this);
        }
        gap();
        tools.visualCommands(g);
    }

    void renderZones(GuiGraphics g, ControlPanel host) {
        String run = data.getString("Run");
        String current = data.getString("Zone");
        host.section(g, "行车分区 · " + zoneName(current), data.contains("Next")
                ? "再行驶 " + data.getLong("Remaining") + " m → " + zoneName(data.getString("Next"))
                : data.getBoolean("Entering") ? "正在经过入口过渡段" : "点击目标区，在前方接缝切换");
        var zones = data.getList("Zones", Tag.TAG_COMPOUND);
        for (int i = 0; i < zones.size(); i++) {
            var zone = zones.getCompound(i);
            String id = zone.getString("Id");
            boolean loop = zone.getInt("Repeat") >= 0;
            host.item(g, zoneName(id), (loop ? "循环" : "单次") + (current.equals(id) ? "   当前" : id.equals(data.getString("Next")) ? "   已排定" : "   ›"),
                    current.equals(id), () -> send("zone", run, id));
        }
    }

    private String zoneName(String id) {
        return switch (id) {
            case "snow" -> "起始段 (snow)";
            case "forest" -> "巡航段 (forest)";
            case "station" -> "车站 (station)";
            default -> id;
        };
    }

    private void samples(GuiGraphics g) {
        section(g, ui("sample.title"), ui("sample.auto"));
        if (data.getBoolean("WaitingForSample")) {
            paragraph(g, ui("sample.wait"), GOLD);
        } else if (!data.getBoolean("Overworld") || data.getBoolean("Boarded")) {
            paragraph(g, ui("sample.overworld"), DIM);
        } else if (data.getBoolean("TrialBusy")) {
            paragraph(g, ui("sample.busy"), GOLD);
        } else {
            int half = (w - 4) / 2;
            sceneButton(g, x, half, "snow");
            sceneButton(g, x + half + 4, w - half - 4, "cherry");
            y += 37;
            paragraph(g, ui("sample.hint"), DIM);
        }
    }

    // Small block-built previews keep both presets distinguishable even on the compact layout.
    private void sceneButton(GuiGraphics g, int left, int width, String scene) {
        if (y + 34 < 0 || y > screen.height) return;
        boolean snow = scene.equals("snow");
        boolean hover = screen.over(left, y, width, 34);
        int accent = snow ? 0xffa9e4ff : 0xffffbdce;
        g.fill(left, y, left + width, y + 34, hover ? HOVER : TILE);
        int a = left + 4, b = y + 4;
        g.fill(a, b, a + 32, b + 26, snow ? 0xff699bb6 : 0xffe9b498);
        g.fill(a + 23, b + 3, a + 28, b + 8, 0xffffedbe);
        for (int i = 0; i < 8; i++) {
            int ridge = b + 10 + Math.abs(4 - i);
            g.fill(a + 4 * i, ridge, a + 4 * i + 4, b + 26, snow ? 0xffb0d5de : 0xff8fa790);
        }
        g.fill(a, b + 20, a + 32, b + 26, snow ? 0xffeef8f8 : 0xff74935d);
        g.fill(a + 10, b + 10, a + 13, b + 22, 0xff66423e);
        if (snow) {
            for (int i = 0; i < 3; i++) {
                int r = 3 + 2 * i;
                g.fill(a + 11 - r, b + 3 + 5 * i, a + 12 + r, b + 8 + 5 * i, 0xff255652);
                g.fill(a + 12 - r, b + 3 + 5 * i, a + 11 + r, b + 5 + 5 * i, TEXT);
            }
        } else {
            g.fill(a + 3, b + 6, a + 21, b + 15, 0xffc66b8b);
            g.fill(a + 6, b + 3, a + 18, b + 11, accent);
            g.fill(a + 3, b + 7, a + 12, b + 13, 0xfff697b0);
        }
        put(g, ui("sample." + scene), left + 43, y + 13, width - 56, hover ? TEXT : accent);
        put(g, "›", left + width - 11, y + 13, 10, accent);
        hit(left, y, width, 34, () -> send("sample", scene), "", -1);
    }
}
