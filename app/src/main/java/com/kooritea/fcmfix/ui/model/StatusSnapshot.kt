package com.kooritea.fcmfix.ui.model

import android.os.Bundle
import com.kooritea.fcmfix.util.ConfigSnapshot
import com.kooritea.fcmfix.util.HookStatus
import com.kooritea.fcmfix.util.SelfCheck

/** Hook groups of one process; active and failed are null when the module did not load there. */
data class HookGroups(
    val active: List<String>?,
    val failed: List<String>?,
    val skipped: List<String>?,
)

data class DiagnosticEvent(
    val id: Long, val wall: Long, val elapsed: Long, val kind: String,
    val pkg: String = "", val user: Int = -1, val screenOff: Boolean = false,
    val duration: Long = 0L, val netId: Int = -1,
) : java.io.Serializable {
    companion object {
        fun decode(line: String): DiagnosticEvent? {
            val fields = line.split('|')
            if (fields.size != 9) return null
            return DiagnosticEvent(
                fields[0].toLongOrNull() ?: return null, fields[1].toLongOrNull() ?: return null,
                fields[2].toLongOrNull() ?: return null, fields[3], fields[4],
                fields[5].toIntOrNull() ?: return null, fields[6] == "1",
                fields[7].toLongOrNull() ?: return null, fields[8].toIntOrNull() ?: return null,
            )
        }
    }
}

data class ProfileCheck(
    val user: Int, val notify: Int, val blockedChannels: Int,
    val lastPush: Long, val pushCount: Long, val uid: Int = -1,
)

/** What system_server reports for one allowed app. Last push/count refer to the primary user. */
data class AppCheck(
    val auto: Boolean,
    val notify: Int,
    val blockedChannels: Int,
    val bucket: Int,
    val running: Boolean,
    val stopped: Boolean,
    val lastPush: Long,
    val pushCount: Long,
    val cloneNotify: Int = SelfCheck.UNKNOWN,
    val cloneBlockedChannels: Int = SelfCheck.UNKNOWN,
    val profiles: List<ProfileCheck> = emptyList(),
)

/**
 * The status query answer as plain data, so the report and the screens can be built and
 * tested without a Bundle. Defaults match what the Bundle getters return for missing keys.
 */
