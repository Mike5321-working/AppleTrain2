package com.mike5321.appletrain.game;

/** Gameplay units per half-second sample, not degrees Celsius. */
public final class ColdExposure {
    public static final int SAMPLE_TICKS = 10;
    public static final int BREATH = 20;
    public static final int FROST = 40;
    public static final int SHIVER = 60;
    public static final int SEVERE = 80;
    public static final int MAX = 100;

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
