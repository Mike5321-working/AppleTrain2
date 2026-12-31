package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.train.TrainControl;
import com.mike5321.appletrain.train.TrainTemplate;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Focused tool window: clean header, at most one flat tab bar, scrollable work surface, small validated forms. */
final class ControlScreen extends Screen {
    static final int PANEL = 0xff11242b, INK = 0xff0b1c22, TILE = 0xff1b343c, HOVER = 0xff31545c;
    static final int TEXT = 0xffe9f2ee, DIM = 0xffa2bdc2, MINT = 0xff78dfbe, GOLD = 0xffffcd7b, RED = 0xffff9986;
    private final List<Hit> hits = new ArrayList<>();
    private final String tool;
    private final boolean admin, isolated;
    private record Page(ControlPanel panel, int index) {
        String key() { return panel.headings[index]; }
        String label() { return ui("page." + key()); }
    }

    static String ui(String key, Object... args) {
        return Component.translatable("gui.appletrain.console." + key, args).getString();
    }

    private DispatchPanel dispatch;
    private EditorPanel editor;
    private CreatorPanel creator;
    private PowerPanel power;
    private YardPanel yard;
    private final ControlPanel idlePower = new ControlPanel(this, "power", new CompoundTag(), "power") {
        private final ConsoleTools tools = new ConsoleTools(this);
        @Override void body(GuiGraphics g) {
            section(g, "当前未激活能源调度", "仅主世界运行中的列车可用");
            paragraph(g, "在主世界用【行车与观景遥控器】准备正式列车，或用【场地与对局旗帜】开局后，可在此实时分配各车厢电力。", DIM);
            if (admin) tools.powerCommands(g);
        }
    };
    private final ControlPanel eventsPanel = new ControlPanel(this, "events", new CompoundTag(), "events") {
        private final ConsoleTools tools = new ConsoleTools(this);
        @Override String subtitle() {
            return dispatch == null ? "" : dispatch.summary();
        }
        @Override void body(GuiGraphics g) {
            if (dispatch != null && dispatch.data.contains("Run") && dispatch.data.contains("Zones")
                    && dispatch.data.getBoolean("Ready") && !dispatch.data.getBoolean("Ended")) {
                dispatch.renderZones(g, this);
                gap();
            }
            tools.eventDirector(g);
        }
    };
    private ControlPanel submitting;
    private Runnable afterEdit;
    private int top, bottom, mx, my, drawingPage, ticks;
    int clickedPage;
    private int left, right, scroll, extent;
    private boolean clipped, failed;
    private String status = "", requested = "";
    private int requestedPage;
    private boolean guide;
    private int beforeGuide;
    private String tooltip = "";
    private Form dialog;
    private String formError = "";
    private final List<EditBox> inputs = new ArrayList<>();
    private Hit drag;
    private int grabY;

    private record Hit(int x, int y, int w, int h, Runnable run, String group, int number, int page) {
        boolean over(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }
    record Action(String title, int colour, Runnable run) {}
    private enum Input { TEXT, ID, INTEGER }
    record Field(String name, String value, List<String> choices, boolean translated, boolean editable, Input input) {
        Field(String name, String value, List<String> choices, boolean translated, boolean editable) {
            this(name, value, choices, translated, editable, Input.TEXT);
        }
        static Field id(String name, String value) { return new Field(name, value, List.of(), false, false, Input.ID); }
        static Field number(String name, int value) {
            return new Field(name, Integer.toString(value), List.of(), false, false, Input.INTEGER);
        }
        String error(String raw) {
            try {
                if (input == Input.ID) TrainTemplate.id(raw);
                if (input == Input.INTEGER) Integer.parseInt(raw);
                return "";
            } catch (IllegalArgumentException invalid) {
                return name + (input == Input.ID ? "：用中文、字母、数字或 _ 开头，可含 . 和 -，最多 48 位" : "：请输入整数");
            }
        }
        Field(String name, Object value) { this(name, value.toString(), List.of(), false, false); }
        Field(String name, String value, List<String> choices) { this(name, value, choices, false, false); }
        Field(String name, String value, List<String> choices, boolean translated) { this(name, value, choices, translated, false); }
        Field(String name, String value, String... choices) { this(name, value, List.of(choices), false, false); }
        static Field options(String name, String value, String... choices) {
            return new Field(name, value, List.of(choices), true, false);
        }
        static Field editable(String name, String value, List<String> suggestions) {
            return new Field(name, value, suggestions, false, true, Input.ID);
        }
        String display(String raw) {
            if (raw.isEmpty()) return "—";
            return translated ? option(raw) : raw;
        }
    }
    static String option(String id) {
        return ui("option." + id.toLowerCase(java.util.Locale.ROOT));
    }
    private record Form(String title, String warning, List<Field> fields, Consumer<String[]> confirm) {}

