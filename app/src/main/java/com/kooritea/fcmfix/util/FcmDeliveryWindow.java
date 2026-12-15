package com.kooritea.fcmfix.util;

import java.util.concurrent.ConcurrentHashMap;

public final class FcmDeliveryWindow {
    public static final long INITIAL_MS = 20_000L;
    public static final long EXTEND_MS = 20_000L;
    public static final long MAX_MS = 45_000L;

    private static final class Entry {
        final long deadline;
        final long maxDeadline;

        Entry(long deadline, long maxDeadline) {
            this.deadline = deadline;
            this.maxDeadline = maxDeadline;
        }
    }

    private final ConcurrentHashMap<Integer, Entry> windows = new ConcurrentHashMap<>();

    public void begin(int uid, long now) {
        if (uid < 0) return;
        long deadline = now + INITIAL_MS;
        long maxDeadline = now + MAX_MS;
        windows.compute(uid, (key, existing) -> {
            if (existing == null || now >= existing.deadline) {
                return new Entry(deadline, maxDeadline);
            }
            return new Entry(Math.max(existing.deadline, deadline),
                    Math.max(existing.maxDeadline, maxDeadline));
        });
    }

    /**
     * Extends an active window when a cold-started app binds/starts its own messaging service
     * during FCM handling (e.g. spawning :push and reconnecting), capped at MAX_MS from begin().
     * Returns true when the deadline was actually pushed forward.
     */
    public boolean extendIfActive(int uid, long now) {
        if (uid < 0) return false;
        boolean[] extended = new boolean[1];
        windows.computeIfPresent(uid, (key, existing) -> {
            if (now >= existing.deadline) return null;
            long target = Math.min(now + EXTEND_MS, existing.maxDeadline);
            if (target <= existing.deadline) return existing;
            extended[0] = true;
            return new Entry(target, existing.maxDeadline);
        });
        return extended[0];
    }

    public boolean contains(int uid, long now) {
        // Expiry and renewal for one UID are serialized; never delete a renewed window.
        return windows.computeIfPresent(uid, (key, existing) -> now < existing.deadline ? existing : null) != null;
    }
}
