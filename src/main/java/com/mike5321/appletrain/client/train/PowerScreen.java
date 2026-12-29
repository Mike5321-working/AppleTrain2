package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.train.TrainControl;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.mike5321.appletrain.train.PowerDispatch.*;

/** Local changes are proposals. Only an accepted response replaces the live allocation. */
final class PowerScreen extends ControlScreen {
    private List<Device> devices = List.of();
    private int[] given = new int[0], draft = new int[0];
    private int expanded, ticks;
    private boolean stale;
    private final String run;

    PowerScreen(CompoundTag tag) {
        super("全车能源   /   调度台", "power", tag, "按车厢", "全部设备", "电源与回路");
        run = tag.getUUID("Run").toString();
        receive(tag);
    }

    @Override void receive(CompoundTag tag) {
        if (!run.equals(tag.getUUID("Run").toString())) { onClose(); return; }
        boolean refresh = tag.getBoolean("Refresh");
        boolean editing = !Arrays.equals(given, draft);
        if (refresh && editing && tag.getLong("Token") != data.getLong("Token")) {
            stale = true;
            return;
        }
        if (refresh && tag.getLong("Token") == data.getLong("Token")) {
            tag.putString("Status", data.getString("Status"));
            tag.putBoolean("Failed", data.getBoolean("Failed"));
        }
        super.receive(tag);
        var entries = tag.getList("Devices", Tag.TAG_COMPOUND);
        List<Device> updated = new ArrayList<>();
        for (int i = 0; i < entries.size(); ++i) updated.add(Device.load(entries.getCompound(i)));
        devices = List.copyOf(updated);
        given = tag.getIntArray("Values");
        if (!refresh || !editing) draft = given.clone();
        stale = false;
    }

    @Override public void tick() {
        if (++ticks % 15 == 0) TrainControl.send("power.refresh", 0, run);
    }

    private boolean controls() { return data.getBoolean("Control"); }
    @Override String subtitle() {
        return (controls() ? "调度" : "只读") + "   v" + data.getLong("Token") + "     " + data.getInt("Speed") + " km/h";
    }
    @Override String hint() { return "点击车厢展开设备    预览不会改变现场    Esc 关闭"; }

    private void pick(String name) {
        draft = preset(devices, name);
        data.remove("Status");
    }

    private Result compute(int[] values) { return solve(devices, values, data.getInt("Stored"), data.getBoolean("Reserve")); }

