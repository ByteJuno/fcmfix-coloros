package com.kooritea.fcmfix.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeliveryTestTest {
    private val initial = DeliveryTest("chat", 999, monitorId = 10L, started = 100L, cursor = 5L)
    private fun event(id: Long, kind: String, user: Int = 999) = DiagnosticEvent(id, 1_000 + id, 94 + id, kind, "chat", user)
    private fun sample(vararg entries: DiagnosticEvent) = StatusSnapshot(monitorId = 10, diagnosticEvents = entries.toList())

    @Test fun ignoresOtherProfilesAndOverlappingPollsAndStopsAtNextMessage() {
        val first = sample(event(5, "push"), event(6, "push", 0), event(7, "window"), event(8, "push"),
            event(9, "window"), event(10, "service"), event(11, "extend"))
        val result = initial.observe(first, 120)
        assertEquals(8L, result.push?.id)
        assertEquals(9L, result.window?.id)
        assertEquals(10L, result.service?.id)
        assertEquals(1, result.extensions)
        assertEquals(result, result.observe(first, 140))
        val end = result.observe(sample(event(12, "push"), event(13, "extend")), 160)
        assertTrue(end.repeated && end.finished)
        assertEquals(1, end.extensions)
        assertFalse(end.partial)
    }

    @Test fun stopsOnRestartAndMarksGapsOrTimeouts() {
        val stale = event(90, "window").copy(elapsed = 99)
        assertFalse(initial.observe(sample(stale, event(91, "push")), 200).partial)
        assertTrue(initial.observe(sample(event(8, "push")), 160).partial)
        val rebooted = initial.observe(StatusSnapshot(monitorId = 11L), 160)
        assertTrue(rebooted.partial && rebooted.finished)
        val timeout = initial.observe(StatusSnapshot(), 300_100)
        assertTrue(timeout.finished && timeout.unavailable)
        assertNull(timeout.push)
    }

    @Test fun manualTimesUseOneShortTestIncludingMidnight() {
        assertEquals(3, DeliveryTest.latency("23:59:59", "00:00:02"))
        assertEquals(0, DeliveryTest.latency("11:59:59", "11:59:59"))
        assertNull(DeliveryTest.latency("10:30:02", "10:30:01"))
        assertNull(DeliveryTest.latency("24:00:00", "00:00:01"))
        assertNull(DeliveryTest.latency("10:30", "10:31:05"))
    }
}