data class StatusSnapshot(
    /** system_server answered the self-check part of the query. */
    val answered: Boolean = false,
    /** Keyed by process: "android" (system framework) and "com.oplus.battery". */
    val hooks: Map<String, HookGroups> = emptyMap(),
    val configLoaded: Boolean = false,
    val manualCount: Int = 0,
    val autoAllow: Boolean = false,
    val fcmPackages: Int = SelfCheck.UNKNOWN,
    val gmsPolicy: Int = SelfCheck.UNKNOWN,
    val gmsBucket: Int = SelfCheck.UNKNOWN,
    val gmsDoze: Int = SelfCheck.UNKNOWN,
    val settings: List<String>? = null,
    val ignoreGmsUserSet: Boolean? = null,
    val fcmState: Int = SelfCheck.UNKNOWN,
    val fcmRemote: String? = null,
    val fcmStall: String? = null,
    val fcmSince: Long = 0,
    val fcmReconnects: Int = 0,
    val fcmOutages: Int = 0,
    val fcmLongestOutage: Long = 0,
    val fcmLastSeen: Long = 0,
    val fcmMonitorStart: Long = 0,
    /** Packages system_server lets through, in its order; null when it did not answer. */
    val apps: List<String>? = null,
    val appChecks: Map<String, AppCheck> = emptyMap(),
    val events: List<String>? = null,
    val pushEvents: List<String>? = null,
    val configDigest: String? = null,
    val scanState: Int = SelfCheck.UNKNOWN,
    val truncated: Boolean = false,
    val sampledAt: Long = 0L,
    val sampledElapsed: Long = 0L,
    val monitorId: Long = 0L,
    val inDoze: Boolean = false,
    val diagnosticEvents: List<DiagnosticEvent> = emptyList(),
) {
    fun hooks(process: String): HookGroups = hooks[process] ?: HookGroups(null, null, null)

    fun fcmVerdict(now: Long, language: ReportLanguage = ReportLanguage(java.util.Locale.SIMPLIFIED_CHINESE)): SelfCheck.Verdict = SelfCheck.forLanguage(language.locale.language).fcmConnection(
        fcmState, language.wire(fcmRemote), language.wire(fcmStall), fcmSince, fcmReconnects, fcmOutages, fcmLongestOutage,
        fcmLastSeen, fcmMonitorStart, now,
    )

    fun hasVpnContext(): Boolean =
        fcmRemote?.contains("VPN") == true || events?.any { it.contains("${SelfCheck.EVENT_NETWORK}：VPN") } == true

    companion object {
        val PROCESSES = listOf("android" to "系统框架", "com.oplus.battery" to "电池")

        private fun profiles(app: Bundle): List<ProfileCheck> = buildList {
            if (!app.containsKey(SelfCheck.APP_UID)) return@buildList
            add(ProfileCheck(
                0, app.getInt(SelfCheck.APP_NOTIFY, -1), app.getInt(SelfCheck.APP_BLOCKED_CHANNELS, -1),
                app.getLong(SelfCheck.APP_LAST_PUSH), app.getLong(SelfCheck.APP_PUSH_COUNT), app.getInt(SelfCheck.APP_UID),
            ))
            val data = app.getLongArray(SelfCheck.APP_PROFILES) ?: return@buildList
            for (i in 0..(data.size - 6) step 6) {
                add(ProfileCheck(data[i].toInt(), data[i+2].toInt(), data[i+3].toInt(), data[i+4], data[i+5], data[i+1].toInt()))
            }
        }

        private fun readEvents(status: Bundle): List<DiagnosticEvent> {
            val packed = status.getByteArray(SelfCheck.KEY_TRACE_PACKED)
            val lines = if (packed == null) status.getStringArrayList(SelfCheck.KEY_TRACE).orEmpty()
            else try {
                HookStatus.unpack(packed)
            } catch (_: java.io.IOException) {
                emptyList()
            }
            return lines.mapNotNull(DiagnosticEvent::decode)
        }

        fun from(status: Bundle): StatusSnapshot {
            val apps = status.getStringArrayList(SelfCheck.KEY_APPS)
            val checks = LinkedHashMap<String, AppCheck>()
            apps?.forEach { name ->
                val app = status.getBundle(SelfCheck.APP_PREFIX + name) ?: return@forEach
                checks[name] = AppCheck(
                    auto = app.getBoolean(SelfCheck.APP_AUTO),
                    notify = app.getInt(SelfCheck.APP_NOTIFY, SelfCheck.UNKNOWN),
                    blockedChannels = app.getInt(SelfCheck.APP_BLOCKED_CHANNELS, SelfCheck.UNKNOWN),
                    bucket = app.getInt(SelfCheck.APP_BUCKET, SelfCheck.UNKNOWN),
                    running = app.getBoolean(SelfCheck.APP_RUNNING),
                    stopped = app.getBoolean(SelfCheck.APP_STOPPED),
                    lastPush = app.getLong(SelfCheck.APP_LAST_PUSH),
                    pushCount = app.getLong(SelfCheck.APP_PUSH_COUNT),
                    cloneNotify = app.getInt(SelfCheck.APP_CLONE_NOTIFY, SelfCheck.UNKNOWN),
                    cloneBlockedChannels = app.getInt(SelfCheck.APP_CLONE_BLOCKED_CHANNELS, SelfCheck.UNKNOWN),
                    profiles = profiles(app),
                )
            }
            return StatusSnapshot(
                answered = status.containsKey(SelfCheck.KEY_CONFIG_LOADED),
                hooks = PROCESSES.associate { (process, _) ->
                    process to HookGroups(
                        status.getStringArrayList(process + HookStatus.ACTIVE_SUFFIX),
                        status.getStringArrayList(process + HookStatus.FAILED_SUFFIX),
                        status.getStringArrayList(process + HookStatus.SKIPPED_SUFFIX),
                    )
                },
                configLoaded = status.getBoolean(SelfCheck.KEY_CONFIG_LOADED),
                configDigest = status.getString(ConfigSnapshot.KEY_DIGEST),
                scanState = status.getInt(ConfigSnapshot.KEY_SCAN_STATE, SelfCheck.UNKNOWN),
                truncated = status.getBoolean(SelfCheck.KEY_TRUNCATED),
                sampledAt = status.getLong(SelfCheck.KEY_SAMPLED_AT),
                sampledElapsed = status.getLong(SelfCheck.KEY_ELAPSED),
                monitorId = status.getLong(SelfCheck.KEY_MONITOR_ID),
                inDoze = status.getBoolean(SelfCheck.KEY_IDLE),
                diagnosticEvents = readEvents(status),
                manualCount = status.getInt(SelfCheck.KEY_MANUAL_COUNT),
                autoAllow = status.getBoolean(SelfCheck.KEY_AUTO_ALLOW),
                fcmPackages = status.getInt(SelfCheck.KEY_FCM_PACKAGES, SelfCheck.UNKNOWN),
                gmsPolicy = status.getInt(SelfCheck.KEY_GMS_POLICY, SelfCheck.UNKNOWN),
                gmsBucket = status.getInt(SelfCheck.KEY_GMS_BUCKET, SelfCheck.UNKNOWN),
                gmsDoze = status.getInt(SelfCheck.KEY_GMS_DOZE, SelfCheck.UNKNOWN),
                settings = status.getStringArrayList(SelfCheck.KEY_SETTINGS),
                ignoreGmsUserSet = if (status.containsKey(HookStatus.KEY_IGNORE_GMS_USER_SET)) {
                    status.getBoolean(HookStatus.KEY_IGNORE_GMS_USER_SET)
                } else {
                    null
                },
                fcmState = status.getInt(SelfCheck.KEY_FCM_STATE, SelfCheck.UNKNOWN),
                fcmRemote = status.getString(SelfCheck.KEY_FCM_REMOTE),
                fcmStall = status.getString(SelfCheck.KEY_FCM_STALL),
                fcmSince = status.getLong(SelfCheck.KEY_FCM_SINCE),
                fcmReconnects = status.getInt(SelfCheck.KEY_FCM_RECONNECTS),
                fcmOutages = status.getInt(SelfCheck.KEY_FCM_OUTAGES),
                fcmLongestOutage = status.getLong(SelfCheck.KEY_FCM_LONGEST_OUTAGE),
                fcmLastSeen = status.getLong(SelfCheck.KEY_FCM_LAST_SEEN),
                fcmMonitorStart = status.getLong(SelfCheck.KEY_FCM_MONITOR_START),
                apps = apps,
                appChecks = checks,
                events = status.getStringArrayList(SelfCheck.KEY_EVENTS),
                pushEvents = status.getStringArrayList(SelfCheck.KEY_PUSH_EVENTS),
            )
        }
    }
}
