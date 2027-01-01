package com.mike5321.appletrain.client.screen;

/** Local suitcase coordinates, in the reference camera of the 640 x 660 lid artwork. */
final class SuitcaseMotion {
    static final int DURATION = 1050;
    static final int CONTACT = 565;
    static final int LEFT_LOCK = 802;
    static final int RIGHT_LOCK = 914;

    // Hinge angle (degrees) at 50 ms intervals through 550 ms, then contact at 565 ms.
    // The small backswing before the lid falls is also visible when played in reverse.
    private static final float[] ANGLES = {131.5f, 134, 136, 134, 130, 123, 112, 96, 79, 58.65f, 35.2f, 8.5f, 0};

    private SuitcaseMotion() {}

    static float hinge(float ms) {
        if (ms <= 0) return ANGLES[0];
        if (ms >= CONTACT) {
            // One short rebound after the rim hits the case.
            float t = Math.clamp((ms - CONTACT) / 155, 0, 1);
            return 3 * smooth(t * 2) * smooth(2 - t * 2);
        }
        if (ms >= 550) return ANGLES[11] * (CONTACT - ms) / (CONTACT - 550);
        int i = (int) (ms / 50);
        float t = ms / 50 - i;
        float a = ANGLES[i], b = ANGLES[i + 1];
        float start = i == 0 ? 0 : (b - ANGLES[i - 1]) / 2;
        float end = i == 10 ? -ANGLES[11] * 50 / (CONTACT - 550) : (ANGLES[i + 2] - a) / 2;
        return a + (b - a) * smooth(t) + t * (1 - t) * ((1 - t) * start - t * end);
    }

    static float smooth(float t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    record Point(float x, float y) {}

    /** Rotate around the rear hinge on the desk, or around the packed case's centre when carried. */
    static final class Projection {
        private final float sin, cos, pivotY, pivotZ;

        Projection(float degrees, boolean carrying) {
            double radians = Math.toRadians(degrees);
            sin = (float) Math.sin(radians);
            cos = (float) Math.cos(radians);
            pivotY = carrying ? 71.5f : 0;
            pivotZ = carrying ? -6 : 0;
        }

        Point project(float x, float y, float z) {
            float depth = pivotY + (y - pivotY) * cos - (z - pivotZ) * sin;
            float height = pivotZ + (y - pivotY) * sin + (z - pivotZ) * cos;
            // Perspective fitted to the desk's four rim corners and the open and closed lid.
            float w = 1 - .000034f * x - .00046f * depth - .00087f * height;
            return new Point((309.27f + 1.9494f * x - .1313f * depth + .0622f * height) / w,
                    (341.28f + .1427f * x + 1.3974f * depth - 1.2012f * height) / w);
        }
    }
}
