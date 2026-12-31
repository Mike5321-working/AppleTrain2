package com.mike5321.appletrain.client.screen;

/** Damped motion for the reversible push from the title to the locomotive. */
final class TitleCamera {
    // Peak speed at 240 ms. The last tenth of the distance takes about half a second.
    private static final double RATE = 12.5;
    private double first, second, third, position;

    float advance(boolean towardTrain, double seconds, boolean animate) {
        double target = towardTrain ? 1 : 0;
        if (!animate || (Math.abs(target - position) < .00005 && Math.abs(target - first) < .00005)) {
            first = second = third = position = target;
        } else {
            // Exact step for four cascaded exponential eases. From rest the curve is
            // 1 - exp(-t) * (1 + t + t²/2 + t³/6). Retain momentum on mid-shot reversals.
            double t = seconds * RATE;
            double decay = Math.exp(-t);
            double a = first - target, b = second - target, c = third - target;
            position = target + decay * (position - target + t * (c + t / 2 * (b + t / 3 * a)));
            third = target + decay * (c + t * (b + t / 2 * a));
            second = target + decay * (b + t * a);
            first = target + decay * a;
        }
        return (float) position;
    }
}
