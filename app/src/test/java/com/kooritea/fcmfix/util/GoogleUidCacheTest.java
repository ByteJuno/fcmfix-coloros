package com.kooritea.fcmfix.util;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GoogleUidCacheTest {

    private static Map<String, Integer> fullPackages() {
        Map<String, Integer> map = new HashMap<>();
        map.put("com.google.android.gms", 10123);
        map.put("com.google.android.gsf", 10123);
        map.put("com.android.vending", 10102);
        map.put("com.google.android.configupdater", 10104);
        return map;
    }

    @Test
    public void cachesCompleteLookupAndMatchesSecondaryUsers() {
        GoogleUidCache cache = new GoogleUidCache();
        Map<String, Integer> map = fullPackages();
        AtomicInteger calls = new AtomicInteger();
        GoogleUidCache.UidLookup lookup = pkg -> {
            calls.incrementAndGet();
            return map.getOrDefault(pkg, -1);
        };

        assertTrue(cache.isGoogleNetworkUid(10123, lookup, 1_000L));
        assertTrue(cache.isGoogleNetworkUid(99910123, lookup, 2_000L));
        assertTrue(cache.isGoogleNetworkUid(10102, lookup, 3_000L));
        assertFalse(cache.isGoogleNetworkUid(10250, lookup, 4_000L));
        assertFalse(cache.isGoogleNetworkUid(1000, lookup, 5_000L));
        assertFalse(cache.isGoogleNetworkUid(100001, lookup, 6_000L));
        assertEquals(4, calls.get());
    }

    @Test
    public void refreshesPartialCacheAfterTtl() {
        GoogleUidCache cache = new GoogleUidCache(Long.MAX_VALUE, 60_000L);
        Map<String, Integer> map = new HashMap<>();
        map.put("com.google.android.gms", 10123);
        AtomicInteger calls = new AtomicInteger();
        GoogleUidCache.UidLookup lookup = pkg -> {
            calls.incrementAndGet();
            return map.getOrDefault(pkg, -1);
        };

        assertTrue(cache.isGoogleNetworkUid(10123, lookup, 1_000L));
        assertEquals(4, calls.get());
        // Still within partial TTL -> reuses cache.
        assertFalse(cache.isGoogleNetworkUid(10102, lookup, 30_000L));
        assertEquals(4, calls.get());
        // Package appears and TTL expires -> refreshes.
        map.put("com.android.vending", 10102);
        assertTrue(cache.isGoogleNetworkUid(10102, lookup, 61_000L));
        assertEquals(8, calls.get());
    }

    @Test
    public void invalidatesOnlyForGooglePackagesAndCompleteTtl() {
        GoogleUidCache cache = new GoogleUidCache(60_000L, 60_000L);
        Map<String, Integer> map = fullPackages();
        AtomicInteger calls = new AtomicInteger();
        GoogleUidCache.UidLookup lookup = pkg -> {
            calls.incrementAndGet();
            return map.getOrDefault(pkg, -1);
        };

        assertTrue(cache.isGoogleNetworkUid(10123, lookup, 1_000L));
        assertEquals(4, calls.get());
        cache.onPackageChanged("com.tencent.mm");
        assertTrue(cache.isGoogleNetworkUid(10123, lookup, 2_000L));
        assertEquals(4, calls.get());

        map.put("com.android.vending", 10199);
        cache.onPackageChanged("com.android.vending");
        assertTrue(cache.isGoogleNetworkUid(10199, lookup, 3_000L));
        assertEquals(8, calls.get());

        assertTrue(cache.isGoogleNetworkUid(10123, lookup, 63_000L));
        assertEquals(12, calls.get());
    }
}
