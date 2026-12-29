package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.train.TrainControl;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Common in-world console: fixed navigation and status, scrollable work surface, small validated forms. */
abstract class ControlScreen extends Screen {
    static final int PANEL = 0xff11242b, INK = 0xff0b1c22, TILE = 0xff1b343c, HOVER = 0xff31545c;
    static final int TEXT = 0xffe9f2ee, DIM = 0xffa2bdc2, MINT = 0xff78dfbe, GOLD = 0xffffcd7b, RED = 0xffff9986;
    private final List<Hit> hits = new ArrayList<>();
    private final String prefix;
    final String[] tabs;
    CompoundTag data;
    int tab, x, y, w, top, bottom, mx, my;
    private int left, right, scroll, extent;
    private boolean clipped, pending;
    private String tooltip = "";
    private Form dialog;
    private final List<EditBox> inputs = new ArrayList<>();
    private Hit drag;
    private int grabY;

    private record Hit(int x, int y, int w, int h, Runnable run, String group, int number) {
        boolean over(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }
    record Action(String title, int colour, Runnable run) {}
    record Field(String name, String value, List<String> choices) {
        Field(String name, Object value) { this(name, value.toString(), List.of()); }
        Field(String name, String value, String... choices) { this(name, value, List.of(choices)); }
    }
    private record Form(String title, String warning, List<Field> fields, Consumer<String[]> confirm) {}

    ControlScreen(String name, String prefix, CompoundTag tag, String... tabs) {
        super(Component.literal(name));
        this.prefix = prefix;
        this.tabs = tabs;
        this.data = tag;
    }

    static List<String> strings(CompoundTag t, String key) {
        return t.getList(key, Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
    }

    void receive(CompoundTag tag) { data = tag; pending = false; }
    void send(String op, String... values) {
        if (pending || String.join("\t", values).length() > 2048) return;
        pending = true;
        TrainControl.send(prefix + "." + op, data.getLong("Token"), values);
    }
    void change(int page) { tab = page; scroll = 0; }
    void home() { scroll = 0; }
    String subtitle() { return ""; }
    String hint() { return "滚轮翻页    Esc 关闭"; }
    abstract void body(GuiGraphics gui);
    void drop(String group, int from, int to) {}
    void slide(int mouseX, int begin, int width) {}

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        super.init();
        if (dialog != null) {
            String[] values = values();
            show(dialog);
            for (int i = 0; i < Math.min(inputs.size(), values.length); i++) inputs.get(i).setValue(values[i]);
        }
    }

    // Screen.render normally blurs everything drawn before its widgets, including this console.
    @Override public void renderBackground(GuiGraphics g, int px, int py, float delta) {}

