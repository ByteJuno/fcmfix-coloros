package com.kooritea.fcmfix.xposed;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static com.kooritea.fcmfix.util.ConfigSnapshot.SCAN_FAILED;
import static com.kooritea.fcmfix.util.ConfigSnapshot.SCAN_IDLE;
import static com.kooritea.fcmfix.util.ConfigSnapshot.SCAN_READY;
import static com.kooritea.fcmfix.util.ConfigSnapshot.SCAN_RUNNING;

/** One full scan at a time. Keep the last good set available throughout a refresh and its retries. */
final class FcmAppScan {
    private static final int[] RETRY_SECONDS = {2, 8, 30};

    static final class Snapshot {
        final int state;
        final Set<String> packages;
        final int count; // -1 before the first successful scan, 0 for a successful empty scan.

        private Snapshot(int state, Set<String> result) {
            this.state = state;
            packages = result == null ? Collections.emptySet() : Collections.unmodifiableSet(result);
            count = result == null ? -1 : result.size();
        }

        private Snapshot withState(int state) {
            return new Snapshot(state, count < 0 ? null : packages);
        }
    }

    private volatile Snapshot latest = new Snapshot(SCAN_IDLE, null);
    private int retries;

    Snapshot snapshot() {
        return latest;
    }

    synchronized boolean begin(boolean manual) {
        if (latest.state == SCAN_RUNNING || (!manual && latest.state == SCAN_READY)) return false;
        retries = 0;
        latest = latest.withState(SCAN_RUNNING);
        return true;
    }

    /** Returns the next delay, or zero when the retry budget has been exhausted. */
    synchronized int failed() {
        if (retries < RETRY_SECONDS.length) return RETRY_SECONDS[retries++];
        latest = latest.withState(SCAN_FAILED);
        return 0;
    }

    synchronized void complete(Set<String> found) {
        latest = new Snapshot(SCAN_READY, new HashSet<>(found));
    }

    /** Incremental changes and full queries run on the same worker, including between retries. */
    synchronized boolean update(String packageName, boolean fcm) {
        if (latest.count < 0 || latest.packages.contains(packageName) == fcm) return false;
        Set<String> updated = new HashSet<>(latest.packages);
        if (fcm) updated.add(packageName);
        else updated.remove(packageName);
        latest = new Snapshot(latest.state, updated);
        return true;
    }
}
