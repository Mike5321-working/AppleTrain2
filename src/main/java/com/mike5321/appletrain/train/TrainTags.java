package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import net.minecraft.world.level.GameType;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.List;
import java.util.function.Function;

/** List helpers shared by the versioned save format and the explicitly whitelisted public view. */
final class TrainTags {
    private TrainTags() {}

    static <T> ListTag write(Collection<T> entries, Function<T, ? extends Tag> encode) {
        ListTag list = new ListTag();
        for (T entry : entries) list.add(encode.apply(entry));
        return list;
    }

    static <T> List<T> read(CompoundTag tag, String key, Function<CompoundTag, T> decode) {
        return tag.getList(key, Tag.TAG_COMPOUND).stream().map(t -> decode.apply((CompoundTag) t)).toList();
    }

    static CompoundTag modes(Map<UUID, GameType> entries) {
        CompoundTag tag = new CompoundTag();
        entries.forEach((id, mode) -> tag.putString(id.toString(), mode.getName()));
        return tag;
    }

    static void readModes(CompoundTag tag, Map<UUID, GameType> entries) {
        for (String key : tag.getAllKeys()) {
            entries.put(UUID.fromString(key), GameType.byName(tag.getString(key), GameType.ADVENTURE));
        }
    }

    static ListTag strings(Collection<String> entries) {
        return write(entries, StringTag::valueOf);
    }

    static List<String> strings(CompoundTag tag, String key) {
        return tag.getList(key, Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
    }
}