    @Override public void render(GuiGraphics g, int px, int py, float delta) {
        hits.clear();
        mx = px; my = py;
        tooltip = "";
        g.fill(0, 0, width, height, 0x98020a0d);
        int fw = Math.min(width - 12, 680);
        left = (width - fw) / 2;
        right = left + fw;
        int north = Math.max(5, (height - 440) / 2);
        int south = height - north;
        g.fill(left - 1, north - 1, right + 1, south + 1, 0xff4b6b72);
        g.fill(left, north, right, south, PANEL);
        g.fill(left, north, right, north + 25, INK);
        g.fill(left, north, right, north + 2, GOLD);
        // The station sign has twin rail lines and three sleepers.
        g.fill(left + 8, north + 10, left + 24, north + 12, GOLD);
        g.fill(left + 8, north + 17, left + 24, north + 19, GOLD);
        for (int i = 0; i < 3; i++) g.fill(left + 10 + i * 5, north + 8, left + 12 + i * 5, north + 21, GOLD);
        put(g, title.getString(), left + 31, north + 10, fw / 2 - 30, TEXT);
        int sub = left + Math.max(font.width(title.getString()) + 46, fw / 2 - 34);
        put(g, subtitle(), sub, north + 10, right - sub - 33, MINT);
        button(g, right - 23, north + 5, 18, 17, act("×", this::onClose), false);
        boolean rail = fw >= 500 && tabs.length > 1;
        int start = north + 25, end = south - 25;
        int nav = rail ? 104 : 0;
        if (rail) g.fill(left, start, left + nav, end, 0xff102028);
        if (tabs.length > 1) {
            for (int i = 0; i < tabs.length; i++) {
                int k = i;
                int bx = rail ? left + 5 : left + i * fw / tabs.length;
                int bx2 = rail ? left + nav - 5 : left + (i + 1) * fw / tabs.length - 1;
                int by = rail ? start + 6 + i * 24 : start + 1;
                boolean current = tab == i;
                String label = rail ? "0" + (i + 1) + "   " + tabs[i] : tabs[i];
                button(g, bx, by, bx2 - bx, rail ? 22 : 20, new Action(label, current ? GOLD : DIM, () -> change(k)), current);
                if (current) {
                    if (rail) g.fill(bx, by, bx + 2, by + 22, GOLD);
                    else g.fill(bx, by + 18, bx2, by + 20, GOLD);
                }
            }
        }
        top = start + (rail || tabs.length <= 1 ? 0 : 22);
        bottom = end;
        x = left + nav + 9;
        w = right - x - 10;
        y = top + 6 - scroll;
        clipped = true;
        g.enableScissor(left + nav, top, right, bottom);
        body(g);
        g.disableScissor();
        clipped = false;
        extent = Math.max(0, y + 5 + scroll - bottom);
        scroll = Math.clamp(scroll, 0, extent);
        if (extent > 0) {
            int h = bottom - top, thumb = Math.max(10, h * h / (extent + h));
            int offset = (h - thumb) * scroll / extent;
            g.fill(right - 5, top, right - 2, bottom, INK);
            g.fill(right - 5, top + offset, right - 2, top + offset + thumb, DIM);
        }
        g.fill(left, end, right, south, INK);
        String status = data.getString("Status");
        if (pending) status = "正在提交…";
        if (status.isEmpty()) status = hint();
        put(g, status, left + 9, end + 9, fw - 20, data.getBoolean("Failed") ? RED : DIM);
        if (drag != null && !drag.group.equals("distance") && Math.abs(my - grabY) > 3) {
            g.fill(x, Math.clamp(my, top, bottom - 2), x + w, Math.clamp(my, top, bottom - 2) + 2, GOLD);
        }
        if (dialog != null) {
            hits.clear();
            tooltip = "";
            drawForm(g);
        }
        super.render(g, px, py, delta);
        if (!tooltip.isEmpty()) g.renderComponentTooltip(font,
                List.of(Component.literal(tooltip)), mx, my);
    }

    boolean over(int a, int b, int width, int h) {
        return (!clipped || my >= top && my < bottom) && mx >= a && mx < a + width && my >= b && my < b + h;
    }

    void put(GuiGraphics g, String text, int a, int b, int available, int colour) {
        if (available <= 0 || clipped && (b + 10 < top || b >= bottom)) return;
        if (font.width(text) > available) {
            if (over(a, b - 4, available, 17)) tooltip = text;
            text = font.plainSubstrByWidth(text, Math.max(0, available - font.width("…"))) + "…";
        }
        g.drawString(font, text, a, b, colour, false);
    }

