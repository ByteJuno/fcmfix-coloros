package com.kooritea.fcmfix.ui.data

import android.util.AtomicFile
import com.kooritea.fcmfix.ui.model.FirmwareHooks
import com.kooritea.fcmfix.ui.model.HookGroups
import com.kooritea.fcmfix.ui.model.ReportLanguage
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
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HookHistoryTest {
    private val snapshot = StatusSnapshot(
        answered = true, configLoaded = true, apps = emptyList(),
        hooks = mapOf(
            "android" to HookGroups(listOf("Doze whitelist"), emptyList(), emptyList()),
            "com.oplus.battery" to HookGroups(listOf("Oplus Battery GMS network policy"), emptyList(), emptyList()),
        ),
    )

    @Test
    fun persistsTwoSuccessiveFirmwaresAndIgnoresPartialSamples() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.noBackupFilesDir, "firmware-hooks-v1")
        val before = FirmwareHooks.capture(snapshot, 34, "Previous", "initial", "13.4")!!
        assertFalse(HookHistory.update(AtomicFile(file), before).hasBaseline)
        val newFailure = HookGroups(emptyList(), listOf("Doze whitelist: private exception"), emptyList())
        val updated = snapshot.copy(hooks = snapshot.hooks + ("android" to newFailure))
        val ota = HookHistory.record(context, updated, "13.4")!!
        assertEquals(before, ota.previous)
        assertEquals("Doze whitelist", ota.newFailures.single().name)
        val saved = file.readBytes()
        assertFalse("private exception" in saved.decodeToString())
        assertNull(HookHistory.record(context, snapshot.copy(truncated = true), "13.4"))
        assertTrue(saved.contentEquals(file.readBytes()))
        assertEquals(ota, HookHistory.record(context, updated, "13.4"))
    }

    @Test
    fun consecutiveUpdatesCompareOnlyTheLastTwoStoredFirmwares() {
        val file = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "test-consecutive-firmware-updates")
        val base = FirmwareHooks.capture(snapshot, 36, "ColorOS", "a", "13.4")!!
        val second = base.copy(incremental = "b")
        val third = base.copy(incremental = "c")
        val fourth = base.copy(incremental = "d")
        // Reopening the store simulates a process restart. Returning a computed comparison
        // from a write that failed silently would give the wrong previous build next time.
        fun save(firmware: FirmwareHooks) = HookHistory.update(AtomicFile(file), firmware)
        assertFalse(save(base).hasBaseline)
        assertEquals(base, save(second).previous)
        assertEquals(second, save(third).previous)
        assertEquals(third, save(fourth).previous)
        assertEquals(third, save(fourth).previous)
    }

    @Test
    fun bothShareableReportsWorkWithoutSuAndUseDistinctCacheFiles() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val language = ReportLanguage(Locale.ENGLISH)
        val comparison = HookHistory.record(context, snapshot, "13.4")!!
        val selected = "com.example.private"
        val summary = ReportExporter.exportPublic(context, selected, snapshot, "13.4", language, comparison)
        val publicText = summary.readText()
        assertTrue("target=App1" in publicText)
        assertFalse(selected in publicText)
        val compatibility = ReportExporter.exportCompatibility(context, comparison, language)
        assertFalse(summary.exists())
        assertTrue("Doze whitelist" in compatibility.readText())
        assertFalse("target=" in compatibility.readText())
        assertEquals(File(context.cacheDir, "reports"), compatibility.parentFile)
    }
}
