package com.kooritea.fcmfix.ui.model

/** Only known group names are suitable for the public report. Firmware exceptions stay local. */
internal enum class HookImpact(private val zh: String, private val en: String, vararg val groups: String) {
    DELIVERY(
        "已停止的应用可能收不到 FCM 广播", "FCM broadcasts may miss stopped apps",
        "broadcast entry point", "broadcastIntentLocked", "broadcast deoptimize",
        "OplusAppStartupManager receiver restriction", "OplusProxyBroadcast", "CpnProxy broadcast",
        "validStartProcessFromBroadcast", "malicious broadcast check", "link-start broadcast check",
    ),
    STARTUP(
        "应用可能无法在后台启动消息服务", "Apps may be unable to start background messaging services",
        "isAppClassifyRestricted", "isAllowStartFromBindService", "isAllowStartFromStartService", "malicious service check",
    ),
    SYNC(
        "应用唤醒后可能因冻结或断网而延迟同步", "Freezing or network limits may delay sync after an app wakes",
        "OAppNetControlService", "HansSceneManager FCM window", "HansCGroup FCM window", "Hans job FCM window",
    ),
    GMS(
        "系统可能限制 Google 服务联网", "Google services may have restricted network access",
        "registerGmsRestrictObserver", "updateGmsRestrict", "isGoogleRestricInfoOn", "isSysRestrictionCpn", "isGmsRestricted",
        "Google network firewall", "Google restrict broadcast", "Oplus Battery GMS network policy",
        "Oplus Battery Google restrict broadcast", "Oplus Battery GMS user-change flag",
    ),
    SLEEP(
        "熄屏或待机期间 FCM 可能延迟重连", "FCM may reconnect late while the screen is off or the phone is idle",
        "weak-signal net whitelist", "night network whitelist", "deep-sleep GMS force-stop", "Doze whitelist",
        "Google alarm restrict", "deep-sleep alarm", "Oplus Battery deep-sleep network whitelist", "OplusProxyWakeLock",
    ),
    NOTIFICATIONS(
        "应用停止后，系统可能清除已有通知", "Existing notifications may disappear when an app stops",
        "NotificationManagerService#cancelAllNotificationsInt",
    ),
    OTHER("影响待确认", "Impact unknown");

    fun describe(language: ReportLanguage) = language.text(zh, en)

    companion object {
        val byGroup = entries.flatMap { area -> area.groups.map { it to area } }.toMap()
    }
}

internal data class HookKey(val process: String, val name: String) {
    val impact get() = HookImpact.byGroup[name] ?: HookImpact.OTHER

    fun label(language: ReportLanguage): String {
        val scope = when (process) {
            "android" -> language.text("系统框架", "System Framework")
            "com.oplus.battery" -> language.text("电池", "Battery")
            else -> "?"
        }
        val group = if (impact == HookImpact.OTHER) language.text("其他 Hook", "Other hook") else name
        return "$scope · $group"
    }
}

internal enum class HookResult { ACTIVE, FAILED, SKIPPED }

/** The incremental build ID is used only on this device. Two OTAs may share a display name. */
internal data class FirmwareHooks(
    val sdk: Int,
    val display: String,
    val incremental: String,
    val module: String,
    val results: Map<HookKey, HookResult>,
) {
    fun sameFirmware(other: FirmwareHooks): Boolean =
        sdk == other.sdk && display == other.display && incremental == other.incremental

    companion object {
        fun capture(status: StatusSnapshot, sdk: Int, display: String, incremental: String, module: String): FirmwareHooks? {
            // Live traces, timed out queries and interrupted app scans must leave both stored builds intact.
            if (!status.answered || !status.configLoaded || status.truncated || status.apps == null ||
                status.apps.any { it !in status.appChecks }) return null
            val results = linkedMapOf<HookKey, HookResult>()
            for ((process, _) in StatusSnapshot.PROCESSES) {
                val hooks = status.hooks(process)
                val before = results.size
                val groups = listOf(
                    HookResult.ACTIVE to (hooks.active ?: return null),
                    HookResult.FAILED to (hooks.failed ?: return null),
                    HookResult.SKIPPED to (hooks.skipped ?: return null),
                )
                for ((result, lines) in groups) {
                    for (line in lines) {
                        val name = line.substringBefore(':').trim()
                        if (name.isEmpty() || results.put(HookKey(process, name), result) != null) return null
                    }
                }
                if (results.size == before) return null
            }
            return FirmwareHooks(sdk, display, incremental, module, results)
        }
    }
}

/** The last full reading of the previous firmware stays fixed across refreshes and app restarts. */
@ConsistentCopyVisibility
data class HookComparison internal constructor(
    internal val previous: FirmwareHooks?,
    internal val current: FirmwareHooks,
) {
    val hasBaseline: Boolean get() = previous != null
    internal val moduleChanged get() = previous != null && previous.module != current.module
    internal val failures = current.results.filterValues { it == HookResult.FAILED }.keys
    internal val newFailures = failures.filter { previous != null && previous.results[it] != HookResult.FAILED }
    internal val recovered = current.results.filter { (key, result) ->
        result == HookResult.ACTIVE && previous?.results?.get(key) == HookResult.FAILED
    }.keys

    internal fun update(next: FirmwareHooks): HookComparison =
        HookComparison(if (current.sameFirmware(next)) previous else current, next)
}
