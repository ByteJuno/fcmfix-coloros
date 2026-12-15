package com.kooritea.fcmfix.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class HistoryTest {
    private val zone = ZoneOffset.UTC
    private val start = Instant.parse("2026-12-31T23:00:00Z").toEpochMilli()
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val dec = LocalDate.parse("2026-12-31")
    private val jan = dec.plusDays(1)

    private fun snapshot(elapsed: Long, vararg events: DiagnosticEvent) = StatusSnapshot(
        monitorId = 11L, sampledAt = start + elapsed, sampledElapsed = elapsed, diagnosticEvents = events.toList(),
    )

    private fun event(id: Long, elapsed: Long, kind: String, user: Int = 0) =
        DiagnosticEvent(id, start + elapsed, elapsed, kind, "chat", user)

    @Test fun duplicateQueriesAndOverlappingRingsDoNotRecount() {
        val first = event(1, 1, "push")
        val second = event(2, 2, "push", 999).copy(screenOff = true)
        val initial = History().record(snapshot(10, first), zone)
        val next = snapshot(11, first, second, event(3, 9, "extend"))
        val saved = initial.record(next, zone)
        assertEquals(saved, saved.record(next, zone))
        val counts = saved.days.getValue(dec)
        assertEquals(2, counts.pushes)
        assertEquals(1, counts.off)
        assertEquals(1, counts.extensions)
        assertEquals(1, counts.apps.getValue(HistoryApp("chat", 999)))
        assertEquals(1, counts.apps.getValue(HistoryApp("chat", 0)))
    }

    @Test fun midnightDozeWindowAndGapAreClippedToTheNight() {
        val h = History().record(snapshot(0).copy(inDoze = true), zone).toggleNight(start + 10, 10)
        val half = h.record(snapshot(hour, event(1, hour, "doze_exit")), zone)
        assertTrue(half.night!!.active)
        val result = half.record(snapshot(
            7 * hour,
            event(2, hour + 9, "push"),
            event(3, hour + 60_000, "push"),
            event(4, hour + 60_001, "push"),
            event(5, hour + 62_000, "stall"),
            event(6, hour + 62_100, "reconnect"),
            event(7, hour + 62_200, "down"),
            event(8, 6 * hour, "gap").copy(duration = 6 * hour),
        ), zone)
        val night = result.night!!
        assertFalse(night.active)
        assertEquals(7 * hour + start, night.end)
        assertEquals(hour - 10, night.doze)
        assertEquals(6 * hour - 10, night.gaps)
        assertEquals(3, night.totals.pushes)
        assertEquals(2, night.afterExit)
        assertEquals(1, night.totals.stalls)
        assertEquals(1, night.totals.reconnects)
        assertEquals(1, night.totals.outages)
        assertEquals("down", night.totals.issue)
        assertEquals(0, result.days.getValue(dec).pushes)
        assertEquals(3, result.days.getValue(jan).pushes)
        assertEquals(3, result.days.getValue(jan).hourly[0])
    }

    @Test fun stoppingEarlyUsesTheNextSampleAndPreservesTheReport() {
        val initial = History().record(snapshot(10), zone).toggleNight(start + 10, 10)
        val pending = initial.toggleNight(start + 30, 30)
        assertTrue(pending.night!!.stopping)
        val stopped = pending.record(snapshot(40, event(1, 5, "push"), event(2, 22, "push")), zone)
        assertEquals(start + 40, stopped.night!!.end)
        assertFalse(stopped.night.stopping)
        assertEquals(1, stopped.night.totals.pushes)
        val later = stopped.record(snapshot(100, event(3, 90, "push")), zone)
        assertEquals(stopped.night, later.night)
        assertEquals(3, later.days.getValue(dec).pushes)
    }

    @Test fun rebootInterruptsRatherThanFillingInDaysOrDoze() {
        val h = History().record(snapshot(1).copy(inDoze = true), zone).toggleNight(start + 1, 1)
        val next = snapshot(2, event(1, 1, "push").copy(wall = start + 5 * day))
            .copy(monitorId = 13, sampledAt = start + 5 * day + 1)
        val result = h.record(next, zone)
        assertTrue(result.night!!.interrupted)
        assertFalse(result.night.active)
        assertEquals(0L, result.night.doze)
        assertEquals(0, result.night.totals.pushes)
        assertNull(result.days[jan])
        assertEquals(1, result.days.getValue(dec.plusDays(5)).pushes)
    }

    @Test fun overflowDoesNotBridgeMissingDozeTransitions() {
        val before = History().record(snapshot(1).copy(inDoze = true), zone).toggleNight(start + 1, 1)
        val summary = before.record(snapshot(5 * hour, event(60, 4 * hour, "push")), zone)
        assertTrue(summary.night!!.totals.partial)
        assertEquals(0L, summary.night.doze)
        assertEquals(1, summary.night.totals.pushes)
        assertTrue(summary.days.getValue(jan).partial)
    }

    @Test fun clearingExcludesAlreadyBufferedEventsEvenWhenNotYetImported() {
        val prior = event(1, 1, "push")
        val h = History().record(snapshot(2, prior), zone).toggleNight(start + 2, 2)
        val cleared = h.clear(start + 4, 4)
        assertNull(cleared.night)
        assertTrue(cleared.days.isEmpty())
        assertEquals(cleared, cleared.record(snapshot(3, prior), zone))
        val next = snapshot(7, prior, event(2, 3, "push"), event(3, 6, "push", 999))
        val counts = cleared.record(next, zone).record(next, zone).days.getValue(dec)
        assertEquals(1, counts.pushes)
        assertNull(counts.apps[HistoryApp("chat", 0)])
    }

    @Test fun thirtyLocalDaysRetainedAndNightCappedAtSixteenHours() {
        val h = History().record(snapshot(1), zone).toggleNight(start + 1, 1)
        val next = h.record(snapshot(
            2 * day, event(1, 19 * hour, "push"), event(2, 20 * hour, "gap").copy(duration = 7 * hour),
        ), zone)
        assertEquals(start + 1 + 16 * hour, next.night!!.end)
        assertEquals(3 * hour + 1, next.night.gaps)
        assertEquals(0, next.night.totals.pushes)
        val later = next.record(snapshot(60 * day), zone)
        assertNull(later.night)
        assertEquals(30, later.days.size)
        assertTrue(later.days.keys.all { it >= dec.plusDays(31) })
    }
}