    private static String toolKey(CompoundTag header) {
        String t = header.getString("Tool");
        return t.isEmpty() ? (header.getBoolean("Private") ? "yard" : "workshop") : t;
    }

    ControlScreen(CompoundTag header) {
        super(Component.translatable("gui.appletrain.tool." + toolKey(header)));
        tool = toolKey(header);
        admin = header.getBoolean("Admin");
        isolated = header.getBoolean("Private");
    }

    boolean isAdmin() { return admin; }
    String tool() { return tool; }

    void receive(String kind, CompoundTag tag) {
        // Never let a refresh recreate a dismissed console or discard another panel's draft.
        switch (kind) {
            case "Dispatch" -> {
                if (!admin) return;
                if (dispatch == null) dispatch = new DispatchPanel(this, tag);
                else {
                    var old = dispatch.data;
                    if (!failed && (!old.getString("Round").equals(tag.getString("Round"))
                            || !old.getString("Run").equals(tag.getString("Run"))
                            || old.getBoolean("Busy") != tag.getBoolean("Busy"))) status = "";
                    dispatch.receive(tag);
                }
                if (!tag.getBoolean("Power")) power = null;
                else if (power == null && tag.getBoolean("Refresh") && "power".equals(tool)) TrainControl.send("power", 0);
            }
            case "Editor" -> {
                if (!admin) return;
                if (editor == null) {
                    editor = new EditorPanel(this, tag);
                    creator = new CreatorPanel(this, editor);
                } else editor.receive(tag);
                if (afterEdit != null && !tag.getBoolean("Open")) {
                    if (!tag.getBoolean("Failed")) afterEdit.run();
                    afterEdit = null;
                }
            }
            case "Yard" -> {
                if (yard == null) yard = new YardPanel(this, tag);
                else yard.receive(tag);
            }
            case "Power" -> {
                if (isolated) return;
                if (power == null || !power.matches(tag)) power = new PowerPanel(this, tag);
                else power.receive(tag);
            }
            case "PowerClosed" -> { power = null; submitting = null; }
        }
        if (!tag.getBoolean("Refresh") && !tag.getBoolean("Open")) {
            status = tag.getString("Status");
            failed = tag.getBoolean("Failed");
        }
        if (dialog == null && !tag.getBoolean("Refresh")) hits.clear();
    }

    @Override public void tick() {
        if (++ticks % 10 == 0 && admin && !"yard".equals(tool) && (dispatch == null || !dispatch.pending)) {
            TrainControl.send("dispatch.refresh", 0);
        }
        if (power != null && !power.pending && ticks % 15 == 0) power.refresh();
    }

    void submitted(ControlPanel panel) { submitting = panel; }
    EditorPanel editor() { return editor; }
    DispatchPanel dispatch() { return dispatch; }
    boolean running() { return dispatch != null && (dispatch.data.contains("Run") || dispatch.data.getBoolean("Busy")); }
    void tour(String name) {
        if (editor == null || editor.pending) return;
        editor.send("tour", name);
    }

