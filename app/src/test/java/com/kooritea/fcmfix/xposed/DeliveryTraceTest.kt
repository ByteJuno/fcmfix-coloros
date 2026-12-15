package com.kooritea.fcmfix.xposed

import android.os.Bundle
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import com.kooritea.fcmfix.util.SelfCheck
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeliveryTraceTest {
    @Test
    fun fullQueryFreezesPushCountsAndBothTimelineRingsAtTheSameSequence() {
        val pkg = "test.snapshot"
        val network = DeliveryTrace.record("network", null, -1, 0L, 4, "网络：Wi-Fi")
        val first = DeliveryTrace.record("push", pkg, 999, 0L, 4)
        val answer = Bundle()
        val counts = DeliveryTrace.writeTo(answer, false)
        // A new push may arrive while the worker is still querying notification settings.
        DeliveryTrace.record("push", pkg, 999, 0L, 4)
        val snapshot = StatusSnapshot.from(answer)
        val event = snapshot.diagnosticEvents.last()
        assertEquals(first, event.id)
        assertArrayEquals(longArrayOf(event.wall, 1L), counts.get(pkg, 999))
        assertEquals(network.toString(), snapshot.events!!.last().substringBefore('|'))
        assertEquals(first.toString(), snapshot.pushEvents!!.last().substringBefore('|'))
        val merged = SelfCheck.mergeEvents(snapshot.events, snapshot.pushEvents)
        assertTrue(merged.lines.first().endsWith("推送 → test.snapshot（分身） #999"))
        assertTrue(merged.lines[1].endsWith("网络：Wi-Fi"))
        assertEquals(2L, DeliveryTrace.writeTo(Bundle(), false).get(pkg, 999)[1])
    }

    @Test
    fun liveQueryReturnsTheSameRecentEventsAsTheCompressedReport() {
        DeliveryTrace.initialize(false, false)
        repeat(65) { DeliveryTrace.record("network", null, -1, 0L, 10) }
        DeliveryTrace.record("screen_off", null, -1, 0L, 10)
        DeliveryTrace.record("doze_enter", null, -1, 0L, 10)
        val push = DeliveryTrace.record("push", "chat", 999, 0L, 42)
        DeliveryTrace.record("gap", null, -1, 183_000L, 42)
        DeliveryTrace.record("screen_on", null, -1, 0L, 42)

        val full = Bundle().also { DeliveryTrace.writeTo(it, false) }
        val live = Bundle().also { DeliveryTrace.writeTo(it, true) }
        assertTrue(full.containsKey(SelfCheck.KEY_TRACE_PACKED))
        assertFalse(live.containsKey(SelfCheck.KEY_TRACE_PACKED))
        val history = StatusSnapshot.from(full)
        val recent = StatusSnapshot.from(live)
        assertTrue(history.diagnosticEvents.size > 64)
        assertEquals(history.diagnosticEvents.takeLast(64), recent.diagnosticEvents)
        assertEquals(history.monitorId, recent.monitorId)
        assertTrue(recent.inDoze)
        val event = recent.diagnosticEvents.single { it.id == push }
        assertEquals("push", event.kind)
        assertEquals("chat", event.pkg)
        assertEquals(999, event.user)
        assertEquals(42, event.netId)
        assertTrue(event.screenOff)
        assertEquals(183_000L, recent.diagnosticEvents.single { it.id == push + 1 }.duration)
        assertFalse(recent.diagnosticEvents.last().screenOff)
    }
}
