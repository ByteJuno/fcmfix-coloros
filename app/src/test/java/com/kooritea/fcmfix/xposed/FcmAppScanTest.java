package com.kooritea.fcmfix.xposed;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static com.kooritea.fcmfix.util.ConfigSnapshot.*;
import static org.junit.Assert.*;

public class FcmAppScanTest {
    @Test public void firstFailureRecoversWithoutAnotherConfigChange() {
        FcmAppScan scan = new FcmAppScan();
        assertEquals(SCAN_IDLE, scan.snapshot().state);
        assertEquals(-1, scan.snapshot().count);
        assertTrue(scan.begin(false));
        assertEquals(2, scan.failed());
        assertEquals(SCAN_RUNNING, scan.snapshot().state);
        assertFalse(scan.begin(false));
        assertFalse(scan.begin(true));
        assertFalse(scan.update("chat", true));
        scan.complete(Set.of("chat"));
        assertEquals(SCAN_READY, scan.snapshot().state);
        assertEquals(1, scan.snapshot().count);
        assertTrue(scan.snapshot().packages.contains("chat"));
        assertFalse(scan.begin(false));
    }

    @Test public void boundedBackoffThenManualRetryCanPublishAnEmptySet() {
        FcmAppScan scan = new FcmAppScan();
        assertTrue(scan.begin(false));
        assertEquals(2, scan.failed());
        assertEquals(8, scan.failed());
        assertEquals(30, scan.failed());
        assertEquals(0, scan.failed());
        assertEquals(SCAN_FAILED, scan.snapshot().state);
        assertEquals(-1, scan.snapshot().count);
        assertTrue(scan.begin(true));
        assertEquals(2, scan.failed());
        scan.complete(Set.of());
        assertEquals(SCAN_READY, scan.snapshot().state);
        assertEquals(0, scan.snapshot().count);
    }

    @Test public void failedRescanKeepsTheLastSetAndIncrementalPackageChanges() {
        FcmAppScan scan = new FcmAppScan();
        assertTrue(scan.begin(false));
        Set<String> found = new HashSet<>(Set.of("a", "b"));
        scan.complete(found);
        FcmAppScan.Snapshot original = scan.snapshot();
        found.clear();
        assertTrue(scan.begin(true));
        assertEquals(Set.of("a", "b"), scan.snapshot().packages);
        assertTrue(scan.failed() > 0);
        assertTrue(scan.update("a", false));
        assertTrue(scan.update("c", true));
        assertFalse(scan.update("c", true));
        assertEquals(SCAN_RUNNING, scan.snapshot().state);
        assertTrue(scan.failed() > 0);
        assertTrue(scan.failed() > 0);
        assertEquals(0, scan.failed());
        assertEquals(SCAN_FAILED, scan.snapshot().state);
        assertEquals(2, scan.snapshot().count);
        assertEquals(Set.of("b", "c"), scan.snapshot().packages);
        assertEquals(Set.of("a", "b"), original.packages);
        assertThrows(UnsupportedOperationException.class, () -> scan.snapshot().packages.clear());
        assertTrue(scan.begin(true));
        scan.complete(Set.of("d"));
        assertEquals(Set.of("d"), scan.snapshot().packages);
    }
}
