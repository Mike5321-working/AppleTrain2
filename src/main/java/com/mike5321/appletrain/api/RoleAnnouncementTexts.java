package com.mike5321.appletrain.api;

import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Common-safe role announcement text descriptors used by both server round-end tracking and client HUD rendering.
 * Moved out of client.gui to guarantee dedicated-server classloading safety.
 */
public final class RoleAnnouncementTexts {
    public static final List<RoleAnnouncementText> ROLE_ANNOUNCEMENT_TEXTS = new ArrayList<>();

    public static final RoleAnnouncementText BLANK = registerRoleAnnouncementText(new RoleAnnouncementText("", 0xFFFFFF));
    public static final RoleAnnouncementText CIVILIAN = registerRoleAnnouncementText(new RoleAnnouncementText("civilian", 0x36E51B));
    public static final RoleAnnouncementText VIGILANTE = registerRoleAnnouncementText(new RoleAnnouncementText("vigilante", 0x1B8AE5));
    public static final RoleAnnouncementText KILLER = registerRoleAnnouncementText(new RoleAnnouncementText("killer", 0xC13838));
    public static final RoleAnnouncementText LOOSE_END = registerRoleAnnouncementText(new RoleAnnouncementText("loose_end", 0x9F0000));

    private RoleAnnouncementTexts() {
    }

    public static RoleAnnouncementText registerRoleAnnouncementText(RoleAnnouncementText role) {
        ROLE_ANNOUNCEMENT_TEXTS.add(role);
        return role;
    }

    public static int indexOf(@Nullable RoleAnnouncementText text) {
        int index = ROLE_ANNOUNCEMENT_TEXTS.indexOf(text);
        return index >= 0 ? index : 0;
    }

    public static RoleAnnouncementText byIndex(int index) {
        if (index < 0 || index >= ROLE_ANNOUNCEMENT_TEXTS.size()) {
            return BLANK;
        }
        return ROLE_ANNOUNCEMENT_TEXTS.get(index);
    }

    public static class RoleAnnouncementText {
        private final String name;
        public final int colour;
        public final Component roleText;
        public final Component titleText;
        public final Component welcomeText;
        public final Function<Integer, Component> premiseText;
        public final Function<Integer, Component> goalText;
        public final Component winText;

        public RoleAnnouncementText(String name, int colour) {
            this.name = name;
            this.colour = colour;
            String lower = this.name.toLowerCase(Locale.ROOT);
            this.roleText = Component.translatable("announcement.role." + lower).withColor(this.colour);
            this.titleText = Component.translatable("announcement.title." + lower).withColor(this.colour);
            this.welcomeText = Component.translatable("announcement.welcome", this.roleText).withColor(0xF0F0F0);
            this.premiseText = count -> Component.translatable(count == 1 ? "announcement.premise" : "announcement.premises", count);
            this.goalText = count -> Component.translatable((count == 1 ? "announcement.goal." : "announcement.goals.") + lower, count).withColor(this.colour);
            this.winText = Component.translatable("announcement.win." + lower).withColor(this.colour);
        }

        public String getName() {
            return this.name;
        }

        public Component getLoseText() {
            return this == KILLER ? CIVILIAN.winText : KILLER.winText;
        }

        public @Nullable Component getEndText(@NotNull WinStatus status, Component winner) {
            return switch (status) {
                case NONE -> null;
                case PASSENGERS, TIME -> this == KILLER ? this.getLoseText() : this.winText;
                case KILLERS -> this == KILLER ? this.winText : this.getLoseText();
                case LOOSE_END -> Component.translatable("announcement.win." + LOOSE_END.name.toLowerCase(Locale.ROOT), winner)
                        .withColor(LOOSE_END.colour);
            };
        }
    }
}
