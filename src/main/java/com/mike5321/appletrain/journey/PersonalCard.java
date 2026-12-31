package com.mike5321.appletrain.journey;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/** A private, read-only projection. No roster, pending requests or other players' objectives. */
public record PersonalCard(boolean physician, String title, String note, List<Goal> goals, boolean alive, boolean arrived) {
    public static final int TOTAL = 100;
    public static final int THRESHOLD = 60;

    public record Goal(String text, int earned, int max) {
        public Goal(String text, boolean done, int max) { this(text, done ? max : 0, max); }
    }

    public PersonalCard {
        goals = List.copyOf(goals);
        if (goals.stream().mapToInt(Goal::max).sum() != TOTAL
                || goals.stream().anyMatch(g -> g.earned < 0 || g.earned > g.max)) {
            throw new IllegalArgumentException("个人目标必须合计 100 分");
        }
    }

    public int score() { return goals.stream().mapToInt(Goal::earned).sum(); }
    public boolean won() { return arrived && alive && score() > THRESHOLD; }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("Physician", physician);
        tag.putString("Title", title);
        tag.putString("Note", note);
        tag.putBoolean("Alive", alive);
        tag.putBoolean("Arrived", arrived);
        ListTag rows = new ListTag();
        for (Goal goal : goals) {
            CompoundTag row = new CompoundTag();
            row.putString("Text", goal.text);
            row.putInt("Earned", goal.earned);
            row.putInt("Max", goal.max);
            rows.add(row);
        }
        tag.put("Goals", rows);
        return tag;
    }

    public static PersonalCard load(CompoundTag tag) {
        var rows = new ArrayList<Goal>();
        for (Tag entry : tag.getList("Goals", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            rows.add(new Goal(row.getString("Text"), row.getInt("Earned"), row.getInt("Max")));
        }
        return new PersonalCard(tag.getBoolean("Physician"), tag.getString("Title"), tag.getString("Note"), rows,
                tag.getBoolean("Alive"), tag.getBoolean("Arrived"));
    }
}
