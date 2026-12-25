package com.kooritea.fcmfix.xposed;

import android.os.Bundle;
import android.os.SystemClock;

import com.kooritea.fcmfix.util.HookStatus;
import com.kooritea.fcmfix.util.LogRing;
import com.kooritea.fcmfix.util.PushRecords;
import com.kooritea.fcmfix.util.SelfCheck;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;

/** In-memory observations only. No IPC, package lookup or disk work on the delivery path. */
final class DeliveryTrace {
    private static final int LIMIT = 2048;
    private static final int LIVE_LIMIT = 64;
    private static final ArrayDeque<String> entries = new ArrayDeque<>(LIMIT);
    private static final LogRing events = new LogRing(300);
    private static final LogRing pushes = new LogRing(150);
    private static final PushRecords counts = new PushRecords(1024);
    private static final long monitorId = System.currentTimeMillis();
    private static long sequence;
    private static volatile long lastPushElapsed;
    private static boolean screenOff;
    private static boolean inDoze;

    private DeliveryTrace() { }

    static synchronized void initialize(boolean off, boolean idle) {
        screenOff = off;
        inDoze = idle;
    }

    static long lastPushElapsed() {
        return lastPushElapsed;
    }

    static long record(String kind, String pkg, int user, long duration, int netId) {
        return record(kind, pkg, user, duration, netId, null);
    }

    /** Assign the sequence and append to both rings in one operation, even on concurrent callbacks. */
    static synchronized long record(String kind, String pkg, int user, long duration, int netId, String timeline) {
        if ("screen_on".equals(kind)) screenOff = false;
        if ("screen_off".equals(kind)) screenOff = true;
        if ("doze_enter".equals(kind)) inDoze = true;
        if ("doze_exit".equals(kind)) inDoze = false;
        if (entries.size() == LIMIT) entries.removeFirst();
        long id = ++sequence;
        long wall = System.currentTimeMillis();
        long elapsed = SystemClock.elapsedRealtime();
        // Wire order is shared with DiagnosticEvent.decode. Package names cannot contain pipes.
        entries.addLast(id + "|" + wall + "|" + elapsed
                + "|" + kind + "|" + (pkg == null ? "" : pkg) + "|" + user + "|" + (screenOff ? 1 : 0)
                + "|" + duration + "|" + netId);
        if ("push".equals(kind)) {
            lastPushElapsed = elapsed;
            counts.record(pkg, user, wall);
            String profile = user == 0 ? "" : user < 0 ? "（用户未知）" : "（分身） #" + user;
            pushes.add(id + "|" + wall + "|" + SelfCheck.EVENT_PUSH + pkg + profile);
        } else if (timeline != null) {
            events.add(id + "|" + wall + "|" + timeline);
        }
        return id;
    }

    /** Full queries take a single cut of the counters, timeline and trace before any app lookups. */
    static PushRecords writeTo(Bundle out, boolean live) {
        ArrayList<String> lines;
        ArrayList<String> eventLines = null;
        ArrayList<String> pushLines = null;
        PushRecords snapshot = null;
        long wall;
        long elapsed;
        boolean idle;
        synchronized (DeliveryTrace.class) {
            wall = System.currentTimeMillis();
            elapsed = SystemClock.elapsedRealtime();
            idle = inDoze;
            if (live) {
                lines = new ArrayList<>(LIVE_LIMIT);
                Iterator<String> iterator = entries.descendingIterator();
                while (iterator.hasNext() && lines.size() < LIVE_LIMIT) lines.add(iterator.next());
                java.util.Collections.reverse(lines);
            } else {
                lines = new ArrayList<>(entries);
                eventLines = events.snapshot();
                pushLines = pushes.snapshot();
                snapshot = counts.snapshot();
            }
        }
        out.putLong(SelfCheck.KEY_MONITOR_ID, monitorId);
        out.putLong(SelfCheck.KEY_SAMPLED_AT, wall);
        out.putLong(SelfCheck.KEY_ELAPSED, elapsed);
        out.putBoolean(SelfCheck.KEY_IDLE, idle);
        if (live) out.putStringArrayList(SelfCheck.KEY_TRACE, lines);
        else {
            out.putStringArrayList(SelfCheck.KEY_EVENTS, displayTimes(eventLines));
            out.putStringArrayList(SelfCheck.KEY_PUSH_EVENTS, displayTimes(pushLines));
            out.putByteArray(SelfCheck.KEY_TRACE_PACKED, HookStatus.pack(lines));
        }
        return snapshot;
    }

    /** Format only the bounded copies on the self-check worker. Preserve LogRing's overflow marker. */
    private static ArrayList<String> displayTimes(ArrayList<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int start = line.indexOf('|') + 1;
            if (start == 0) continue;
            int end = line.indexOf('|', start);
            long wall = Long.parseLong(line.substring(start, end));
            lines.set(i, line.substring(0, start) + FcmConnectionMonitor.format(wall) + " " + line.substring(end + 1));
        }
        return lines;
    }
}
