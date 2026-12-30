package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/** A reference to a building in appletrain:workshop. The building itself is read again at dispatch. */
public record TrainTemplate(String name, int revision, TrainBox box, @Nullable BlockPos anchor,
                            List<Spawn> spawns, List<Marker> markers, @Nullable Scenery scenery) {
    private static final Pattern ID = Pattern.compile("[\\p{IsHan}a-zA-Z0-9_][\\p{IsHan}a-zA-Z0-9_.-]{0,47}");

    public static String id(String name) {
        if (name == null || name.length() > 48 || !ID.matcher(name).matches()) {
            throw new IllegalArgumentException("无效 ID " + name + "（中文、字母、数字、_、-、.，至多 48 字符）");
        }
        return name;
    }

    public TrainTemplate {
        id(name);
        box.checkSize();
        spawns = List.copyOf(spawns);
        markers = List.copyOf(markers);
        if (spawns.size() > 128 || markers.size() > 256) throw new IllegalArgumentException(name + " 标记过多");
    }

    public static TrainTemplate car(String name, TrainBox box) {
        return new TrainTemplate(name, 1, box, null, List.of(), List.of(), null);
    }

    public boolean isCar() { return scenery == null; }

    public TrainTemplate reselect(TrainBox selection) {
        // Retain the absolute location of each existing marker even when the minimum corner changes.
        BlockPos delta = box.min().subtract(selection.min());
        return new TrainTemplate(name, revision + 1, selection, anchor == null ? null : anchor.offset(delta),
                spawns.stream().map(p -> new Spawn(p.feet.offset(delta), p.yaw)).toList(),
                markers.stream().map(m -> m.shift(delta)).toList(),
                scenery == null ? null : scenery.shift(delta));
    }

    public TrainTemplate edit(@Nullable BlockPos base, List<Spawn> starts, List<Marker> points) {
        return new TrainTemplate(name, revision + 1, box, base, starts, points, scenery);
    }

    public TrainTemplate scene(Scenery settings) {
        if (isCar()) throw new IllegalArgumentException(name + " 不是景物");
        return new TrainTemplate(name, revision + 1, box, anchor, spawns, markers, settings);
    }

    public record Spawn(BlockPos feet, float yaw) {
        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Feet", feet.asLong());
            tag.putFloat("Yaw", yaw);
            return tag;
        }

        static Spawn load(CompoundTag tag) {
            return new Spawn(BlockPos.of(tag.getLong("Feet")), tag.getFloat("Yaw"));
        }
    }

    public enum Purpose { FRONT, REAR, SIDE, ROOF, DEVICE, DECORATION, WINDOW, END_WINDOW, ROOM, FRAGILE }

    /** Local aperture and outside clearance, in blocks. Markers are metadata, not live switches. */
    public record Marker(String name, Purpose purpose, BlockPos pos, Direction facing, int width, int height, int clearance) {
        public Marker {
            id(name);
            Objects.requireNonNull(facing);
            if (width < 1 || height < 1 || clearance < 0 || width > 32 || height > 32 || clearance > 32) {
                throw new IllegalArgumentException("门洞尺寸应为 1–32，净空为 0–32");
            }
            if (purpose == Purpose.END_WINDOW && (facing.getAxis() != Direction.Axis.X || height < 2 || clearance != 0)) {
                throw new IllegalArgumentException("端窗朝向 west 或 east，高度至少 2，净空填 0");
            }
            if (purpose == Purpose.FRONT && facing != Direction.WEST || purpose == Purpose.REAR && facing != Direction.EAST
                    || purpose == Purpose.SIDE && facing.getAxis() != Direction.Axis.Z
                    || purpose == Purpose.ROOF && facing != Direction.UP) {
                throw new IllegalArgumentException("端口方向不符 " + name);
            }
        }

        Marker shift(BlockPos delta) {
            return new Marker(name, purpose, pos.offset(delta), facing, width, height, clearance);
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("Name", name);
            tag.putString("Purpose", purpose.name());
            tag.putLong("Pos", pos.asLong());
            tag.putString("Facing", facing.name());
            tag.putInt("Width", width);
            tag.putInt("Height", height);
            tag.putInt("Clearance", clearance);
            return tag;
        }

        static Marker load(CompoundTag tag) {
            return new Marker(tag.getString("Name"), Purpose.valueOf(tag.getString("Purpose")),
                    BlockPos.of(tag.getLong("Pos")), Direction.valueOf(tag.getString("Facing")),
                    tag.getInt("Width"), tag.getInt("Height"), tag.getInt("Clearance"));
        }
    }

    public enum Layer { TRACK, LEFT, RIGHT, FAR_LEFT, FAR_RIGHT, SLICE }

    /** y and z are measured from the selection minimum. Station stopLine is a local X at the train head. */
    public record Scenery(Layer layer, int baseY, int centerZ, String entry, String exit,
                          int stopLine, @Nullable Direction side) {
        public Scenery {
            id(entry);
            id(exit);
            if (side != null && (side.getAxis() != Direction.Axis.Z || layer != Layer.SLICE)) {
                throw new IllegalArgumentException("停靠点必须为完整切片，开门侧为 north 或 south");
            }
        }

        public boolean station() { return side != null; }

        Scenery shift(BlockPos delta) {
            return new Scenery(layer, baseY + delta.getY(), centerZ + delta.getZ(), entry, exit,
                    station() ? stopLine + delta.getX() : 0, side);
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("Layer", layer.name());
            tag.putInt("Base", baseY);
            tag.putInt("Center", centerZ);
            tag.putString("Entry", entry);
            tag.putString("Exit", exit);
            tag.putInt("Line", stopLine);
            if (side != null) tag.putString("Side", side.name());
            return tag;
        }

        public static Scenery load(CompoundTag tag) {
            return new Scenery(Layer.valueOf(tag.getString("Layer")), tag.getInt("Base"), tag.getInt("Center"),
                    tag.getString("Entry"), tag.getString("Exit"), tag.getInt("Line"),
                    tag.contains("Side") ? Direction.valueOf(tag.getString("Side")) : null);
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.putInt("Revision", revision);
        tag.put("Box", box.save());
        if (anchor != null) tag.putLong("Anchor", anchor.asLong());
        tag.put("Spawns", TrainTags.write(spawns, Spawn::save));
        tag.put("Markers", TrainTags.write(markers, Marker::save));
        if (scenery != null) tag.put("Scenery", scenery.save());
        return tag;
    }

    public static TrainTemplate load(CompoundTag tag) {
        return new TrainTemplate(tag.getString("Name"), tag.getInt("Revision"), TrainBox.load(tag.getCompound("Box")),
                tag.contains("Anchor") ? BlockPos.of(tag.getLong("Anchor")) : null,
                TrainTags.read(tag, "Spawns", Spawn::load), TrainTags.read(tag, "Markers", Marker::load),
                tag.contains("Scenery") ? Scenery.load(tag.getCompound("Scenery")) : null);
    }
}