    void preview() {
        if (editor == null || editor.pending) return;
        editor.send("preview");
    }

    void leaveTrain() { if (editor != null) editor.send("leave"); }
    void jump(String prefix, int page) {
        afterEdit = null;
        requested = prefix;
        requestedPage = page;
        guide = false;
        scroll = 0;
        drag = null;
        status = "";
        failed = false;
    }

    void toggleGuide() {
        afterEdit = null;
        if (!guide) beforeGuide = scroll;
        guide = !guide;
        scroll = guide ? 0 : beforeGuide;
        drag = null;
        hits.clear();
    }

    private void select(Page page) {
        if (editor != null) editor.cancelPicker();
        jump(page.panel.prefix, page.index);
    }

    private List<Page> buildPages() {
        var pages = new ArrayList<Page>();
        if (isolated) {
            if (yard != null) {
                for (int i = 0; i < yard.headings.length; i++) pages.add(new Page(yard, i));
            }
            return pages;
        }
        switch (tool) {
            case "workshop" -> {
                if (creator != null) pages.add(new Page(creator, 0));
            }
            case "templates" -> {
                if (editor != null) pages.add(new Page(editor, 0));
            }
            case "markers" -> {
                if (editor != null) pages.add(new Page(editor, 1));
            }
            case "blueprint" -> {
                if (editor != null) {
                    pages.add(new Page(editor, 2));
                    pages.add(new Page(editor, 4));
                }
            }
            case "route" -> {
                if (editor != null) pages.add(new Page(editor, 3));
            }
            case "dispatch" -> {
                if (dispatch != null) pages.add(new Page(dispatch, 0));
            }
            case "power" -> pages.add(new Page(power != null ? power : idlePower, 0));
            case "events" -> {
                if (editor != null && dispatch != null) pages.add(new Page(editor, 5));
                if (dispatch != null) pages.add(new Page(eventsPanel, 0));
            }
            case "match" -> {
                if (creator != null && dispatch != null) {
                    pages.add(new Page(creator, 1));
                    pages.add(new Page(creator, 2));
                }
            }
            case "yard" -> {
                if (yard != null) {
                    for (int i = 0; i < yard.headings.length; i++) pages.add(new Page(yard, i));
                }
            }
            default -> {
                if (creator != null) pages.add(new Page(creator, 0));
            }
        }
        return pages;
    }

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
        put(g, title.getString(), left + 31, north + 10, fw / 2 - 20, TEXT);
        int sub = left + Math.max(font.width(title.getString()) + 44, fw / 2 - 24);
        String summary = isolated ? ui("page.yard") : "yard".equals(tool) ? ui("page.yard") : "power".equals(tool) ? ui("page.power") : "";
        if (dispatch != null) summary = dispatch.summary();
        else if (yard != null && yard.data.getBoolean("Trial")) summary = yard.data.getInt("Speed") + " km/h";
        put(g, summary, sub, north + 10, right - sub - 94, MINT);
        button(g, right - 87, north + 5, 60, 17, good(ui(guide ? "back" : "guide"), this::toggleGuide), guide);
        button(g, right - 23, north + 5, 18, 17, act("×", this::onClose), false);
        int start = north + 25, end = south - 25;
        var pages = buildPages();
        Page active = pages.stream().filter(p -> p.panel.prefix.equals(requested) && p.index == requestedPage)
                .findFirst().orElse(pages.isEmpty() ? null : pages.getFirst());
        top = start;
        bottom = end;
        if (pages.size() > 1) {
            for (int i = 0; i < pages.size(); i++) {
                Page page = pages.get(i);
                int bx = left + i * fw / pages.size();
                int next = left + (i + 1) * fw / pages.size();
                button(g, bx, top + 1, next - bx - 1, 17, act(page.label(), () -> select(page)), page.equals(active));
            }
            top += 19;
        }
        int x = left + 9, w = right - x - 10;
        int y = top + 6 - scroll;
        clipped = true;
        g.enableScissor(left, top, right, bottom);
        if (active == null) {
            put(g, ui("loading"), x, y, w, DIM);
        } else {
            drawingPage = active.index;
            y = active.panel.render(g, font, x, y, w, top, bottom, active.index, guide);
        }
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
        String note = submitting != null && submitting.pending ? "正在提交…" : status;
        if (note.isEmpty()) note = ui(guide ? "guide_footer" : "footer");
        put(g, note, left + 9, end + 9, fw - 20, failed ? RED : DIM);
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

