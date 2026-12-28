package com.mike5321.appletrain.client.util;

/**
 * Self-contained Penner easing curves replacing Ratatouille's Easing helper.
 * Preserves the exact ease(t, b, c, d) signature used across Wathe renderers and HUD animations.
 */
public enum EasingUtil {
    LINEAR {
        @Override
        public float ease(float t, float b, float c, float d) {
            return c * t / d + b;
        }
    },
    QUAD_IN {
        @Override
        public float ease(float t, float b, float c, float d) {
            t /= d;
            return c * t * t + b;
        }
    },
    QUAD_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            t /= d;
            return -c * t * (t - 2f) + b;
        }
    },
    QUAD_IN_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            t /= d / 2f;
            if (t < 1f) {
                return c / 2f * t * t + b;
            }
            t -= 1f;
            return -c / 2f * (t * (t - 2f) - 1f) + b;
        }
    },
    CUBIC_IN {
        @Override
        public float ease(float t, float b, float c, float d) {
            t /= d;
            return c * t * t * t + b;
        }
    },
    CUBIC_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            t = t / d - 1f;
            return c * (t * t * t + 1f) + b;
        }
    },
    CUBIC_IN_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            t /= d / 2f;
            if (t < 1f) {
                return c / 2f * t * t * t + b;
            }
            t -= 2f;
            return c / 2f * (t * t * t + 2f) + b;
        }
    },
    SINE_IN {
        @Override
        public float ease(float t, float b, float c, float d) {
            return -c * (float) Math.cos((t / d) * (Math.PI / 2.0)) + c + b;
        }
    },
    SINE_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            return c * (float) Math.sin((t / d) * (Math.PI / 2.0)) + b;
        }
    },
    SINE_IN_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            return -c / 2f * ((float) Math.cos(Math.PI * t / d) - 1f) + b;
        }
    },
    CIRC_IN {
        @Override
        public float ease(float t, float b, float c, float d) {
            t /= d;
            return -c * ((float) Math.sqrt(Math.max(0f, 1f - t * t)) - 1f) + b;
        }
    },
    CIRC_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            t = t / d - 1f;
            return c * (float) Math.sqrt(Math.max(0f, 1f - t * t)) + b;
        }
    },
    EXPO_IN {
        @Override
        public float ease(float t, float b, float c, float d) {
            return t == 0f ? b : c * (float) Math.pow(2.0, 10.0 * (t / d - 1.0)) + b;
        }
    },
    EXPO_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            return t == d ? b + c : c * (-(float) Math.pow(2.0, -10.0 * t / d) + 1f) + b;
        }
    },
    BOUNCE_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            t /= d;
            if (t < 1f / 2.75f) {
                return c * (7.5625f * t * t) + b;
            } else if (t < 2f / 2.75f) {
                t -= 1.5f / 2.75f;
                return c * (7.5625f * t * t + 0.75f) + b;
            } else if (t < 2.5f / 2.75f) {
                t -= 2.25f / 2.75f;
                return c * (7.5625f * t * t + 0.9375f) + b;
            } else {
                t -= 2.625f / 2.75f;
                return c * (7.5625f * t * t + 0.984375f) + b;
            }
        }
    },
    BOUNCE_IN {
        @Override
        public float ease(float t, float b, float c, float d) {
            return c - BOUNCE_OUT.ease(d - t, 0f, c, d) + b;
        }
    },
    BOUNCE_IN_OUT {
        @Override
        public float ease(float t, float b, float c, float d) {
            if (t < d / 2f) {
                return BOUNCE_IN.ease(t * 2f, 0f, c, d) * 0.5f + b;
            }
            return BOUNCE_OUT.ease(t * 2f - d, 0f, c, d) * 0.5f + c * 0.5f + b;
        }
    };

    /**
     * Evaluates the easing curve.
     *
     * @param t current time
     * @param b beginning value
     * @param c change in value
     * @param d duration
     */
    public abstract float ease(float t, float b, float c, float d);

    /**
     * Convenience normalized easing over [0, 1].
     */
    public float ease(float progress) {
        return ease(progress, 0f, 1f, 1f);
    }
}
