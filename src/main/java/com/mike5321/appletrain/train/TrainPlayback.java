package com.mike5321.appletrain.train;

import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Presentation clock shared by wheels, windows and the HUD. Server odometer samples bound
 * the interpolation. A client time correction can neither rewind the train nor predict past a stop.
 * This state belongs to the receiving level and is never saved.
 */
public final class TrainPlayback {
    static final int INTERVAL = 2;
    private @Nullable UUID run;
    private long tick, received, from, to;
    private int duration;
    private double shown;
    private boolean moving;

    public void sync(@Nullable TrainView view, long now) {
        if (view == null) {
            run = null;
            shown = 0;
            return;
        }
        if (!view.run().equals(run)) {
            run = view.run();
            tick = view.tick();
            from = to = view.units();
            shown = to;
            duration = 0;
        } else if (view.tick() < tick || view.units() < to) {
            return;
        } else {
            advance(view.tick(), view.units(), now);
        }
        moving = view.speed() > 0;
        if (!moving) {
            // Authoritative manual stops and the handoff to a physical platform are immediate.
            shown = to;
            duration = 0;
        }
    }

    public void sample(UUID id, long serverTick, long units, long now) {
        if (id.equals(run) && moving && serverTick > tick && units >= to) advance(serverTick, units, now);
    }

    private void advance(long serverTick, long units, long now) {
        if (units > to) {
            long gap = serverTick - tick;
            // Re-entering the viewing range can skip many samples. Never replay the missed trip.
            duration = gap > INTERVAL ? 0 : (int) gap;
            received = now;
            from = to;
            to = units;
        }
        tick = serverTick;
    }

    public double distance(long now, float partialTick) {
        if (run == null) return 0;
        double alpha = duration == 0 ? 1 : Math.clamp(((now - received) + (double) partialTick) / duration, 0, 1);
        shown = Math.max(shown, from + (to - from) * alpha);
        return shown / 72.0;
    }
}
