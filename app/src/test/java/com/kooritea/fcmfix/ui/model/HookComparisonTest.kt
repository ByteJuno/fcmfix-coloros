package com.kooritea.fcmfix.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class HookComparisonTest {
    private val framework = HookGroups(
        listOf("Doze whitelist"),
        listOf("broadcastIntentLocked: old reason", "isGmsRestricted: then"),
        listOf("weak-signal net whitelist: not applicable"),
    )
    private val battery = HookGroups(listOf("Oplus Battery GMS network policy"), emptyList(), emptyList())
    private val status = StatusSnapshot(
        answered = true, configLoaded = true, apps = emptyList(),
        hooks = mapOf("android" to framework, "com.oplus.battery" to battery),
    )

    private fun sample(snapshot: StatusSnapshot) = FirmwareHooks.capture(snapshot, 36, "PLK110_16.0.10.500(CN01)", "private-id", "13.4")

    @Test
    fun rejectMissingOrIncompleteAnswersWithoutResettingTheBaseline() {
        assertNull(sample(status.copy(answered = false)))
        assertNull(sample(status.copy(configLoaded = false)))
        assertNull(sample(status.copy(truncated = true)))
        assertNull(sample(status.copy(apps = null)))
        assertNull(sample(status.copy(apps = listOf("missing"))))
        assertNull(sample(status.copy(hooks = mapOf("android" to framework))))
        assertNull(sample(status.copy(hooks = status.hooks + ("android" to framework.copy(skipped = null)))))
        assertNull(sample(status.copy(hooks = status.hooks + ("android" to framework.copy(active = listOf("isGmsRestricted"))))))
    }

    @Test
    fun compareLastDifferentFirmwareAndDistinguishSkippedFailuresAndRecoveries() {
        val old = sample(status)!!
        val initial = HookComparison(null, old)
        assertTrue(initial.newFailures.isEmpty())
        val moduleOnly = initial.update(old.copy(module = "13.4-rc3"))
        assertFalse(moduleOnly.hasBaseline)
        val groups = HookGroups(
            listOf("isGmsRestricted"), listOf("Doze whitelist: private exception", "broadcastIntentLocked: new reason"),
            listOf("weak-signal net whitelist: new note"),
        )
        val next = sample(status.copy(hooks = status.hooks + ("android" to groups)))!!.copy(incremental = "new-id")
        val changed = moduleOnly.update(next)
        assertEquals(listOf("Doze whitelist"), changed.newFailures.map { it.name })
        assertEquals(HookImpact.SLEEP, changed.newFailures.single().impact)
        assertEquals(listOf("isGmsRestricted"), changed.recovered.map { it.name })
        assertEquals(changed, changed.update(next))
        assertEquals(next, changed.update(old).previous)
        assertTrue(changed.moduleChanged)
    }

    @Test
    fun compatibilityExportAllowsOnlyKnownHooksAndBuildFormats() {
        val current = sample(status)!!
        val unknown = HookKey("android", "com.secret.app")
        val before = current.copy(display = "user-private-build", module = "private-id", results = current.results - unknown)
        val changed = HookComparison(before, current.copy(results = current.results + (unknown to HookResult.FAILED)))
        val text = PublicReport.compatibility(changed, ReportLanguage(Locale.ENGLISH))
        assertTrue("New failures = 1" in text)
        assertTrue("[New] System Framework · Other hook" in text)
        assertTrue("SKIPPED → SKIPPED" in text)
        assertTrue("PLK110_16.0.10.500(CN01)" in text)
        assertFalse("com.secret.app" in text)
        assertFalse("private" in text)
        assertFalse("reason" in text)
    }
}
