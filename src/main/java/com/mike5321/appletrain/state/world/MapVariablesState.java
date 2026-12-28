package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces Wathe's MapVariablesWorldComponent.
 * Stores map spawn positions, ready/play areas, reset template bounds, and one-time legacy CCA import marker.
 */
public class MapVariablesState implements INBTSerializable<CompoundTag> {
    private final Level level;

    private PosWithOrientation spawnPos = new PosWithOrientation(-872.5, 0.0, -323.0, 90f, 0f);
    private PosWithOrientation spectatorSpawnPos = new PosWithOrientation(-68.0, 133.0, -535.5, -90f, 15f);

    private AABB readyArea = new AABB(-1017, -1, -363.75, -813, 3, -357.25);
    private Vec3i playAreaOffset = new Vec3i(963, 121, -175);
    private AABB playArea = new AABB(-140, 118, -535.5 - 15, 230, 200, -535.5 + 15);

    private AABB resetTemplateArea = new AABB(-57, 64, -531, 177, 74, -541);
    private Vec3i resetPasteOffset = new Vec3i(0, 55, 0);

    private boolean legacyCcaImported = false;

    public MapVariablesState(Level level) {
        this.level = level;
    }

    public void sync() {
        StateSyncManager.syncWorldState(this.level, WorldStateKind.MAP_VARIABLES);
    }

    public PosWithOrientation getSpawnPos() {
        return this.spawnPos;
    }

    public void setSpawnPos(PosWithOrientation spawnPos) {
        this.spawnPos = spawnPos;
        this.sync();
    }

    public PosWithOrientation getSpectatorSpawnPos() {
        return this.spectatorSpawnPos;
    }

    public void setSpectatorSpawnPos(PosWithOrientation spectatorSpawnPos) {
        this.spectatorSpawnPos = spectatorSpawnPos;
        this.sync();
    }

    public AABB getReadyArea() {
        return this.readyArea;
    }

    public void setReadyArea(AABB readyArea) {
        this.readyArea = readyArea;
        this.sync();
    }

    public Vec3i getPlayAreaOffset() {
        return this.playAreaOffset;
    }

    public void setPlayAreaOffset(Vec3i playAreaOffset) {
        this.playAreaOffset = playAreaOffset;
        this.sync();
    }

    public AABB getPlayArea() {
        return this.playArea;
    }

    public void setPlayArea(AABB playArea) {
        this.playArea = playArea;
        this.sync();
    }

    public AABB getResetTemplateArea() {
        return this.resetTemplateArea;
    }

    public void setResetTemplateArea(AABB resetTemplateArea) {
        this.resetTemplateArea = resetTemplateArea;
        this.sync();
    }

    public Vec3i getResetPasteOffset() {
        return this.resetPasteOffset;
    }

    public void setResetPasteOffset(Vec3i resetPasteOffset) {
        this.resetPasteOffset = resetPasteOffset;
        this.sync();
    }

    public boolean isLegacyCcaImported() {
        return this.legacyCcaImported;
    }

    public void setLegacyCcaImported(boolean legacyCcaImported) {
        this.legacyCcaImported = legacyCcaImported;
    }

    /**
     * Reads all map coordinate fields from a Wathe/AppleTrain NBT tag without resetting legacyCcaImported.
     */
    public void readCoordinatesFromNbt(@NotNull CompoundTag tag) {
        if (tag.contains("spawnPosX")) {
            this.spawnPos = getPosWithOrientationFromNbt(tag, "spawnPos");
        }
        if (tag.contains("spectatorSpawnPosX")) {
            this.spectatorSpawnPos = getPosWithOrientationFromNbt(tag, "spectatorSpawnPos");
        }
        if (tag.contains("readyAreaMinX")) {
            this.readyArea = getBoxFromNbt(tag, "readyArea");
        }
        if (tag.contains("playAreaOffsetX")) {
            this.playAreaOffset = getVec3iFromNbt(tag, "playAreaOffset");
        }
        if (tag.contains("playAreaMinX")) {
            this.playArea = getBoxFromNbt(tag, "playArea");
        }
        if (tag.contains("resetTemplateAreaMinX")) {
            this.resetTemplateArea = getBoxFromNbt(tag, "resetTemplateArea");
        }
        if (tag.contains("resetPasteOffsetX")) {
            this.resetPasteOffset = getVec3iFromNbt(tag, "resetPasteOffset");
        }
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        writePosWithOrientationToNbt(tag, this.spawnPos, "spawnPos");
        writePosWithOrientationToNbt(tag, this.spectatorSpawnPos, "spectatorSpawnPos");
        writeBoxToNbt(tag, this.readyArea, "readyArea");
        writeVec3iToNbt(tag, this.playAreaOffset, "playAreaOffset");
        writeBoxToNbt(tag, this.playArea, "playArea");
        writeBoxToNbt(tag, this.resetTemplateArea, "resetTemplateArea");
        writeVec3iToNbt(tag, this.resetPasteOffset, "resetPasteOffset");
        tag.putBoolean("legacyCcaImported", this.legacyCcaImported);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.readCoordinatesFromNbt(tag);
        if (tag.contains("legacyCcaImported")) {
            this.legacyCcaImported = tag.getBoolean("legacyCcaImported");
        }
    }

