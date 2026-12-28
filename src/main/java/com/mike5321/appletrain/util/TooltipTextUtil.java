package com.mike5321.appletrain.util;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Self-contained tooltip and text formatting helper replacing Ratatouille's TextUtils.
 * Safe to invoke on both client and common/datagen sides.
 */
public final class TooltipTextUtil {
    private TooltipTextUtil() {
    }

    public static @NotNull String getItemTranslationKey(@NotNull Item item) {
        return item.getDescriptionId();
    }

    public static @NotNull List<Component> getTooltipForItem(@NotNull Item item, @NotNull Style style) {
        String key = getItemTranslationKey(item) + ".tooltip";
        Language language = Language.getInstance();
        if (!language.has(key)) {
            return Collections.emptyList();
        }
        return splitLines(language.getOrDefault(key), style);
    }

    public static @NotNull List<Component> getWithLineBreaks(@NotNull Component component) {
        return splitLines(component.getString(), component.getStyle());
    }

    public static @NotNull List<Component> splitLines(@NotNull String rawText, @NotNull Style style) {
        if (rawText.isEmpty()) {
            return Collections.emptyList();
        }
        String[] parts = rawText.split("\n", -1);
        List<Component> lines = new ArrayList<>(parts.length);
        for (String part : parts) {
            lines.add(Component.literal(part).withStyle(style));
        }
        return lines;
    }

    /**
     * Formats snake_case or plain strings into clean display strings without clobbering
     * already capitalized names such as "The Harpy's Feather".
     */
    public static @NotNull String formatValueString(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String normalized = value.replace('_', ' ').trim();
        String[] words = normalized.split("\\s+");
        StringBuilder builder = new StringBuilder(normalized.length());
        for (int i = 0; i < words.length; i++) {
            String word = words[i];
            if (word.isEmpty()) {
                continue;
            }
            if (i > 0) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) {
                builder.append(word.substring(1));
            }
        }
        return builder.toString();
    }
}
