package com.mike5321.appletrain.util;

import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Simple tick-delayed server task scheduler driven by NeoForge {@link ServerTickEvent.Post}.
 * Automatically clears pending tasks when the server stops to prevent cross-world leaks in singleplayer.
 */
public final class Scheduler {
    private static final CopyOnWriteArrayList<ScheduledTask> TASKS = new CopyOnWriteArrayList<>();
    private static boolean initialized = false;

    private Scheduler() {
    }

    public static synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        NeoForge.EVENT_BUS.addListener(Scheduler::onServerTickPost);
        NeoForge.EVENT_BUS.addListener(Scheduler::onServerStopped);
    }

    private static void onServerTickPost(ServerTickEvent.Post event) {
        TASKS.removeIf(ScheduledTask::tick);
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        TASKS.clear();
    }

    public static ScheduledTask schedule(Runnable action, int delayTicks) {
        ScheduledTask task = new ScheduledTask(delayTicks, action);
        TASKS.add(task);
        return task;
    }

    public static class ScheduledTask {
        private int ticksLeft;
        private final Runnable action;
        private boolean cancelled = false;

        public ScheduledTask(int delayTicks, Runnable action) {
            this.ticksLeft = delayTicks;
            this.action = action;
        }

        public boolean tick() {
            if (this.cancelled) {
                return true;
            }
            if (--this.ticksLeft <= 0) {
                this.action.run();
                return true;
            }
            return false;
        }

        public void cancel() {
            this.cancelled = true;
        }
    }
}
