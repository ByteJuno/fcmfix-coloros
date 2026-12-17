package com.kooritea.fcmfix.ui.data

import android.os.SystemClock
import com.kooritea.fcmfix.ui.model.DiagnosticEvent
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryStoreTest {
    @Test fun samplesStayInTheirPreviewSession() = runBlocking {
        val wall = System.currentTimeMillis()
        val uptime = SystemClock.elapsedRealtime()
        val snapshot = StatusSnapshot(
            monitorId = 1L, sampledAt = wall, sampledElapsed = uptime,
            diagnosticEvents = listOf(DiagnosticEvent(1, wall, uptime, "push", "sample", 0)),
        )
        val preview = HistoryStore.inMemory()
        preview.record(snapshot)
        preview.record(snapshot)
        assertEquals(1, preview.state.value.history.days.values.single().pushes)
        val next = HistoryStore.inMemory()
        next.record(snapshot.copy(diagnosticEvents = emptyList()))
        assertTrue(next.state.value.history.days.values.all { it.pushes == 0 })
    }

    @Test fun persistedNightAndCursorSurviveReopeningAndClearing() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val wall = System.currentTimeMillis()
        val uptime = SystemClock.elapsedRealtime()
        val snapshot = StatusSnapshot(
            monitorId = 10L, sampledAt = wall, sampledElapsed = uptime,
            diagnosticEvents = listOf(DiagnosticEvent(1, wall, uptime, "push", "chat", 999, true)),
        )
        val initial = HistoryStore(context)
        initial.record(snapshot)
        initial.toggleNight()
        val saved = initial.state.value.history
        assertFalse(initial.state.value.failed)
        assertTrue(saved.night!!.active)
        assertEquals(1, saved.days.values.single().pushes)
        val restored = HistoryStore(context)
        restored.record(snapshot)
        assertFalse(restored.state.value.failed)
        assertEquals(saved, restored.state.value.history)
        restored.clear()
        val after = HistoryStore(context)
        after.record(snapshot.copy(sampledAt = wall + 60_000, sampledElapsed = uptime + 60_000))
        assertFalse(after.state.value.failed)
        assertNull(after.state.value.history.night)
        assertTrue(after.state.value.history.days.values.all { it.pushes == 0 })
    }
}