    void line(GuiGraphics g, String text, int colour) { put(g, text, x, y + 3, w, colour); y += 15; }
    void paragraph(GuiGraphics g, String message, int colour) {
        for (var part : font.split(Component.literal(message), w)) {
            if (y + 14 >= top && y < bottom) g.drawString(font, part, x, y + 3, colour, false);
            y += 14;
        }
    }
    void section(GuiGraphics g, String title, String value) {
        y += 2;
        int a = x + font.width(title) + 13;
        put(g, title, x, y + 4, w, GOLD);
        if (!value.isEmpty()) put(g, value, a, y + 4, w - a + x, DIM);
        y += 18;
    }
    void gap() { y += 5; }
    Action act(String title, Runnable run) { return new Action(title, TEXT, run); }
    Action good(String title, Runnable run) { return new Action(title, MINT, run); }
    Action warn(String title, Runnable run) { return new Action(title, RED, run); }
    Action call(String label, String op, String... args) { return act(label, () -> send(op, args)); }
    void button(GuiGraphics g, int a, int b, int bw, int bh, Action action, boolean on) {
        if (bw < 2 || clipped && (b + bh <= top || b >= bottom)) return;
        boolean hover = over(a, b, bw, bh);
        g.fill(a, b, a + bw, b + bh, hover ? HOVER : on ? 0xff27434a : TILE);
        if (on) g.fill(a, b + 2, a + 2, b + bh - 2, MINT);
        int len = Math.min(font.width(action.title), bw - 6);
        put(g, action.title, a + (bw - len) / 2, b + (bh - 9) / 2 + 1, bw - 6, action.colour);
        hit(a, b, bw, bh, action.run, "", -1);
    }
    void hit(int a, int b, int bw, int bh, Runnable run, String group, int number) {
        int y0 = clipped ? Math.max(top, b) : b;
        int y1 = clipped ? Math.min(bottom, b + bh) : b + bh;
        if (y1 > y0) hits.add(new Hit(a, y0, bw, y1 - y0, run, group, number));
    }
    void row(GuiGraphics g, Action... actions) { row(g, -1, actions); }
    void row(GuiGraphics g, int selected, Action... actions) {
        for (int i = 0; i < actions.length; i++) {
            int a = x + i * (w + 3) / actions.length;
            button(g, a, y, x + (i + 1) * (w + 3) / actions.length - a - 3, 18, actions[i], selected == i);
        }
        y += 21;
    }
    void item(GuiGraphics g, String text, String value, boolean selected, Runnable click) {
        item(g, text, value, selected, click, "", -1);
    }
    void item(GuiGraphics g, String text, String value, boolean selected, Runnable click, String group, int index) {
        if (y + 19 >= top && y < bottom) {
            g.fill(x, y, x + w, y + 18, over(x, y, w, 18) ? HOVER : selected ? 0xff294750 : TILE);
            if (selected) g.fill(x, y, x + 2, y + 18, MINT);
            int left = Math.max(w / 2, w - font.width(value) - 16);
            put(g, text, x + 6, y + 5, left - 9, selected ? MINT : TEXT);
            put(g, value, x + Math.max(w - font.width(value) - 6, left), y + 5, w - left - 4, DIM);
            hit(x, y, w, 18, click, group, index);
        }
        y += 20;
    }

    void form(String title, Consumer<String[]> confirm, Field... fields) {
        show(new Form(title, "", List.of(fields), confirm));
    }
    void confirm(String title, String warning, Runnable confirm) {
        show(new Form(title, warning, List.of(), unused -> confirm.run()));
    }
    private int formWidth() { return Math.min(350, width - 26); }
    private int formHeight() { return 62 + (dialog.warning.isEmpty() ? 0 : 27) + dialog.fields.size() * 20; }

    private void show(Form form) {
        clearWidgets();
        setFocused(null);
        inputs.clear();
        dialog = form;
        drag = null;
        if (form == null) return;
        int a = (width - formWidth()) / 2 + 97;
        int b = (height - formHeight()) / 2 + 25;
        for (Field f : form.fields) {
            EditBox box = new EditBox(font, a, b, formWidth() - 109, 16, Component.literal(f.name));
            box.setMaxLength(64);
            box.setFilter(v -> !v.contains("\t"));
            box.setValue(f.value);
            if (f.choices.isEmpty()) addRenderableWidget(box);
            inputs.add(box);
            b += 20;
        }
        if (!children().isEmpty()) setInitialFocus(children().getFirst());
    }

