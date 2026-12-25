package com.kooritea.fcmfix.util;

import org.junit.Test;
import static org.junit.Assert.*;

public class PushRecordsTest {
    @Test public void snapshotSurvivesFurtherPushesAndEvictionWithoutReorderingLiveRecords() {
        PushRecords records = new PushRecords(2);
        records.record("a", 1);
        records.record("a", 999, 2);
        PushRecords copy = records.snapshot();
        assertArrayEquals(new long[]{1, 1}, copy.get("a"));
        records.record("b", 3);
        records.record("a", 999, 4);
        assertNull(records.get("a"));
        assertArrayEquals(new long[]{1, 1}, copy.get("a"));
        assertArrayEquals(new long[]{2, 1}, copy.get("a", 999));
        assertArrayEquals(new long[]{4, 2}, records.get("a", 999));
        assertNull(copy.get("b"));
    }

    @Test public void countsAndKeepsLatestTime() {
        PushRecords records = new PushRecords(4);
        assertNull(records.get("chat"));
        records.record("chat", 100);
        records.record("chat", 200);
        assertArrayEquals(new long[]{200, 2}, records.get("chat"));
    }
    @Test public void evictsLeastRecentlyPushed() {
        PushRecords records = new PushRecords(2);
        records.record("a", 1);
        records.record("b", 2);
        records.record("a", 3);
        records.record("c", 4);
        assertNull(records.get("b"));
        assertNotNull(records.get("a"));
        assertNotNull(records.get("c"));
    }
    @Test public void returnedRecordIsACopy() {
        PushRecords records = new PushRecords(2);
        records.record("a", 1);
        records.get("a")[1] = 99;
        assertEquals(1, records.get("a")[1]);
    }
}
