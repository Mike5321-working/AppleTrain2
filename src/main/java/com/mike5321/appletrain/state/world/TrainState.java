package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.game.mapeffect.HarpyExpressTrainMapEffect;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.sync.StateSyncManager;
import com.mike5321.appletrain.state.sync.WorldStateKind;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.NotNull;

/**
 * Replaces Wathe's TrainWorldComponent.
 * Tracks train speed, scenery scroll clock, snow/fog/hud flags, and locked time of day.
 */
public class TrainState implements INBTSerializable<CompoundTag> {
    private final Level level;
    private int speed = 0; // km/h
    private int time = 0;
    private boolean snow = false;
    private boolean fog = false;
    private boolean hud = false;
    private TimeOfDay timeOfDay = TimeOfDay.DAY;

    public TrainState(Level level) {
        this.level = level;
    }

    public void sync() {
        StateSyncManager.syncWorldState(this.level, WorldStateKind.TRAIN);
    }

    public int getSpeed() {
        return this.speed;
    }

    public void setSpeed(int speed) {
        this.speed = Math.max(0, speed);
        this.sync();
    }

    public float getTime() {
        return this.time;
    }

    public void setTime(int time) {
        this.time = time;
        this.sync();
    }

    public boolean isSnowing() {
        return this.level.getData(ModAttachments.GAME_STATE).getMapEffect() instanceof HarpyExpressTrainMapEffect && this.snow;
    }

    public boolean getSnowFlag() {
        return this.snow;
    }

    public void setSnow(boolean snow) {
        this.snow = snow;
        this.sync();
    }

    public boolean isFoggy() {
        return this.fog;
    }

    public void setFog(boolean fog) {
        this.fog = fog;
        this.sync();
    }

    public boolean hasHud() {
        return this.hud;
    }

    public void setHud(boolean hud) {
        this.hud = hud;
        this.sync();
    }

    public TimeOfDay getTimeOfDay() {
        return this.timeOfDay;
    }

    public void setTimeOfDay(TimeOfDay timeOfDay) {
        this.timeOfDay = timeOfDay != null ? timeOfDay : TimeOfDay.DAY;
        this.sync();
    }

    private void tickTime() {
        if (this.speed > 0) {
            this.time++;
        } else {
            this.time = 0;
        }
    }

    public void clientTick() {
        this.tickTime();
    }

    public void serverTick() {
        this.tickTime();
        if (this.level instanceof ServerLevel serverLevel
                && serverLevel.getData(ModAttachments.GAME_STATE).getMapEffect() instanceof HarpyExpressTrainMapEffect) {
            serverLevel.setDayTime(this.timeOfDay.getDayTime());
        }
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Speed", this.speed);
        tag.putInt("Time", this.time);
        tag.putBoolean("Snow", this.snow);
        tag.putBoolean("Fog", this.fog);
        tag.putBoolean("Hud", this.hud);
        tag.putString("TimeOfDay", this.timeOfDay.name());
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        if (tag.contains("Speed")) {
            this.speed = tag.getInt("Speed");
        }
        if (tag.contains("Time")) {
            this.time = tag.getInt("Time");
        }
        if (tag.contains("Snow")) {
            this.snow = tag.getBoolean("Snow");
        }
        if (tag.contains("Fog")) {
            this.fog = tag.getBoolean("Fog");
        }
        if (tag.contains("Hud")) {
            this.hud = tag.getBoolean("Hud");
        }
        if (tag.contains("TimeOfDay", Tag.TAG_STRING)) {
            try {
                this.timeOfDay = TimeOfDay.valueOf(tag.getString("TimeOfDay"));
            } catch (IllegalArgumentException ignored) {
                this.timeOfDay = TimeOfDay.DAY;
            }
        }
    }

    public enum TimeOfDay implements StringRepresentable {
        DAY(6000),
        NIGHT(18000),
        SUNDOWN(12800);

        private final int dayTime;

        TimeOfDay(int dayTime) {
            this.dayTime = dayTime;
        }

        public int getDayTime() {
            return this.dayTime;
        }

        @Override
        public @NotNull String getSerializedName() {
            return this.name();
        }
    }
}