    static Action act(String title, Runnable run) { return new Action(title, TEXT, run); }
    static Action good(String title, Runnable run) { return new Action(title, MINT, run); }
    static Action warn(String title, Runnable run) { return new Action(title, RED, run); }
    void button(GuiGraphics g, int a, int b, int bw, int bh, Action action, boolean on) {
        if (bw < 2 || clipped && (b + bh <= top || b >= bottom)) return;
        boolean hover = over(a, b, bw, bh);
        g.fill(a, b, a + bw, b + bh, hover ? HOVER : on ? 0xff27434a : TILE);
        if (on) g.fill(a, b + 2, a + 2, b + bh - 2, MINT);
        int len = Math.min(font.width(action.title), bw - 6);
        put(g, action.title, a + (bw - len) / 2, b + (bh - 9) / 2 + 1, bw - 6, on ? GOLD : action.colour);
        hit(a, b, bw, bh, action.run, "", -1);
    }
    void hit(int a, int b, int bw, int bh, Runnable run, String group, int number) {
        int y0 = clipped ? Math.max(top, b) : b;
        int y1 = clipped ? Math.min(bottom, b + bh) : b + bh;
        if (y1 > y0) hits.add(new Hit(a, y0, bw, y1 - y0, run, group, number, drawingPage));
    }
    void form(String title, Consumer<String[]> confirm, Field... fields) {
        show(new Form(title, "", List.of(fields), confirm));
    }
    void form(String title, String hint, Consumer<String[]> confirm, Field... fields) {
        show(new Form(title, hint, List.of(fields), confirm));
    }
    void confirm(String title, String warning, Runnable confirm) {
        show(new Form(title, warning, List.of(), unused -> confirm.run()));
    }
    private int formWidth() { return Math.min(368, width - 24); }
    private int warningHeight() {
        if (dialog == null || dialog.warning.isEmpty()) return 0;
        return font.split(Component.literal(dialog.warning), formWidth() - 20).size() * 10 + 8;
    }
    private int fieldStride() {
        int count = dialog.fields.size();
        return count == 0 ? 20 : Math.clamp((height - 66 - warningHeight()) / count, 18, 20);
    }
    private int formHeight() { return 62 + warningHeight() + dialog.fields.size() * fieldStride(); }

    private void show(Form form) {
        clearWidgets();
        setFocused(null);
        inputs.clear();
        dialog = form;
        formError = "";
        drag = null;
        if (form == null) return;
        int fw = formWidth();
        int a = (width - fw) / 2 + 97;
        int b = (height - formHeight()) / 2 + 25 + warningHeight();
        for (Field f : form.fields) {
            int boxW = f.editable && !f.choices.isEmpty() ? fw - 147 : fw - 109;
            EditBox box = new EditBox(font, a, b, boxW, 16, Component.literal(f.name));
            box.setMaxLength(64);
            box.setFilter(v -> !v.contains("\t"));
            box.setValue(f.value);
            if (f.choices.isEmpty() || f.editable) addRenderableWidget(box);
            inputs.add(box);
            b += fieldStride();
        }
        if (!children().isEmpty()) setInitialFocus(children().getFirst());
    }

