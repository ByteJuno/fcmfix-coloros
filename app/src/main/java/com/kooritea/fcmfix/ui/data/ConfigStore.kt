package com.kooritea.fcmfix.ui.data

import android.app.BroadcastOptions
import android.content.Context
import android.content.Intent
import android.os.Build
import com.kooritea.fcmfix.util.ConfigSnapshot
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The options in LSPosed's remote preferences; system_server reads them through ConfigSnapshot. */
data class ModuleConfig(
    val allowList: Set<String> = emptySet(),
    /** FCM apps unticked while auto-allow is on. */
    val excludeList: Set<String> = emptySet(),
    val autoAllowFcm: Boolean = false,
    /** disableAutoCleanNotification */
    val keepNotifications: Boolean = false,
    /** includeIceBoxDisableApp */
    val iceBox: Boolean = false,
) {
    fun digest(): String = ConfigSnapshot.digest(allowList, excludeList, autoAllowFcm, keepNotifications, iceBox)

    /** Same rule as ConfigSnapshot.allows in system_server. */
    fun allows(packageName: String, includeFcm: Boolean): Boolean =
        packageName in allowList || (autoAllowFcm && includeFcm && packageName !in excludeList)

    /** Allowed by the auto-allow switch rather than ticked by hand. */
    fun allowsAutomatically(packageName: String, includeFcm: Boolean): Boolean =
        packageName !in allowList && allows(packageName, includeFcm)

    /**
     * With auto-allow on, an FCM app is ticked by leaving the exclude list and unticked by
     * joining it; other apps use the manual allow list either way.
     */
    fun withAllowed(packageName: String, includeFcm: Boolean, allowed: Boolean): ModuleConfig {
        val automatic = autoAllowFcm && includeFcm
        return if (allowed) {
            copy(
                excludeList = excludeList - packageName,
                allowList = if (automatic) allowList else allowList + packageName,
            )
        } else {
            copy(
                allowList = allowList - packageName,
                excludeList = if (automatic) excludeList + packageName else excludeList,
            )
        }
    }
}

object ConfigStore {
    private const val PREFERENCES = "config"

    /** Binder call; throws when LSPosed cannot provide the preferences. */
    fun load(service: XposedService): ModuleConfig {
        val snapshot = ConfigSnapshot(service.getRemotePreferences(PREFERENCES).all)
        return ModuleConfig(
            allowList = snapshot.allowList,
            excludeList = snapshot.excludeList,
            autoAllowFcm = snapshot.autoAllowFcm(),
            keepNotifications = snapshot.options.getValue(ConfigSnapshot.KEEP_NOTIFICATIONS),
            iceBox = snapshot.options.getValue(ConfigSnapshot.ICE_BOX),
        )
    }

    /**
     * Writes every key and tells the hooked processes to reload. Returns false when they cannot
     * be told (Android 13 and older) and the change needs a reboot; throws on a failed write.
     */
    fun save(context: Context, service: XposedService, config: ModuleConfig): Boolean {
        val saved = service.getRemotePreferences(PREFERENCES).edit()
            .putBoolean("init", true)
            .putStringSet("allowList", HashSet(config.allowList))
            .putStringSet("excludeList", HashSet(config.excludeList))
            .putBoolean(ConfigSnapshot.AUTO_ALLOW_FCM, config.autoAllowFcm)
            .putBoolean(ConfigSnapshot.KEEP_NOTIFICATIONS, config.keepNotifications)
            .putBoolean(ConfigSnapshot.ICE_BOX, config.iceBox)
            // Left behind by the removed no-response notification option.
            .remove("noResponseNotification")
            .commit()
        check(saved) { context.getString(com.kooritea.fcmfix.R.string.config_error) }
        return sendUpdate(context, rescan = false)
    }

    /** True means the request was sent. The next self-check reports the scan result. */
    fun requestRescan(context: Context): Boolean = sendUpdate(context, rescan = true)

    private fun sendUpdate(context: Context, rescan: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < 34) return false
        val update = Intent(context.packageName + ".update.config")
        if (rescan) update.setPackage("android").putExtra(ConfigSnapshot.EXTRA_RESCAN, true)
        context.sendBroadcast(
            update, null,
            BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle(),
        )
        return true
    }
}

/**
 * Serializes config writes off the main thread and coalesces rapid toggles so the UI updates
 * optimistically while only the latest state is persisted.
 */
class ConfigSaver(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val persist: (ModuleConfig) -> Boolean,
    private val onSaved: (ModuleConfig, Boolean) -> Unit,
    private val onError: (ModuleConfig?, Throwable) -> Unit,
) {
    private var desired: ModuleConfig? = null
    private var persisted: ModuleConfig? = null
    private var job: Job? = null

    /** The most recent config confirmed saved (or loaded). */
    val committed: ModuleConfig? get() = persisted

    fun reset(config: ModuleConfig?) {
        job?.cancel()
        job = null
        desired = config
        persisted = config
    }

    fun submit(config: ModuleConfig) {
        desired = config
        if (job?.isActive == true) return
        job = scope.launch {
            while (true) {
                val target = desired ?: break
                if (target == persisted) break
                try {
                    val live = withContext(ioDispatcher) { persist(target) }
                    persisted = target
                    onSaved(target, live)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    val rollback = if (desired == target) {
                        desired = persisted
                        persisted
                    } else {
                        null
                    }
                    onError(rollback, e)
                    if (desired == persisted) break
                }
            }
        }
    }
}
