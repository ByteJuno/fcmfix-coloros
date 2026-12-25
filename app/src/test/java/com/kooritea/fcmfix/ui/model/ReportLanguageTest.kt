package com.kooritea.fcmfix.ui.model

import com.kooritea.fcmfix.util.SelfCheck
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class ReportLanguageTest {
    private val english = ReportLanguage(Locale.US)
    private val chinese = ReportLanguage(Locale.SIMPLIFIED_CHINESE)
    private val now = 1_760_000_000_000L
    private val status = StatusSnapshot(
        answered = true,
        hooks = mapOf(
            "android" to HookGroups(listOf("BroadcastFix"), emptyList(), listOf("weak-signal: 已识别 ColorOS 16 蓝牙管控实现，未包含此弱信号限制功能")),
            "com.oplus.battery" to HookGroups(listOf("NetworkFix"), emptyList(), emptyList()),
        ),
        configLoaded = true, manualCount = 1,
        gmsPolicy = 0, gmsBucket = 5, gmsDoze = 1,
        fcmState = SelfCheck.FCM_CONNECTED,
        fcmRemote = "1.2.3.4:5228（移动数据，不是当前默认网络）",
        fcmSince = now - 600_000, fcmMonitorStart = now - 3_600_000, fcmReconnects = 2,
        apps = listOf("chat"),
        appChecks = mapOf("chat" to AppCheck(false, 0, 2, 45, false, true, now - 60_000, 3, cloneNotify = 0, cloneBlockedChannels = 1)),
        events = listOf(
            "…（更早的 3 条已丢弃）",
            "10-08 23:00:00 熄屏",
            "10-08 23:01:00 进入深度 Doze",
            "10-09 00:00:00 网络断开",
            "10-09 00:01:00 FCM 重连 1.2.3.4:5228（移动数据）（旧连接持续 1 小时 5 分钟）",
            "10-09 00:01:30 FCM 连接无法识别（检测到本机回环连接 127.128.0.1:43210）",
            "10-09 00:01:45 FCM 连接无法识别（近期仍有推送到达）",
        ),
        pushEvents = listOf("10-09 00:02:00 推送 → chat", "10-09 00:03:00 推送 → chat（分身）"),
    )

    private fun report(language: ReportLanguage, snapshot: StatusSnapshot = status): StatusReport = StatusReport.build(
        ReportEnv(ModuleInfo("LSPosed", 101, emptyList()), 36, "test", "13.2", LocalConfig(1, false), now,
            { "Chat" }, { language.relativeTime(it, now) }, language), snapshot,
    )

    @Test
    fun englishReportCoversChecksAppsWireEventsAndSamplingLimits() {
        val report = report(english)
        val text = report.toText()
        assertFalse("Untranslated text: $text", Regex("[\\p{IsHan}]").containsMatchIn(text))
        assertTrue(text.contains("Notifications off"))
        assertTrue(text.contains("GMS delivery attempt 1 min ago"))
        assertTrue(text.contains("not the default network"))
        assertTrue(text.contains("Sampling pauses while the device sleeps"))
        assertTrue(text.contains("Disconnections or push delays between samples cannot be ruled out"))
        assertTrue(text.contains("Oct 9"))
        assertTrue(text.contains("Push → chat"))
        assertTrue(text.contains("Push → chat (clone)"))
        assertTrue(text.contains("Clone notifications off"))
        assertEquals(report(chinese).problems.size, report.problems.size)
        assertEquals(report(chinese).rows.map { it.action }, report.rows.map { it.action })
        assertEquals(report(chinese).rows.map { it.eventKind }, report.rows.map { it.eventKind })
    }

    @Test
    fun englishFormattersKeepAllVerdictLevels() {
        val en = SelfCheck.forLanguage("en")
        for (policy in listOf(-1, 0, 1, 2, 3, 4)) {
            assertEquals(SelfCheck.gmsPolicy(policy).level, en.gmsPolicy(policy).level)
        }
        for (bucket in listOf(-1, 5, 10, 20, 30, 40, 45, 50)) {
            assertEquals(SelfCheck.gmsBucket(bucket).level, en.gmsBucket(bucket).level)
        }
        for (state in listOf(-1, 0, 1, 2, 3)) {
            val snapshot = status.copy(
                fcmState = state,
                fcmRemote = if (state == SelfCheck.FCM_UNOBSERVABLE) "127.128.0.1:43210" else status.fcmRemote,
                fcmStall = if (state == 2) "发出的数据没有得到回应（已连续重传 6 次）" else null,
            )
            val text = report(english, snapshot).toText()
            assertFalse(text, Regex("[\\p{IsHan}]").containsMatchIn(text))
            assertEquals(snapshot.fcmVerdict(now, chinese).level, snapshot.fcmVerdict(now, english).level)
        }
        val pushUnobservable = status.copy(fcmState = SelfCheck.FCM_UNOBSERVABLE, fcmRemote = null)
        val pushText = report(english, pushUnobservable).toText()
        assertFalse(pushText, Regex("[\\p{IsHan}]").containsMatchIn(pushText))
        assertEquals(pushUnobservable.fcmVerdict(now, chinese).level, pushUnobservable.fcmVerdict(now, english).level)

        val vpnDisconnected = status.copy(
            fcmState = SelfCheck.FCM_NONE,
            fcmRemote = null,
            events = status.events.orEmpty() + "10-09 00:04:00 网络：VPN",
        )
        val vpnText = report(english, vpnDisconnected).toText()
        assertFalse(vpnText, Regex("[\\p{IsHan}]").containsMatchIn(vpnText))
        assertTrue(vpnText.contains("Tap here to ask GMS to reconnect FCM now."))
        assertTrue(vpnText.contains("VPN/proxy detected"))
    }

    @Test
    fun changingDisplayLanguageDoesNotChangeHookProtocol() {
        report(english)
        assertEquals("已同步", SelfCheck.configSync(true, 1, false, 1, false).text)
        assertEquals("1 小时 0 分钟", SelfCheck.duration(3_600_000))
        assertEquals("推送 → ", SelfCheck.EVENT_PUSH)
        assertEquals("custom diagnostic 1.2.3.4:5228", english.wire("custom diagnostic 1.2.3.4:5228"))
        assertEquals("一切正常", report(chinese, status.copy(apps = null, appChecks = emptyMap())).summary().title)
    }
}