    @Override void body(GuiGraphics g) {
        if (devices.isEmpty()) {
            section(g, "本趟使用手动调速", "调度仅影响当前运行");
            line(g, "请为车头标记发电和牵引设备，车厢标记照明等负载。", DIM);
            line(g, "启用后按实际编组分配，牵引满档限速 130 km/h。", TEXT);
            if (data.getBoolean("Admin")) row(g, good("启用本趟能源调度", () -> send("enable", run)));
            return;
        }
        Result live = compute(given), plan = compute(draft);
        int free = live.supply() - live.assigned();
        section(g, "供给 " + live.supply() + "    需求 " + live.demand() + "    分配 " + live.assigned()
                + "    输出 " + live.used(), free >= 0 ? "余量 " + free : "缺口 " + -free);
        int scale = Math.max(1, Math.max(live.demand(), live.supply()));
        g.fill(x, y, x + w, y + 6, INK);
        int end = x + w * live.supply() / scale;
        g.fill(x, y, end, y + 6, HOVER);
        g.fill(x, y, x + w * live.used() / scale, y + 6, MINT);
        if (free < 0) g.fill(end, y, x + w * live.assigned() / scale, y + 6, RED);
        int tick = x + w * plan.assigned() / scale;
        g.fill(tick - 1, y - 2, tick + 1, y + 8, GOLD);
        y += 12;
        if (controls() && tab < 2) {
            row(g, act("行驶", () -> pick("travel")), act("全部请求", () -> pick("all")), act("卸货优先", () -> pick("unload")),
                    act("保持提速", () -> pick("fast")), act("全关", () -> pick("off")));
            int limit = Math.min(plan.speed(), data.getInt("Target"));
            String projected = "预览 " + plan.assigned() + " / " + plan.supply() + "    限速 " + live.speed() + " → " + plan.speed()
                    + " km/h    目标 " + limit;
            line(g, projected, plan.shortage() > 0 ? RED : GOLD);
            List<String> stopped = new ArrayList<>();
            for (int i = 0; i < devices.size(); ++i) {
                if (live.output()[i] > 0 && plan.output()[i] == 0) stopped.add(devices.get(i).label());
            }
            if (stale) line(g, "调度版本已变化，请重新加载。当前草稿不会覆盖他人的分配。", RED);
            else if (plan.shortage() > 0) line(g, "超出供给 " + plan.shortage() + " 点，提交将被拒绝。", RED);
            else if (!stopped.isEmpty()) line(g, "将停机   " + String.join("  ", stopped), GOLD);
            row(g, good("提交分配", () -> send("apply", run, encode(draft))),
                    act("重新加载", () -> { draft = given.clone(); send("refresh", run); }));
        }
        if (tab == 2) {
            section(g, "备用电池", "储能 " + data.getInt("Stored") + " / " + data.getInt("Capacity") + " 点·刻    在供 " + live.reserve());
            if (controls() && data.getInt("Capacity") > 0) row(g, call(data.getBoolean("Reserve") ? "关闭备用放电" : "允许备用放电", "reserve", run));
            line(g, data.contains("Guest") ? data.getString("Guest") : "副车未接入 · 各车独立结算", DIM);
            section(g, "设备回路", "切断或复位不会改变已分配点数");
            for (int i = 0; i < devices.size(); ++i) {
                Device d = devices.get(i);
                int index = i;
                String action = d.condition() == Condition.CUT ? "接通" : "切断";
                item(g, d.label() + "   " + d.name(), d.condition().text + (data.getBoolean("Admin") ? "    " + action : ""),
                        d.available(), () -> {
                            if (data.getBoolean("Admin")) send("breaker", run, Integer.toString(index));
                        });
            }
        } else {
            section(g, "负载明细", "需求 / 分配 / 输出     金色为拟分配");
            if (tab == 0) grouped(g, live);
            else for (int i = 0; i < devices.size(); i++) if (devices.get(i).type().load()) device(g, i, live);
            gap();
            line(g, "吊机累计卸货 " + data.getLong("Moved") + " 件    " + data.getString("Hoist"), DIM);
        }
    }

    private void grouped(GuiGraphics g, Result live) {
        for (int car : devices.stream().mapToInt(Device::car).distinct().sorted().toArray()) {
            int supply = 0, demand = 0, assigned = 0, used = 0;
            for (int i = 0; i < devices.size(); i++) {
                Device d = devices.get(i);
                if (d.car() != car) continue;
                if (d.type().source()) supply += live.output()[i];
                else used += live.output()[i];
                demand += d.need();
                assigned += given[i];
            }
            boolean open = car == expanded;
            item(g, (open ? "−  " : "+  ") + "#" + car + " 车厢" + (supply > 0 ? "     发电 " + supply : ""),
                    demand + "  /  " + assigned + "  /  " + used, open, () -> expanded = open ? 0 : car);
            if (open) for (int i = 0; i < devices.size(); i++) if (devices.get(i).car() == car) device(g, i, live);
        }
    }

    private void device(GuiGraphics g, int i, Result live) {
        Device d = devices.get(i);
        int output = live.output()[i];
        int start = x + w - 78;
        put(g, d.label(), x + 5, y + 5, w / 4 - 5, TEXT);
        put(g, d.type().load() ? d.need() + " / " + given[i] + " / " + output : "供给 " + output, x + w / 4, y + 5, w / 4, DIM);
        put(g, d.reason(given[i], output), x + w / 2, y + 5, start - x - w / 2, !d.available() ? RED : output > 0 ? MINT : DIM);
        if (controls() && d.need() > 0) {
            int step = d.type().adjustable() ? 5 : d.type().rating;
            button(g, start, y, 20, 17, act("−", () -> draft[i] = Math.max(0, draft[i] - step)), false);
            put(g, "" + draft[i], start + 30, y + 5, 24, draft[i] != given[i] ? GOLD : TEXT);
            button(g, start + 56, y, 20, 17, act("+", () -> draft[i] = Math.min(d.need(), draft[i] + step)), false);
        }
        y += 19;
    }
}
