package com.mike5321.appletrain.client.train;

import com.mike5321.appletrain.train.TrainControl;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;

import static com.mike5321.appletrain.client.train.ControlScreen.*;

/** One section of the console. Scrolling, hit testing, dialogs and focus belong to the shared screen. */
abstract class ControlPanel {
    final ControlScreen screen;
    final String prefix;
    final String[] headings;
    CompoundTag data;
    private Font font;
    private int top, bottom;
    int x, y, w, tab;
    boolean pending;

    ControlPanel(ControlScreen screen, String prefix, CompoundTag data, String... headings) {
        this.screen = screen;
        this.prefix = prefix;
        this.data = data;
        this.headings = headings;
    }

    int render(GuiGraphics g, Font font, int x, int y, int w, int top, int bottom, int page, boolean guide) {
        this.font = font;
        this.x = x;
        this.y = y;
        this.w = w;
        this.top = top;
        this.bottom = bottom;
        tab = page;
        String title = ui("page." + headings[tab]);
        g.fill(x, y, x + w, y + 18, INK);
        g.fill(x, y, x + 2, y + 18, GOLD);
        put(g, title, x + 7, y + 5, w - 7, TEXT);
        int after = font.width(title) + 20;
        put(g, guide ? ui("guide") : subtitle(), x + after, y + 5, w - after - 4, MINT);
        this.y += 21;
        if (guide) {
            int step = 1;
            for (String line : ui("help." + headings[tab]).split("\n")) {
                gap();
                paragraph(g, (step++) + ".  " + line, TEXT);
            }
            gap();
            row(g, good(ui("back"), screen::toggleGuide));
        } else body(g);
        return this.y;
    }

    static List<String> strings(CompoundTag t, String key) {
        return t.getList(key, Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
    }

    void receive(CompoundTag tag) { data = tag; if (!tag.getBoolean("Refresh")) pending = false; }
    void send(String op, String... values) {
        if (pending || String.join("\t", values).length() > 2048) return;
        pending = true;
        screen.submitted(this);
        TrainControl.send(prefix + "." + op, data.getLong("Token"), values);
    }
    void home() { screen.jump(prefix, screen.clickedPage); }
    void change(int page) { screen.jump(prefix, page); }
    String subtitle() { return ""; }
    abstract void body(GuiGraphics gui);
    void button(GuiGraphics g, int a, int b, int bw, int bh, Action action, boolean on) {
        screen.button(g, a, b, bw, bh, action, on);
    }
    void hit(int a, int b, int bw, int bh, Runnable run, String group, int number) {
        screen.hit(a, b, bw, bh, run, group, number);
    }
    void put(GuiGraphics g, String text, int a, int b, int available, int colour) {
        screen.put(g, text, a, b, available, colour);
    }
    void form(String title, Consumer<String[]> confirm, Field... fields) { screen.form(title, confirm, fields); }
    void form(String title, String hint, Consumer<String[]> confirm, Field... fields) { screen.form(title, hint, confirm, fields); }
    void confirm(String title, String warning, Runnable confirm) { screen.confirm(title, warning, confirm); }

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
    Action call(String label, String op, String... args) { return act(label, () -> send(op, args)); }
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
            g.fill(x, y, x + w, y + 18, screen.over(x, y, w, 18) ? HOVER : selected ? 0xff294750 : TILE);
            if (selected) g.fill(x, y, x + 2, y + 18, MINT);
            int left = Math.max(w / 2, w - font.width(value) - 16);
            put(g, text, x + 6, y + 5, left - 9, selected ? MINT : TEXT);
            put(g, value, x + Math.max(w - font.width(value) - 6, left), y + 5, w - left - 4, DIM);
            hit(x, y, w, 18, click, group, index);
        }
        y += 20;
    }

    void drop(String group, int from, int to) {}
    void slide(int mouseX, int begin, int width) {}
}
