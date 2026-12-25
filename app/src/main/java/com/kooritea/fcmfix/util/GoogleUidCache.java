package com.kooritea.fcmfix.util;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Thread-safe cache for Google core network appIds (UID % 100_000).
 * Keeps complete lookups cached until invalidation (or completeTtlMs) and retries partial
 * lookups after partialTtlMs so newly installed optional packages are picked up promptly.
 */
public final class GoogleUidCache {
    public static final String GMS_PACKAGE = "com.google.android.gms";
    public static final List<String> PACKAGES = Collections.unmodifiableList(Arrays.asList(
            GMS_PACKAGE,
            "com.google.android.gsf",
            "com.android.vending",
            "com.google.android.configupdater"
    ));
    public static final long DEFAULT_PARTIAL_TTL_MS = 60_000L;
    private static final int USER_RANGE = 100_000;
    private static final int MIN_APP_ID = 10_000;

    public interface UidLookup {
        /** Returns the package UID, or a negative value when absent. */
        int getPackageUid(String packageName);
    }

    private static final class Snapshot {
        final int[] appIds;
        final boolean complete;
        final long refreshedAtElapsed;

        Snapshot(int[] appIds, boolean complete, long refreshedAtElapsed) {
            this.appIds = appIds;
            this.complete = complete;
            this.refreshedAtElapsed = refreshedAtElapsed;
        }
    }

    private final long completeTtlMs;
    private final long partialTtlMs;
    private volatile Snapshot snapshot;

    public GoogleUidCache() {
        this(Long.MAX_VALUE, DEFAULT_PARTIAL_TTL_MS);
    }

    public GoogleUidCache(long completeTtlMs, long partialTtlMs) {
        this.completeTtlMs = completeTtlMs;
        this.partialTtlMs = partialTtlMs;
    }

    public boolean isGoogleNetworkUid(int uid, UidLookup lookup, long nowElapsed) {
        if (uid < MIN_APP_ID) return false;
        int appId = uid % USER_RANGE;
        if (appId < MIN_APP_ID) return false;
        int[] appIds = resolveAppIds(lookup, nowElapsed);
        for (int candidate : appIds) {
            if (candidate == appId) return true;
        }
        return false;
    }

    public void onPackageChanged(String packageName) {
        if (packageName == null || PACKAGES.contains(packageName)) {
            invalidate();
        }
    }

    public void invalidate() {
        snapshot = null;
    }

    private int[] resolveAppIds(UidLookup lookup, long nowElapsed) {
        Snapshot current = snapshot;
        if (current != null && !isExpired(current, nowElapsed)) {
            return current.appIds;
        }
        synchronized (this) {
            current = snapshot;
            if (current != null && !isExpired(current, nowElapsed)) {
                return current.appIds;
            }
            if (lookup == null) {
                return current == null ? new int[0] : current.appIds;
            }
            int[] buffer = new int[PACKAGES.size()];
            int count = 0;
            boolean gmsResolved = false;
            for (String packageName : PACKAGES) {
                int uid = lookup.getPackageUid(packageName);
                if (uid < MIN_APP_ID) continue;
                int appId = uid % USER_RANGE;
                if (appId < MIN_APP_ID) continue;
                buffer[count++] = appId;
                if (GMS_PACKAGE.equals(packageName)) {
                    gmsResolved = true;
                }
            }
            int[] resolved = count == buffer.length ? buffer : Arrays.copyOf(buffer, count);
            if (gmsResolved) {
                snapshot = new Snapshot(resolved, count == PACKAGES.size(), nowElapsed);
            }
            return resolved;
        }
    }

    private boolean isExpired(Snapshot current, long nowElapsed) {
        long ttl = current.complete ? completeTtlMs : partialTtlMs;
        if (ttl == Long.MAX_VALUE) return false;
        return nowElapsed - current.refreshedAtElapsed >= ttl;
    }
}
