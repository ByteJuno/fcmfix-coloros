package com.kooritea.fcmfix.ui.data

import com.kooritea.fcmfix.util.ConfigSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ModuleConfigTest {
    @Test
    fun appAndFrameworkCompareBothListsAndEveryOptionRegardlessOfOrdering() {
        val local = ModuleConfig(
            allowList = linkedSetOf("b", "a"), excludeList = linkedSetOf("z", "c"),
            autoAllowFcm = true, keepNotifications = true, adaptiveWifiHeartbeat = true,
        )
        val remote = ConfigSnapshot(
            mapOf(
                "allowList" to linkedSetOf("a", "b"), "excludeList" to linkedSetOf("c", "z"),
                "autoAllowFcm" to true, "disableAutoCleanNotification" to true,
                "adaptiveWifiHeartbeat" to true,
            ),
        )
        assertEquals(remote.digest(), local.digest())
        assertNotEquals(remote.digest(), local.copy(allowList = setOf("a", "d")).digest())
        assertNotEquals(remote.digest(), local.copy(excludeList = setOf("z", "d")).digest())
        assertNotEquals(remote.digest(), local.copy(autoAllowFcm = false).digest())
        assertNotEquals(remote.digest(), local.copy(keepNotifications = false).digest())
        assertNotEquals(remote.digest(), local.copy(iceBox = true).digest())
        assertNotEquals(remote.digest(), local.copy(adaptiveWifiHeartbeat = false).digest())
    }

    @Test
    fun manualListWithoutAutoAllow() {
        val config = ModuleConfig()
        val allowed = config.withAllowed("a", includeFcm = true, allowed = true)
        assertEquals(setOf("a"), allowed.allowList)
        assertTrue(allowed.allows("a", true))
        assertFalse(allowed.allowsAutomatically("a", true))
        assertEquals(ModuleConfig(), allowed.withAllowed("a", includeFcm = true, allowed = false))
    }

    @Test
    fun autoAllowedFcmAppIsUntickedThroughTheExcludeList() {
        val config = ModuleConfig(autoAllowFcm = true)
        assertTrue(config.allowsAutomatically("a", true))
        val excluded = config.withAllowed("a", includeFcm = true, allowed = false)
        assertEquals(setOf("a"), excluded.excludeList)
        assertTrue(excluded.allowList.isEmpty())
        assertFalse(excluded.allows("a", true))
        val back = excluded.withAllowed("a", includeFcm = true, allowed = true)
        assertTrue(back.excludeList.isEmpty())
        assertTrue("Ticking again goes back to automatic", back.allowList.isEmpty())
        assertTrue(back.allows("a", true))
    }

    @Test
    fun appsWithoutFcmUseTheManualListEvenWithAutoAllow() {
        val config = ModuleConfig(autoAllowFcm = true)
        assertFalse(config.allows("b", false))
        val allowed = config.withAllowed("b", includeFcm = false, allowed = true)
        assertEquals(setOf("b"), allowed.allowList)
        val removed = allowed.withAllowed("b", includeFcm = false, allowed = false)
        assertTrue(removed.allowList.isEmpty())
        assertTrue(removed.excludeList.isEmpty())
    }

    @Test
    fun manuallyTickedFcmAppStaysAfterAutoAllowIsTurnedOn() {
        val config = ModuleConfig(allowList = setOf("a"), autoAllowFcm = true)
        assertTrue(config.allows("a", true))
        assertFalse(config.allowsAutomatically("a", true))
        val unticked = config.withAllowed("a", includeFcm = true, allowed = false)
        assertTrue(unticked.allowList.isEmpty())
        assertEquals(setOf("a"), unticked.excludeList)
    }

    @Test
    fun configSaverCoalescesRapidEditsAndRollsBackOnError() = runBlocking {
        val persisted = mutableListOf<ModuleConfig>()
        val firstEntered = CompletableDeferred<Unit>()
        val allowFirstFinish = CountDownLatch(1)
        val secondSaved = CompletableDeferred<Unit>()
        val saver = ConfigSaver(
            scope = this,
            ioDispatcher = Dispatchers.IO,
            persist = { config ->
                persisted += config
                if (persisted.size == 1) {
                    firstEntered.complete(Unit)
                    allowFirstFinish.await(5, TimeUnit.SECONDS)
                }
                true
            },
            onSaved = { _, _ -> if (persisted.size == 2) secondSaved.complete(Unit) },
            onError = { _, _ -> },
        )
        val initial = ModuleConfig()
        val first = ModuleConfig(allowList = setOf("a"))
        val skipped = ModuleConfig(allowList = setOf("a", "b"))
        val latest = ModuleConfig(allowList = setOf("a", "b", "c"))
        saver.reset(initial)
        saver.submit(first)
        withTimeout(5_000) { firstEntered.await() }
        saver.submit(skipped)
        saver.submit(latest)
        allowFirstFinish.countDown()
        withTimeout(5_000) { secondSaved.await() }
        assertEquals(listOf(first, latest), persisted)
        assertEquals(latest, saver.committed)

        val failed = CompletableDeferred<ModuleConfig?>()
        val failingSaver = ConfigSaver(
            scope = this,
            ioDispatcher = Dispatchers.IO,
            persist = { throw IllegalStateException("disk full") },
            onSaved = { _, _ -> },
            onError = { rollback, _ -> failed.complete(rollback) },
        )
        failingSaver.reset(initial)
        failingSaver.submit(first)
        assertEquals(initial, withTimeout(5_000) { failed.await() })
        assertEquals(initial, failingSaver.committed)
        assertNull(ConfigSaver(this, Dispatchers.IO, { true }, { _, _ -> }, { _, _ -> }).committed)
    }
}
