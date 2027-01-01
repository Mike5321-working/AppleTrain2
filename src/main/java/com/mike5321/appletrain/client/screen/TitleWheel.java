package com.mike5321.appletrain.client.screen;

/** Damped rolling motion for the wheel indicator sliding between menu stops. */
final class TitleWheel {
    private static final double OMEGA = 14.0;
    private static final double ZETA = 0.78;
    private static final double SIGMA = ZETA * OMEGA;
    private static final double OMEGA_D = OMEGA * Math.sqrt(1 - ZETA * ZETA);
    private double slot;
    private double velocity;
    private boolean placed;

    boolean ready() {
        return placed;
    }

    float slot() {
        return (float) slot;
    }

    float angle() {
        return (float) (slot * 360.0);
    }

    void reset() {
        placed = false;
        velocity = 0;
    }

    void snap(int target) {
        slot = target;
        velocity = 0;
        placed = true;
    }

    void advance(int target, double seconds, boolean animate) {
        if (!placed || !animate) {
            snap(target);
            return;
        }
        double x = slot - target;
        if (Math.abs(x) < .0005 && Math.abs(velocity) < .005) {
            snap(target);
            return;
        }
        if (seconds <= 0) return;
        // Exact analytical step for a slightly underdamped spring: retains momentum on mid-slide
        // reversals and settles into the target stop with a subtle mechanical brake rock.
        double a = x;
        double b = (velocity + SIGMA * x) / OMEGA_D;
        double decay = Math.exp(-SIGMA * seconds);
        double cos = Math.cos(OMEGA_D * seconds);
        double sin = Math.sin(OMEGA_D * seconds);
        slot = target + decay * (a * cos + b * sin);
        velocity = decay * ((b * OMEGA_D - a * SIGMA) * cos - (a * OMEGA_D + b * SIGMA) * sin);
        if (Math.abs(slot - target) < .0005 && Math.abs(velocity) < .005) {
            snap(target);
        }
    }
}
