package com.kooritea.fcmfix.util;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class FcmDeliveryWindow {
    public static final long INITIAL_MS = 20_000L;
    public static final long EXTEND_MS = 20_000L;
    public static final long MAX_MS = 60_000L;

    private static final int PRUNE_THRESHOLD = 32;

    private static final class Entry {
        final String packageName;
        final long deadline;
        final long maxDeadline;

        Entry(String packageName, long deadline, long maxDeadline) {
            this.packageName = packageName;
            this.deadline = deadline;
            this.maxDeadline = maxDeadline;
        }
    }

    private final ConcurrentHashMap<Integer, Entry> windows = new ConcurrentHashMap<>();
    private final AtomicLong activeUntilElapsed = new AtomicLong(Long.MIN_VALUE);

    private static long addSaturating(long base, long delta) {
        return base > Long.MAX_VALUE - delta ? Long.MAX_VALUE : base + delta;
    }

    public void begin(int uid, long now) {
        begin(uid, null, now);
    }

    public void begin(int uid, String packageName, long now) {
        if (uid < 0) return;
        long deadline = addSaturating(now, INITIAL_MS);
        long maxDeadline = addSaturating(now, MAX_MS);
        String normalized = (packageName != null && !packageName.isEmpty()) ? packageName : null;
        Entry updated = windows.compute(uid, (key, existing) -> {
            if (existing == null || now >= existing.deadline) {
                return new Entry(normalized, deadline, maxDeadline);
            }
            long nextDeadline = Math.max(existing.deadline, deadline);
            long nextMax = Math.max(existing.maxDeadline, maxDeadline);
            String nextPkg = (normalized != null && deadline >= existing.deadline)
                    ? normalized : existing.packageName;
            return new Entry(nextPkg, nextDeadline, nextMax);
        });
        if (updated != null) {
            activeUntilElapsed.accumulateAndGet(updated.deadline, Math::max);
        }
        if (windows.size() > PRUNE_THRESHOLD) {
            windows.entrySet().removeIf(item -> now >= item.getValue().deadline);
        }
    }

    /**
     * Extends an active window when a cold-started app binds/starts its own messaging service
     * during FCM handling (e.g. spawning :push and reconnecting), capped at MAX_MS from begin().
     * Returns true when the deadline was actually pushed forward.
     */
    public boolean extendIfActive(int uid, long now) {
        if (uid < 0 || now >= activeUntilElapsed.get()) return false;
        boolean[] extended = new boolean[1];
        long[] newDeadline = new long[1];
        windows.computeIfPresent(uid, (key, existing) -> {
            if (now >= existing.deadline) return null;
            long target = Math.min(addSaturating(now, EXTEND_MS), existing.maxDeadline);
            if (target <= existing.deadline) return existing;
            extended[0] = true;
            newDeadline[0] = target;
            return new Entry(existing.packageName, target, existing.maxDeadline);
        });
        if (extended[0]) {
            activeUntilElapsed.accumulateAndGet(newDeadline[0], Math::max);
        }
        return extended[0];
    }

    public boolean hasActiveWindow(long now) {
        return now < activeUntilElapsed.get();
    }

    public String packageName(int uid, long now) {
        if (uid < 0 || now >= activeUntilElapsed.get()) return null;
        Entry current = windows.computeIfPresent(uid, (key, existing) -> now < existing.deadline ? existing : null);
        return current == null ? null : current.packageName;
    }

    public boolean contains(int uid, long now) {
        if (uid < 0 || now >= activeUntilElapsed.get()) return false;
        // Expiry and renewal for one UID are serialized; never delete a renewed window.
        return windows.computeIfPresent(uid, (key, existing) -> now < existing.deadline ? existing : null) != null;
    }

    public boolean contains(int uid, String target, long now) {
        return target != null && target.equals(packageName(uid, now));
    }

    public void removePackage(String packageName) {
        if (packageName == null || packageName.isEmpty() || windows.isEmpty()) return;
        windows.entrySet().removeIf(item -> packageName.equals(item.getValue().packageName));
    }
}
