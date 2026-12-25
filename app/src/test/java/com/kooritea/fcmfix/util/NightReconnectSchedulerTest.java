package com.kooritea.fcmfix.util;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NightReconnectSchedulerTest {

    private static final class FakeTimer implements NightReconnectScheduler.Timer {
        final List<Runnable> scheduled = new ArrayList<>();
        final List<Runnable> cancelled = new ArrayList<>();
        final List<Long> delays = new ArrayList<>();

        @Override
        public void schedule(Runnable task, long delayMs) {
            scheduled.add(task);
            delays.add(delayMs);
        }

        @Override
        public void cancel(Runnable task) {
            cancelled.add(task);
        }
    }

    @Test
    public void firesAfterDelayOnRestore() {
        FakeTimer timer = new FakeTimer();
        int[] fired = {0};
        NightReconnectScheduler scheduler = new NightReconnectScheduler(timer, 3000L, () -> fired[0]++);

        scheduler.onRestored();

        assertEquals(1, timer.scheduled.size());
        assertEquals(Long.valueOf(3000L), timer.delays.get(0));
        assertEquals(0, fired[0]);

        timer.scheduled.get(0).run();
        assertEquals(1, fired[0]);
    }

    @Test
    public void disableBeforeDelayCancelsPendingReconnect() {
        FakeTimer timer = new FakeTimer();
        int[] fired = {0};
        NightReconnectScheduler scheduler = new NightReconnectScheduler(timer, 3000L, () -> fired[0]++);

        scheduler.onRestored();
        Runnable task = timer.scheduled.get(0);

        assertTrue(scheduler.onDisabled());
        assertEquals(List.of(task), timer.cancelled);

        // Even if the platform delivers the old callback concurrently, it must be ignored.
        task.run();
        assertEquals(0, fired[0]);
    }

    @Test
    public void disableWithoutPendingReturnsFalse() {
        FakeTimer timer = new FakeTimer();
        int[] fired = {0};
        NightReconnectScheduler scheduler = new NightReconnectScheduler(timer, 3000L, () -> fired[0]++);

        assertFalse(scheduler.onDisabled());
        assertTrue(timer.cancelled.isEmpty());

        scheduler.onRestored();
        timer.scheduled.get(0).run();
        assertEquals(1, fired[0]);
        assertFalse(scheduler.onDisabled());
    }

    @Test
    public void repeatedRestoresCollapseIntoSingleReconnect() {
        FakeTimer timer = new FakeTimer();
        int[] fired = {0};
        NightReconnectScheduler scheduler = new NightReconnectScheduler(timer, 3000L, () -> fired[0]++);

        scheduler.onRestored();
        Runnable first = timer.scheduled.get(0);
        scheduler.onRestored();
        Runnable second = timer.scheduled.get(1);

        assertEquals(List.of(first), timer.cancelled);

        first.run();
        assertEquals(0, fired[0]);

        second.run();
        assertEquals(1, fired[0]);
    }

    @Test
    public void restoreAfterCancelledCycleStillFires() {
        FakeTimer timer = new FakeTimer();
        int[] fired = {0};
        NightReconnectScheduler scheduler = new NightReconnectScheduler(timer, 3000L, () -> fired[0]++);

        scheduler.onRestored();
        assertTrue(scheduler.onDisabled());
        scheduler.onRestored();

        assertEquals(2, timer.scheduled.size());
        timer.scheduled.get(0).run();
        assertEquals(0, fired[0]);
        timer.scheduled.get(1).run();
        assertEquals(1, fired[0]);
    }
}
