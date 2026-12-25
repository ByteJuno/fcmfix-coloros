package com.kooritea.fcmfix.util;

/**
 * Coalesces delayed night-network GCM_RECONNECT requests and cancels them when the
 * system immediately re-disables the deep-sleep network whitelist (e.g. during an
 * mcs pid restart), avoiding a reconnect kick while the device is back in DEEP_SLEEP.
 */
public final class NightReconnectScheduler {
    public interface Timer {
        void schedule(Runnable task, long delayMs);
        void cancel(Runnable task);
    }

    private final Timer timer;
    private final long delayMs;
    private final Runnable action;
    private long generation;
    private Runnable pending;

    public NightReconnectScheduler(Timer timer, long delayMs, Runnable action) {
        this.timer = timer;
        this.delayMs = delayMs;
        this.action = action;
    }

    public synchronized void onRestored() {
        cancelLocked();
        final long token = generation;
        Runnable task = () -> fire(token);
        pending = task;
        timer.schedule(task, delayMs);
    }

    public synchronized boolean onDisabled() {
        return cancelLocked();
    }

    private boolean cancelLocked() {
        generation++;
        Runnable old = pending;
        pending = null;
        if (old == null) return false;
        timer.cancel(old);
        return true;
    }

    private void fire(long token) {
        synchronized (this) {
            if (generation != token || pending == null) return;
            pending = null;
        }
        action.run();
    }
}
