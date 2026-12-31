package com.mike5321.appletrain.state.world;

import com.mike5321.appletrain.train.Journey;
import com.mike5321.appletrain.train.TrainPlayback;
import com.mike5321.appletrain.train.TrainView;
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
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Replaces Wathe's TrainWorldComponent.
 * Tracks train speed, scenery scroll clock, snow/fog/hud flags, and locked time of day.
 */
public class TrainState implements INBTSerializable<CompoundTag> {
    private final Level level;
    // Transient mirror only. TrainData owns the complete, private run and its recovery record.
    private @Nullable TrainView view;
    private final TrainPlayback playback = new TrainPlayback();

    public void receiveProgress(UUID run, long tick, long units) {
        playback.sample(run, tick, units, level.getGameTime());
    }

    public double displayDistance(float partialTick) {
        return playback.distance(level.getGameTime(), partialTick);
    }

    public @Nullable TrainView view() { return view; }
    public boolean modular() { return view != null; }
    public boolean legacyScrolling() { return view == null && speed > 0; }

    public void publish(@Nullable TrainView view) {
        // Send one coherent transition. A standalone /setVisual override must not survive retirement.
        if (view == null || view.phase() == Journey.Phase.PREPARING) {
            speed = time = 0;
            travelUnits = 0;
            snow = fog = hud = false;
            timeOfDay = TimeOfDay.DAY;
        }
        this.view = view;
        sync();
    }

    public CompoundTag writeSyncTag(HolderLookup.Provider provider) {
        CompoundTag result = serializeNBT(provider);
        if (view != null) result.put("Scene", view.save());
        return result;
    }

    private int speed = 0; // km/h
    private int time = 0;
    private long travelUnits;
    private long landscapeSeed = 82761;

    public long landscapeSeed() {
        if (view == null) return landscapeSeed;
        // Public run identity is stable on rejoin. Never send the private car draw seed.
        return view.run().getMostSignificantBits() ^ view.run().getLeastSignificantBits();
    }

    public void setLandscapeSeed(long seed) {
        this.landscapeSeed = seed;
        this.sync();
    }

    public double landscapeDistance(float partial) {
        return modular() ? displayDistance(partial) : (travelUnits + speed * (double) partial) / 72.0;
    }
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
        return view != null ? view.speed() : this.speed;
    }

    public void setSpeed(int speed) {
        if (modular()) return;
        this.speed = Math.max(0, speed);
        this.sync();
    }

    public float getTime() {
        return this.time;
    }

    public void setTime(int time) {
        if (modular()) return;
        this.time = time;
        travelUnits = (long) speed * time;
        if (time == 0 && !level.isClientSide) landscapeSeed = java.util.concurrent.ThreadLocalRandom.current().nextLong();
        this.sync();
    }

    public boolean hasLocalEffects() {
        return view == null || view.mode() != Journey.Mode.GAME
                || !level.isClientSide || level.getData(ModAttachments.GAME_STATE).isRunning();
    }

    public boolean isSnowing() {
        return this.level.getData(ModAttachments.GAME_STATE).getMapEffect() instanceof HarpyExpressTrainMapEffect && this.snow && hasLocalEffects();
    }

    public boolean getSnowFlag() {
        return this.snow;
    }

    public void setSnow(boolean snow) {
        this.snow = snow;
        this.sync();
    }

    public boolean isFoggy() {
        return this.fog && hasLocalEffects();
    }

    public void setFog(boolean fog) {
        this.fog = fog;
        this.sync();
    }

    public boolean hasHud() {
        return this.hud && hasLocalEffects();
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
        if (modular()) return;
        if (this.speed > 0) {
            this.time++;
            travelUnits += speed;
        } else {
            this.time = 0;
        }
    }

    public void clientTick() {
        this.tickTime();
    }

    public void serverTick() {
        this.tickTime();
        if (!modular() && this.level instanceof ServerLevel serverLevel
                && (serverLevel.getData(ModAttachments.GAME_STATE).isRunning() || legacyScrolling())
                && serverLevel.getData(ModAttachments.GAME_STATE).getMapEffect() instanceof HarpyExpressTrainMapEffect) {
            serverLevel.setDayTime(this.timeOfDay.getDayTime());
        }
    }

    @Override
    public @NotNull CompoundTag serializeNBT(HolderLookup.@NotNull Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Speed", this.speed);
        tag.putInt("Time", this.time);
        tag.putLong("TravelUnits", travelUnits);
        tag.putLong("LandscapeSeed", landscapeSeed);
        tag.putBoolean("Snow", this.snow);
        tag.putBoolean("Fog", this.fog);
        tag.putBoolean("Hud", this.hud);
        tag.putString("TimeOfDay", this.timeOfDay.name());
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.@NotNull Provider provider, @NotNull CompoundTag tag) {
        this.view = tag.contains("Scene") ? TrainView.load(tag.getCompound("Scene")) : null;
        if (level.isClientSide()) playback.sync(view, level.getGameTime());
        if (tag.contains("Speed")) {
            this.speed = tag.getInt("Speed");
        }
        if (tag.contains("Time")) {
            this.time = tag.getInt("Time");
        }
        travelUnits = tag.contains("TravelUnits") ? tag.getLong("TravelUnits") : (long) time * speed;
        if (tag.contains("LandscapeSeed")) landscapeSeed = tag.getLong("LandscapeSeed");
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
