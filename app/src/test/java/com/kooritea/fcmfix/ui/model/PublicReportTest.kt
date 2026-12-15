package com.kooritea.fcmfix.ui.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PublicReportTest {
    private val en = ReportLanguage(Locale.ENGLISH)
    private val zh = ReportLanguage(Locale.SIMPLIFIED_CHINESE)
    private val first = "com.example.privatechat"
    private val other = "org.example.anotherapp"
    private val original = "private-account@invalid.test 192.0.2.20 2001:db8::39 /data/secret"
    private val app = AppCheck(
        false, 1, 0, 10, false, false, 0, 0,
        profiles = listOf(
            ProfileCheck(0, 1, 0, 0, 0, 11234),
            ProfileCheck(999, 0, 1, 1_700_000_000_000L, 2, 99911234),
        ),
    )
    private val status = StatusSnapshot(
        answered = true, configLoaded = true, configDigest = original, apps = listOf(first, other),
        hooks = mapOf("android" to HookGroups(listOf(original), listOf("Doze whitelist: $original", original), listOf(original))),
        appChecks = linkedMapOf(first to app, other to app.copy(profiles = app.profiles.take(1))),
        fcmRemote = "VPN $original", fcmStall = original, events = listOf(original), pushEvents = listOf(original),
        settings = listOf(original), sampledAt = 1_700_000_001_000L, sampledElapsed = 30_000,
        diagnosticEvents = listOf(
            DiagnosticEvent(1, 1_700_000_000_000L, 28_000, "push", first, 999, true, netId = 8345),
            DiagnosticEvent(2, 1_700_000_000_100L, 28_100, "service", first, 999, true, netId = 8345),
            DiagnosticEvent(3, 1_700_000_000_200L, 28_200, "network", netId = 7341),
            DiagnosticEvent(4, 1_700_000_000_400L, 28_400, "extend", other, 0, false, netId = 7341),
            DiagnosticEvent(5, 1_700_000_000_800L, 28_800, "$original unknown_kind", first, 999),
        ),
    )

    @Test
    fun sharesOnlyAllowedFieldsAndKeepsCrossReferencesWithinEachReport() {
        for (language in listOf(zh, en)) {
            val text = PublicReport.summary(status, null, original, 37, original, language)
            for (fragment in listOf(first, other, "private-account", "192.0.2", "2001:db8", "secret", "999", "11234",
                    "8345", "7341", "170000", "unknown_kind")) {
                assertFalse("Unexpected $fragment in summary", fragment in text)
            }
            assertTrue("Doze whitelist" in text)
            assertTrue("primary uid=U1" in text)
            assertTrue("profile1 uid=U2 notify=0 blockedChannels=1 attempts=2 lastAgoSec=1" in text)
            assertTrue("agoSec=2 push App1 profile1 uid=U2 defaultNet=N1 screenOff=true" in text)
            assertTrue("service App1 profile1 uid=U2 defaultNet=N1" in text)
            assertTrue("extend App2 primary uid=U1 defaultNet=N2" in text)
        }
    }

    @Test
    fun selectedAppExcludesOtherProfilesAndAttemptsButKeepsGlobalEvents() {
        val text = PublicReport.summary(status, other, "13.4-rc3", 37, "PLK110_17.0.0.102(CN01)", zh)
        assertTrue("PLK110_17.0.0.102(CN01)" in text)
        assertTrue("target=App1" in text)
        assertTrue("network defaultNet=N1" in text)
        assertTrue("extend App1 primary uid=U1 defaultNet=N1" in text)
        assertFalse("App2" in text)
        assertFalse("profile1" in text)
        assertFalse("service App" in text)
    }

    @Test
    fun timeoutDoesNotInventAnOfflineConnectionAndOldModulesKeepUnknownUid() {
        val timeout = PublicReport.summary(StatusSnapshot(), null, "13.4", 37, original, en)
        assertTrue("No system framework response" in timeout)
        assertFalse("FCM state=" in timeout)
        val legacy = status.copy(appChecks = mapOf(first to app.copy(profiles = emptyList())), diagnosticEvents = emptyList())
        val text = PublicReport.summary(legacy, first, "13.3", 36, original, zh)
        assertTrue("primary uid=?" in text)
    }
}
