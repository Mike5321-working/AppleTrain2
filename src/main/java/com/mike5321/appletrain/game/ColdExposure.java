package com.mike5321.appletrain.game;

/** Gameplay units per half-second sample, not degrees Celsius. */
public final class ColdExposure {
    public static final int SAMPLE_TICKS = 10;
    public static final int BREATH = 0;
    public static final int RELIEF = 17;
    public static final int FROST = 40;
    public static final int SHIVER = 60;
    public static final int SEVERE = 80;
    public static final int MAX = 100;
    public static final int DAMAGE_INTERVAL_TICKS = 60;
    public static final float DAMAGE = 2f;
    public static final float RESCUE_HEALTH = 6f;

    private ColdExposure() {
    }

    public static float next(float cold, int heat, boolean exposedToWind) {
        float change;
        if (heat > HeatField.RESIDUAL_HEAT && !exposedToWind) {
            change = -heat / 5f;
        } else if (exposedToWind) {
            change = 1f;
        } else {
            change = 0.5f - heat / 16f;
        }
        return Math.clamp(cold + change, 0f, (float) MAX);
    }

    public static double speedPenalty(float cold) {
        return cold >= SEVERE ? 0.30 : cold >= SHIVER ? 0.10 : 0;
    }
}
