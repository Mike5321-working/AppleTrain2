package com.mike5321.appletrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

/** An inclusive integer selection. All car-local coordinates are relative to min, never to the axle. */
public record TrainBox(BlockPos min, BlockPos max) {
    public TrainBox {
        BlockPos a = min;
        BlockPos b = max;
        min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
    }

    public int length() { return max.getX() - min.getX() + 1; }
    public int height() { return max.getY() - min.getY() + 1; }
    public int width() { return max.getZ() - min.getZ() + 1; }
    public long volume() { return (long) length() * height() * width(); }

    public boolean contains(BlockPos p) {
        return min.getX() <= p.getX() && p.getX() <= max.getX()
                && min.getY() <= p.getY() && p.getY() <= max.getY()
                && min.getZ() <= p.getZ() && p.getZ() <= max.getZ();
    }

    public BlockPos local(BlockPos p) { return p.subtract(min); }
    public BlockPos world(BlockPos local) { return min.offset(local); }
    public AABB bounds() { return AABB.encapsulatingFullBlocks(min, max); }
    public BoundingBox blocks() { return BoundingBox.fromCorners(min, max); }
    public Iterable<BlockPos> positions() { return BlockPos.betweenClosed(min, max); }

    public TrainBox at(BlockPos origin, int baseline, int center) {
        BlockPos start = origin.offset(0, -baseline, -center);
        return new TrainBox(start, start.offset(length() - 1, height() - 1, width() - 1));
    }

    public void checkWorld(Level level, String name) {
        if (!level.isInWorldBounds(min) || !level.isInWorldBounds(max)
                || !level.getWorldBorder().isWithinBounds(min) || !level.getWorldBorder().isWithinBounds(max)) {
            throw new IllegalArgumentException(name + " 超出世界边界或高度 " + this);
        }
    }

    public void checkSize() {
        if (length() > 256 || height() > 96 || width() > 256 || volume() > 262144) {
            throw new IllegalArgumentException("选区上限为 256×96×256 且体积不超过 262144，当前 " + dimensions());
        }
    }

    public String dimensions() {
        return length() + "×" + height() + "×" + width() + " (" + volume() + ")";
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Min", min.asLong());
        tag.putLong("Max", max.asLong());
        return tag;
    }

    public static TrainBox load(CompoundTag tag) {
        return new TrainBox(BlockPos.of(tag.getLong("Min")), BlockPos.of(tag.getLong("Max")));
    }

    @Override public String toString() {
        return "[" + min.toShortString() + " → " + max.toShortString() + "]";
    }
}
