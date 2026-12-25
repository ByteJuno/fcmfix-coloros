package com.kooritea.fcmfix.ui.model

import android.os.Bundle
import com.kooritea.fcmfix.ui.data.ModuleConfig
import com.kooritea.fcmfix.util.ConfigSnapshot
import com.kooritea.fcmfix.util.PushRecords
import com.kooritea.fcmfix.util.SelfCheck
import com.kooritea.fcmfix.util.SelfCheck.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticSnapshotTest {
    private val local = ModuleConfig(allowList = setOf("chat"), autoAllowFcm = true)

    private fun answer() = Bundle().apply {
        putBoolean(SelfCheck.KEY_CONFIG_LOADED, true)
        putInt(SelfCheck.KEY_MANUAL_COUNT, 1)
        putBoolean(SelfCheck.KEY_AUTO_ALLOW, true)
    }

    private fun report(data: Bundle, sdk: Int = 35): StatusReport {
        val env = ReportEnv(
            ModuleInfo("LSPosed", 101, emptyList()), sdk, "test", "test",
            LocalConfig(1, true, local.digest()), 1000L, { it }, { "t=$it " },
        )
        return StatusReport.build(env, StatusSnapshot.from(data))
    }

    @Test
    fun primaryAndCloneRetainSeparateTimesAndCountsInTheReport() {
        val records = PushRecords(4)
        records.record("chat", 999, 100L)
        records.record("chat", 200L)
        records.record("chat", 999, 300L)
        val primary = records.get("chat")
        val clone = records.get("chat", 999)
        val app = Bundle().apply {
            putInt(SelfCheck.APP_UID, 10123)
            putInt(SelfCheck.APP_NOTIFY, 1)
            putInt(SelfCheck.APP_BLOCKED_CHANNELS, 0)
            putLong(SelfCheck.APP_LAST_PUSH, primary[0])
            putLong(SelfCheck.APP_PUSH_COUNT, primary[1])
            putLongArray(SelfCheck.APP_PROFILES, longArrayOf(999, 99910123, 0, 2, clone[0], clone[1]))
        }
        val report = report(answer().apply {
            putStringArrayList(SelfCheck.KEY_APPS, arrayListOf("chat"))
            putBundle(SelfCheck.APP_PREFIX + "chat", app)
        })
        val profiles = report.status.appChecks.getValue("chat").profiles
        assertEquals(listOf(ProfileCheck(0, 1, 0, 200L, 1L, 10123), ProfileCheck(999, 0, 2, 300L, 2L, 99910123)), profiles)
        val detail = report.rows(Page.APPS).single { it.packageName == "chat" }.detail
        assertTrue(detail.lineSequence().any { "主应用" in it && "t=200" in it && "1 次" in it })
        assertTrue(detail.lineSequence().any { "分身 #999" in it && "t=300" in it && "2 次" in it })
    }

    @Test
    fun timelineUsesNumericSequenceAcrossNewYearAndWithinOneMillisecond() {
        val report = report(answer().apply {
            putStringArrayList(SelfCheck.KEY_EVENTS, arrayListOf(
                "8|12-31 23:59:59.999 熄屏", "10|01-01 00:00:00.001 亮屏",
            ))
            putStringArrayList(SelfCheck.KEY_PUSH_EVENTS, arrayListOf(
                "9|01-01 00:00:00.001 推送 → a", "11|01-01 00:00:00.001 推送 → b",
            ))
        })
        val events = report.rows(Page.EVENTS).filter { it.kind == RowKind.EVENT }
        assertEquals(listOf("推送 → b", "亮屏", "推送 → a", "熄屏"), events.map { it.detail })
        assertEquals("00:00:00.001", events.first().title)
        assertEquals("23:59:59.999", events.last().title)
        val legacy = SelfCheck.mergeEvents(listOf("12-31 23:59:59 熄屏"), listOf("01-01 00:00:00 推送 → a"))
        assertEquals("01-01 00:00:00 推送 → a", legacy.lines.first())
    }

    @Test
    fun olderProcessReportsPartialCheckAndDigestDetectsSameSizeReplacement() {
        val data = answer()
        val old = report(data)
        assertEquals(Level.INFO, old.rows.single { it.title == "配置同步" }.level)
        assertNull(old.rows.single { it.title == "自动放行" }.action)
        data.putString(ConfigSnapshot.KEY_DIGEST, local.digest())
        assertEquals(Level.OK, report(data).rows.single { it.title == "配置同步" }.level)
        data.putString(ConfigSnapshot.KEY_DIGEST, local.copy(allowList = setOf("mail")).digest())
        assertEquals(Level.WARN, report(data).rows.single { it.title == "配置同步" }.level)
    }

    @Test
    fun failedScanOffersRetryWhileRunningScanKeepsThePreviousResult() {
        val data = answer().apply { putInt(ConfigSnapshot.KEY_SCAN_STATE, ConfigSnapshot.SCAN_FAILED) }
        val failed = report(data).rows.single { it.title == "自动放行" }
        assertEquals(Level.WARN, failed.level)
        assertTrue(failed.problem)
        assertEquals(RowAction.Rescan, failed.action)
        assertNull(report(data, sdk = 33).rows.single { it.title == "自动放行" }.action)
        data.putInt(SelfCheck.KEY_FCM_PACKAGES, 5)
        data.putInt(ConfigSnapshot.KEY_SCAN_STATE, ConfigSnapshot.SCAN_RUNNING)
        val running = report(data).rows.single { it.title == "自动放行" }
        assertFalse(running.problem)
        assertNull(running.action)
        assertTrue("沿用上次结果" in running.detail)
    }
}