    public static class PosWithOrientation {
        public final Vec3 pos;
        public final float yaw;
        public final float pitch;

        public PosWithOrientation(Vec3 pos, float yaw, float pitch) {
            this.pos = pos;
            this.yaw = yaw;
            this.pitch = pitch;
        }

        public PosWithOrientation(double x, double y, double z, float yaw, float pitch) {
            this(new Vec3(x, y, z), yaw, pitch);
        }

        @Override
        public String toString() {
            return String.format("(%.2f, %.2f, %.2f) [yaw=%.1f, pitch=%.1f]",
                    this.pos.x, this.pos.y, this.pos.z, this.yaw, this.pitch);
        }
    }

    public static Vec3 getVec3FromNbt(CompoundTag tag, String name) {
        return new Vec3(tag.getDouble(name + "X"), tag.getDouble(name + "Y"), tag.getDouble(name + "Z"));
    }

    public static void writeVec3ToNbt(CompoundTag tag, Vec3 vec3, String name) {
        tag.putDouble(name + "X", vec3.x);
        tag.putDouble(name + "Y", vec3.y);
        tag.putDouble(name + "Z", vec3.z);
    }

    public static Vec3i getVec3iFromNbt(CompoundTag tag, String name) {
        return new Vec3i(tag.getInt(name + "X"), tag.getInt(name + "Y"), tag.getInt(name + "Z"));
    }

    public static void writeVec3iToNbt(CompoundTag tag, Vec3i vec3i, String name) {
        tag.putInt(name + "X", vec3i.getX());
        tag.putInt(name + "Y", vec3i.getY());
        tag.putInt(name + "Z", vec3i.getZ());
    }

    public static PosWithOrientation getPosWithOrientationFromNbt(CompoundTag tag, String name) {
        return new PosWithOrientation(
                tag.getDouble(name + "X"),
                tag.getDouble(name + "Y"),
                tag.getDouble(name + "Z"),
                tag.getFloat(name + "Yaw"),
                tag.getFloat(name + "Pitch")
        );
    }

    public static void writePosWithOrientationToNbt(CompoundTag tag, PosWithOrientation pos, String name) {
        tag.putDouble(name + "X", pos.pos.x);
        tag.putDouble(name + "Y", pos.pos.y);
        tag.putDouble(name + "Z", pos.pos.z);
        tag.putFloat(name + "Yaw", pos.yaw);
        tag.putFloat(name + "Pitch", pos.pitch);
    }

    public static AABB getBoxFromNbt(CompoundTag tag, String name) {
        return new AABB(
                tag.getDouble(name + "MinX"),
                tag.getDouble(name + "MinY"),
                tag.getDouble(name + "MinZ"),
                tag.getDouble(name + "MaxX"),
                tag.getDouble(name + "MaxY"),
                tag.getDouble(name + "MaxZ")
        );
    }

    public static void writeBoxToNbt(CompoundTag tag, AABB box, String name) {
        tag.putDouble(name + "MinX", box.minX);
        tag.putDouble(name + "MinY", box.minY);
        tag.putDouble(name + "MinZ", box.minZ);
        tag.putDouble(name + "MaxX", box.maxX);
        tag.putDouble(name + "MaxY", box.maxY);
        tag.putDouble(name + "MaxZ", box.maxZ);
    }
}
