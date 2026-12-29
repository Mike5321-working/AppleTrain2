package com.mike5321.appletrain.train;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/**
 * Authoritative odometer. One unit is 1/72 block, so an integer km/h advances exactly that
 * many units per 20 Hz server tick. The legacy Harpy scroll clock never participates.
 */
public final class Journey {
    public static final int MAX_SPEED = 360;
    public enum Mode { PREVIEW, STANDALONE, GAME }
    public enum Phase { PREPARING, READY, RUNNING, STOPPED, RECYCLING, RECOVERY }

    private long units;
    private int speed;
    private Phase phase = Phase.PREPARING;

    public Phase phase() { return phase; }
    public int speed() { return speed; }
    public double distance() { return units / 72.0; }
    public long units() { return units; }
    public boolean accessible() {
        return phase == Phase.READY || phase == Phase.RUNNING || phase == Phase.STOPPED;
    }

    public void ready() {
        if (phase != Phase.PREPARING) throw new IllegalStateException("列车未在准备中");
        phase = Phase.READY;
    }

    public void setSpeed(int kmh) {
        if (!accessible()) throw new IllegalStateException("列车未就绪 " + phase);
        if (kmh < 0 || kmh > MAX_SPEED) throw new IllegalArgumentException("车速范围为 0–" + MAX_SPEED);
        speed = kmh;
        phase = speed == 0 ? Phase.STOPPED : Phase.RUNNING;
    }

    /** stopAt is in whole blocks, or Long.MAX_VALUE on unbounded track. Returns true once at arrival. */
    public boolean advance(long stopAt) {
        if (speed == 0) return false;
        if (stopAt != Long.MAX_VALUE) {
            long remaining = Math.multiplyExact(stopAt, 72) - units;
            if (remaining < 0) throw new IllegalStateException("停车线位于列车后方");
            // Slow within the final 24 blocks, with a lower bound so that the stop is reached exactly.
            if (remaining < 24 * 72) {
                speed = Math.min(speed, Math.max(12, (int) Math.sqrt(remaining * 12)));
            }
            if (remaining <= speed) {
                units += remaining;
                setSpeed(0);
                return true;
            }
        }
        units = Math.addExact(units, speed);
        return false;
    }

    public void retire(boolean uncertain) {
        speed = 0;
        phase = uncertain ? Phase.RECOVERY : Phase.RECYCLING;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Units", units);
        tag.putInt("Speed", speed);
        tag.putString("Phase", phase.name());
        return tag;
    }

    public static Journey load(CompoundTag tag) {
        Journey result = new Journey();
        result.units = Math.max(0, tag.getLong("Units"));
        result.phase = Phase.valueOf(tag.getString("Phase"));
        result.speed = result.phase == Phase.RUNNING ? Mth.clamp(tag.getInt("Speed"), 0, MAX_SPEED) : 0;
        return result;
    }
}
