package com.kooritea.fcmfix.util;

import java.util.LinkedHashMap;
import java.util.Map;

/** Last trusted broadcast per package and target user. Bounded LRU. */
public final class PushRecords {
    private final int capacity;
    private final LinkedHashMap<String, long[]> records;

    public PushRecords(int capacity) {
        this.capacity = capacity;
        this.records = new LinkedHashMap<String, long[]>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, long[]> eldest) {
                return size() > PushRecords.this.capacity;
            }
        };
    }

    public void record(String packageName, long wallTime) {
        record(packageName, 0, wallTime);
    }

    public synchronized void record(String packageName, int user, long wallTime) {
        if (packageName == null) return;
        String key = user + ":" + packageName;
        long[] record = records.get(key);
        // Replace each pair as a unit so a self-check can safely share it after releasing the lock.
        records.put(key, new long[]{wallTime, record == null ? 1 : record[1] + 1});
    }

    /** A bounded, independent view. Reading the copy cannot reorder the live LRU. */
    public synchronized PushRecords snapshot() {
        PushRecords copy = new PushRecords(capacity);
        copy.records.putAll(records);
        return copy;
    }

    /** {last push wall time, push count}, or null when no push was seen since boot. */
    public long[] get(String packageName) {
        return get(packageName, 0);
    }

    public synchronized long[] get(String packageName, int user) {
        long[] record = records.get(user + ":" + packageName);
        return record == null ? null : record.clone();
    }
}