    private void drawForm(GuiGraphics g) {
        int fw = formWidth(), fh = formHeight(), wh = warningHeight();
        int a = (width - fw) / 2, b = (height - fh) / 2;
        g.fill(0, 0, width, height, 0xb000080d);
        g.fill(a - 1, b - 1, a + fw + 1, b + fh + 1, GOLD);
        g.fill(a, b, a + fw, b + fh, PANEL);
        put(g, formError.isEmpty() ? dialog.title : formError, a + 10, b + 9, fw - 20, formError.isEmpty() ? GOLD : RED);
        if (!dialog.warning.isEmpty()) {
            g.drawWordWrap(font, Component.literal(dialog.warning), a + 10, b + 25, fw - 20, DIM);
        }
        int fieldTop = b + 25 + wh;
        for (int i = 0; i < dialog.fields.size(); i++) {
            Field f = dialog.fields.get(i);
            put(g, f.name, a + 10, fieldTop + 5 + i * fieldStride(), 81, DIM);
            if (!f.choices.isEmpty()) {
                EditBox box = inputs.get(i);
                int n = f.choices.indexOf(box.getValue());
                int row = fieldTop - 1 + i * fieldStride();
                if (f.editable) {
                    button(g, a + fw - 46, row, 36, 17, good("常用 ›",
                            () -> box.setValue(f.choices.get((n + 1) % f.choices.size()))), false);
                } else {
                    int col = a + 96;
                    button(g, col, row, 20, 17, act("‹", () -> box.setValue(f.choices.get(Math.floorMod(n - 1, f.choices.size())))), false);
                    String val = f.display(box.getValue());
                    button(g, col + 23, row, fw - 131, 17, good(val + "  ›", () -> box.setValue(f.choices.get((n + 1) % f.choices.size()))), false);
                }
            }
        }
        button(g, a + 10, b + fh - 26, fw / 2 - 12, 18, act("取消", () -> show(null)), false);
        button(g, a + fw / 2 + 2, b + fh - 26, fw / 2 - 12, 18, good("确认", this::commit), true);
    }

    private String[] values() { return inputs.stream().map(EditBox::getValue).map(String::trim).toArray(String[]::new); }
    private void commit() {
        Form f = dialog;
        String[] args = values();
        for (int i = 0; i < args.length; i++) {
            formError = f.fields.get(i).error(args[i]);
            if (!formError.isEmpty()) {
                setFocused(inputs.get(i));
                return;
            }
        }
        show(null);
        f.confirm.accept(args);
    }

    @Override public boolean mouseClicked(double px, double py, int button) {
        if (button != 0) return false;
        if (dialog != null && super.mouseClicked(px, py, button)) return true;
        for (Hit hit : hits.reversed()) {
            if (!hit.over(px, py)) continue;
            clickedPage = hit.page;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 0.8f));
            if (!hit.group.isEmpty()) {
                drag = hit;
                grabY = (int) py;
                if (editor != null && hit.group.equals("distance")) editor.slide((int)px, hit.x, hit.w);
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
        if (editor != null && drag.group.equals("distance")) editor.slide((int)px, drag.x, drag.w);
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
            clickedPage = start.page;
            if (start.number == other.number) start.run.run();
            else if (editor != null) editor.drop(start.group, start.number, other.number);
            break;
        }
        return true;
    }

    @Override public boolean mouseScrolled(double px, double py, double horizontal, double vertical) {
        if (dialog == null) {
            scroll = Math.clamp(scroll - (int)(vertical * 30), 0, extent);
        }
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (dialog != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) { show(null); return true; }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) { commit(); return true; }
        } else {
            if (guide && key == GLFW.GLFW_KEY_ESCAPE) { toggleGuide(); return true; }
            if (key == GLFW.GLFW_KEY_F1) { toggleGuide(); return true; }
            if (key == GLFW.GLFW_KEY_HOME) { scroll = 0; return true; }
            if (key == GLFW.GLFW_KEY_END) { scroll = extent; return true; }
            if (key == GLFW.GLFW_KEY_PAGE_DOWN || key == GLFW.GLFW_KEY_PAGE_UP) {
                scroll = Math.clamp(scroll + (key == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1) * (bottom - top - 10), 0, extent);
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }
}