    private void drawForm(GuiGraphics g) {
        int fw = formWidth(), fh = formHeight();
        int a = (width - fw) / 2, b = (height - fh) / 2;
        g.fill(0, 0, width, height, 0xb000080d);
        g.fill(a - 1, b - 1, a + fw + 1, b + fh + 1, GOLD);
        g.fill(a, b, a + fw, b + fh, PANEL);
        put(g, dialog.title, a + 10, b + 9, fw - 20, GOLD);
        if (!dialog.warning.isEmpty()) {
            g.drawWordWrap(font, Component.literal(dialog.warning), a + 10, b + 27, fw - 20, TEXT);
        }
        for (int i = 0; i < dialog.fields.size(); i++) {
            Field f = dialog.fields.get(i);
            put(g, f.name, a + 10, b + 30 + i * 20, 81, DIM);
            if (!f.choices.isEmpty()) {
                EditBox box = inputs.get(i);
                int n = f.choices.indexOf(box.getValue());
                int col = a + 96, row = b + 24 + i * 20;
                button(g, col, row, 20, 17, act("‹", () -> box.setValue(f.choices.get(Math.floorMod(n - 1, f.choices.size())))), false);
                String val = box.getValue().isEmpty() ? "—" : box.getValue();
                button(g, col + 23, row, fw - 131, 17, good(val + "  ›", () -> box.setValue(f.choices.get((n + 1) % f.choices.size()))), false);
            }
        }
        button(g, a + 10, b + fh - 26, fw / 2 - 12, 18, act("取消", () -> show(null)), false);
        button(g, a + fw / 2 + 2, b + fh - 26, fw / 2 - 12, 18, good("确认", this::commit), true);
    }

    private String[] values() { return inputs.stream().map(EditBox::getValue).map(String::trim).toArray(String[]::new); }
    private void commit() {
        Form f = dialog;
        String[] args = values();
        show(null);
        f.confirm.accept(args);
    }

    @Override public boolean mouseClicked(double px, double py, int button) {
        if (button != 0) return false;
        if (dialog != null && super.mouseClicked(px, py, button)) return true;
        for (Hit hit : hits.reversed()) {
            if (!hit.over(px, py)) continue;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 0.8f));
            if (!hit.group.isEmpty()) {
                drag = hit;
                grabY = (int) py;
                if (hit.group.equals("distance")) slide((int)px, hit.x, hit.w);
            } else {
                hit.run.run();
                hits.clear();
            }
            return true;
        }
        return false;
    }

    @Override public boolean mouseDragged(double px, double py, int button, double dx, double dy) {
        if (drag == null) return super.mouseDragged(px, py, button, dx, dy);
        if (drag.group.equals("distance")) slide((int)px, drag.x, drag.w);
        else if (py < top + 8 || py > bottom - 8) scroll = Math.clamp(scroll + (py < top + 8 ? -6 : 6), 0, extent);
        return true;
    }

    @Override public boolean mouseReleased(double px, double py, int button) {
        if (drag == null) return super.mouseReleased(px, py, button);
        Hit start = drag;
        drag = null;
        if (start.group.equals("distance")) return true;
        for (Hit other : hits) {
            if (!start.group.equals(other.group) || !other.over(px, py)) continue;
            if (start.number == other.number) start.run.run();
            else drop(start.group, start.number, other.number);
            break;
        }
        return true;
    }

    @Override public boolean mouseScrolled(double px, double py, double horizontal, double vertical) {
        if (dialog == null) scroll = Math.clamp(scroll - (int)(vertical * 30), 0, extent);
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (dialog != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) { show(null); return true; }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) { commit(); return true; }
        } else {
            if (key == GLFW.GLFW_KEY_HOME) { home(); return true; }
            if (key == GLFW.GLFW_KEY_END) { scroll = extent; return true; }
            if (key == GLFW.GLFW_KEY_PAGE_DOWN || key == GLFW.GLFW_KEY_PAGE_UP) {
                scroll = Math.clamp(scroll + (key == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1) * (bottom - top - 10), 0, extent);
                return true;
            }
            if (key >= GLFW.GLFW_KEY_1 && key < GLFW.GLFW_KEY_1 + tabs.length) {
                change(key - GLFW.GLFW_KEY_1);
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }
}
