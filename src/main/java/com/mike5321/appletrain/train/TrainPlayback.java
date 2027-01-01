package com.mike5321.appletrain.train;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.UUID;

/** One client presentation clock for wheels, windows and the HUD. Distances stay server-confirmed. */
public final class TrainPlayback {
    static final int INTERVAL = 2;
    // Keep one spare interval beyond the normal time between odometer packets.
    static final int DELAY = 2 * INTERVAL;
    private static final int MAX_BACKLOG = 3 * DELAY;
    private record Span(long start, long end, long from, long to) {
        double at(double time) {
            double alpha = Math.clamp((time - start) / (end - start), 0, 1);
            return from + (to - from) * alpha;
        }
    }

    private final ArrayDeque<Span> spans = new ArrayDeque<>();
    private @Nullable UUID run;
    private long tick, units, received;
    private double playhead, rate, shown;
    private boolean moving;

    public void sync(@Nullable TrainView view, long now) {
        if (view == null) {
            run = null;
            moving = false;
            reset(0, 0, now);
            return;
        }
        boolean sameRun = view.run().equals(run);
        if (sameRun && (view.tick() < tick || view.units() < units)) return;
        boolean running = view.speed() > 0;
        if (!sameRun || !moving || !running) {
            // Stops, physical platform handoffs and restarts must discard any queued motion.
            reset(view.tick(), view.units(), now);
        } else if (view.tick() > tick) {
            advance(view.tick(), view.units(), now);
        }
        run = view.run();
        moving = running;
    }

    public void sample(UUID id, long serverTick, long nextUnits, long now) {
        if (id.equals(run) && moving && serverTick > tick && nextUnits >= units) {
            advance(serverTick, nextUnits, now);
        }
    }

    private void reset(long serverTick, long nextUnits, long now) {
        spans.clear();
        tick = serverTick;
        units = nextUnits;
        shown = units;
        received = now;
        playhead = tick;
        rate = 1;
    }

    private void advance(long serverTick, long nextUnits, long now) {
        if (serverTick - tick > INTERVAL) {
            // Re-entering range after missing samples must not replay the missed trip.
            reset(serverTick, nextUnits, now);
            return;
        }

        // Continue the same timeline across packet arrivals. A one-tick shift in the
        // receipt time is normal when packets land on opposite sides of a tick boundary.
        double target = serverTick - DELAY;
        double current = playhead + (now - received) * rate;
        if (spans.isEmpty() || current > tick || serverTick - current > MAX_BACKLOG) {
            // Prime at departure, after starvation, or after a large batch of catch-up ticks.
            playhead = target;
            rate = 1;
        } else {
            playhead = current;
            double error = target - current;
            double drift = error - Math.clamp(error, -1, 1);
            rate = 1 + Math.clamp(drift * 0.05, -0.1, 0.1);
        }
        received = now;
        while (!spans.isEmpty() && spans.getFirst().end() <= playhead) spans.removeFirst();
        spans.addLast(new Span(tick, serverTick, units, nextUnits));
        tick = serverTick;
        units = nextUnits;
    }

    public double distance(long now, float partialTick) {
        if (!spans.isEmpty()) {
            double time = playhead + ((now - received) + (double) partialTick) * rate;
            while (spans.size() > 1 && spans.getFirst().end() <= time) spans.removeFirst();
            shown = Math.max(shown, spans.getFirst().at(time));
        }
        return shown / 72.0;
    }
}
