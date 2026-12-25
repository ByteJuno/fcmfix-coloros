package com.kooritea.fcmfix.util;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class ConfigSnapshotTest {
    @Test public void digestRespectsBoundariesAndIgnoresLegacyPreferences() {
        ConfigSnapshot config = new ConfigSnapshot(Map.of("allowList", Set.of("ab", "c")));
        ConfigSnapshot equivalent = new ConfigSnapshot(Map.of("allowList", Set.of("c", "ab"),
                "init", true, "noResponseNotification", true, "includeIceBoxDisableApp", false));
        assertEquals(config.digest(), equivalent.digest());
        assertNotEquals(config.digest(), new ConfigSnapshot(Map.of("allowList", Set.of("a", "bc"))).digest());
        assertNotEquals(config.digest(), new ConfigSnapshot(Map.of("allowList", Set.of("ab"),
                "excludeList", Set.of("c"))).digest());
    }

    @Test public void missingOptionsUseSafeDefaults() {
        ConfigSnapshot snapshot = new ConfigSnapshot(Collections.emptyMap());
        assertTrue(snapshot.allowList.isEmpty());
        assertFalse(snapshot.options.get("disableAutoCleanNotification"));
        assertFalse(snapshot.options.get("includeIceBoxDisableApp"));
        assertFalse(snapshot.autoAllowFcm());
        assertFalse(snapshot.adaptiveWifiHeartbeat());
        assertTrue(snapshot.excludeList.isEmpty());
    }
    @Test public void autoAllowCoversFcmAppsExceptExcluded() {
        Map<String, Object> values = new HashMap<>();
        values.put("allowList", new HashSet<>(Collections.singleton("manual")));
        values.put("excludeList", new HashSet<>(Collections.singleton("unticked")));
        Set<String> fcm = new HashSet<>(Arrays.asList("chat", "unticked"));
        assertFalse(new ConfigSnapshot(values).allows("chat", fcm));
        values.put("autoAllowFcm", true);
        ConfigSnapshot snapshot = new ConfigSnapshot(values);
        assertTrue(snapshot.allows("manual", fcm));
        assertTrue(snapshot.allows("chat", fcm));
        assertFalse(snapshot.allows("unticked", fcm));
        assertFalse(snapshot.allows("no-fcm", fcm));
        assertFalse(snapshot.allows(null, fcm));
    }
    @Test public void snapshotDoesNotShareMutableState() {
        Set<String> packages = new HashSet<>(Collections.singleton("target"));
        Map<String, Object> values = new HashMap<>();
        values.put("allowList", packages); values.put("includeIceBoxDisableApp", true);
        ConfigSnapshot snapshot = new ConfigSnapshot(values);
        packages.clear(); values.put("includeIceBoxDisableApp", false);
        assertTrue(snapshot.allowList.contains("target"));
        assertTrue(snapshot.options.get("includeIceBoxDisableApp"));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.allowList.add("evil"));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.options.put("includeIceBoxDisableApp", true));
    }
    @Test public void corruptConfigIsNotPublished() {
        assertThrows(IllegalArgumentException.class,
                () -> new ConfigSnapshot(Collections.singletonMap("allowList", "not a set")));
        assertThrows(IllegalArgumentException.class,
                () -> new ConfigSnapshot(Collections.singletonMap("includeIceBoxDisableApp", "true")));
        assertThrows(IllegalArgumentException.class,
                () -> new ConfigSnapshot(Collections.singletonMap("excludeList", "not a set")));
        assertThrows(IllegalArgumentException.class,
                () -> new ConfigSnapshot(Collections.singletonMap("adaptiveWifiHeartbeat", "true")));
        assertNotEquals(
                new ConfigSnapshot(Collections.singletonMap("adaptiveWifiHeartbeat", false)).digest(),
                new ConfigSnapshot(Collections.singletonMap("adaptiveWifiHeartbeat", true)).digest());
    }
}
