package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Private run record. Spawn, door and component markers stay local, even on the assembled copy. */
public record CarInstance(UUID id, int number, String template, long version, TrainBox box,
                          List<TrainTemplate.Spawn> spawns, List<String> rooms, List<TrainTemplate.Marker> markers) {
    public CarInstance {
        spawns = List.copyOf(spawns);
        rooms = List.copyOf(rooms);
        markers = List.copyOf(markers);
    }

    public static String room(int slot, String lock) {
        return String.format(Locale.ROOT, "%02d 厢 %s", slot, lock);
    }

    public BlockPos position(TrainTemplate.Marker marker) { return box.world(marker.pos()); }

    /** No workshop coordinates, markers, room list or block entity data on the wire. */
    public CompoundTag summary() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putInt("Number", number);
        tag.putString("Template", template);
        tag.putLong("Version", version);
        tag.put("Box", box.save());
        return tag;
    }

    CompoundTag save() {
        CompoundTag tag = summary();
        tag.put("Spawns", TrainTags.write(spawns, TrainTemplate.Spawn::save));
        tag.put("Rooms", TrainTags.strings(rooms));
        tag.put("Markers", TrainTags.write(markers, TrainTemplate.Marker::save));
        return tag;
    }

    public static CarInstance load(CompoundTag tag) {
        return new CarInstance(tag.getUUID("Id"), tag.getInt("Number"), tag.getString("Template"),
                tag.getLong("Version"), TrainBox.load(tag.getCompound("Box")),
                TrainTags.read(tag, "Spawns", TrainTemplate.Spawn::load), TrainTags.strings(tag, "Rooms"),
                TrainTags.read(tag, "Markers", TrainTemplate.Marker::load));
    }
}
