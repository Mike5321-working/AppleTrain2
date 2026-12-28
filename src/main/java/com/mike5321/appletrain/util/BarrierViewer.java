package com.mike5321.appletrain.util;

import java.util.function.Supplier;

/**
 * Optional reflective integration with VisibleBarriers when present.
 */
public final class BarrierViewer {
    public static Supplier<Boolean> isVisible = null;

    private BarrierViewer() {
    }

    public static boolean isBarrierVisible() {
        if (isVisible == null) {
            try {
                Class<?> clazz = Class.forName("xyz.amymialee.visiblebarriers.VisibleBarriers");
                isVisible = () -> {
                    try {
                        return clazz.getField("toggleVisible").getBoolean(null);
                    } catch (Exception e) {
                        return false;
                    }
                };
            } catch (Exception ignored) {
                isVisible = () -> false;
            }
        }
        return isVisible.get();
    }
}
