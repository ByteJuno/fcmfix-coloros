package com.kooritea.fcmfix.ui.model

/** Builds a fresh summary from a closed set of fields. No log, raw event or localized app label is an input. */
internal object PublicReport {
    private val releaseVersion = Regex("""[0-9]{1,3}([.][0-9]{1,3}){1,2}(-rc[0-9]{1,3})?""")
    private val colorOsBuild = Regex("""[A-Z]{2,4}[0-9]{3,4}[_ ]1[6-9][.][0-9]{1,2}[.][0-9]{1,2}[.][0-9]{1,4}(\([A-Z]{2}[0-9]{2}\)| [A-Z]{2}[0-9]{2})?""")
    private val eventKinds = setOf(
        "push", "window", "extend", "service", "screen_on", "screen_off", "doze_enter", "doze_exit",
        "network", "online", "reconnect", "unobservable", "gap", "stall", "down",
    )

    private fun buildLabel(sdk: Int, display: String, module: String): String = buildString {
        append("SDK $sdk")
        if (display.matches(colorOsBuild)) append(" · $display")
        if (module.matches(releaseVersion)) append(" · FCMFix $module")
    }

    private fun FirmwareHooks.label() = buildLabel(sdk, display, module)

    fun compatibility(comparison: HookComparison, language: ReportLanguage): String = buildString {
        val previous = comparison.previous
        val current = comparison.current
        appendLine(language.text("FCMFix 固件兼容性", "FCMFix firmware compatibility"))
        previous?.let { appendLine(language.text("更新前", "Previous") + " · " + it.label()) }
        appendLine(language.text("当前", "Current") + " · " + current.label())
        if (comparison.moduleChanged) {
            appendLine(language.text("模块版本也有变化，可能影响对比结果。", "The module version also changed and may affect the comparison."))
        }
        if (previous == null) {
            appendLine(language.text("已记录当前固件，等待下次系统更新。", "Baseline recorded for the next system update."))
        } else {
            appendLine(language.text("新增失配", "New failures") + " = ${comparison.newFailures.size}")
            appendLine(language.text("已恢复", "Recovered") + " = ${comparison.recovered.size}")
        }
        appendLine(language.text("当前失配", "Current failures") + " = ${comparison.failures.size}")
        for (key in comparison.failures) {
            val marker = if (key in comparison.newFailures) language.text("新增", "New") else language.text("失配", "Failed")
            appendLine("[$marker] ${key.label(language)} · ${key.impact.describe(language)}")
        }
        appendLine()
        appendLine(language.text("Hook 安装结果（— 表示未报告）", "Hook installation (— means unreported)"))
        for (key in current.results.keys + previous?.results.orEmpty().keys) {
            val before = if (previous == null) "" else (previous.results[key]?.name ?: "—") + " → "
            appendLine("${key.label(language)} · $before${current.results[key]?.name ?: "—"}")
        }
    }

    fun summary(
        status: StatusSnapshot, packageName: String?, versionName: String, sdk: Int, display: String,
        language: ReportLanguage, comparison: HookComparison? = null,
    ): String = buildString {
        appendLine(language.text("FCMFix 脱敏摘要", "FCMFix public summary"))
        appendLine(buildLabel(sdk, display, versionName))
        appendLine(language.text(
            "应用、用户空间、UID 和默认网络的代号仅在本报告中有效。时间为采样前的秒数。",
            "App, profile, UID and default network aliases apply only to this report. Times are seconds before the sample.",
        ))
        appendLine("answered=${status.answered} truncated=${status.truncated}")
        for ((process, label) in StatusSnapshot.PROCESSES) {
            val group = status.hooks(process)
            append(StatusReport.processLabel(process, label, language))
            append(" active=${group.active?.size ?: "?"} failed=${group.failed?.size ?: "?"}")
            appendLine(" skipped=${group.skipped?.size ?: "?"}")
            for (line in group.failed.orEmpty()) {
                val key = HookKey(process, line.substringBefore(':').trim())
                appendLine("  ${key.label(language)} · ${key.impact.describe(language)}")
            }
        }
        if (!status.answered) {
            appendLine(language.text("系统框架未响应，应用和连接状态未知。", "No system framework response. App and connection status are unknown."))
            return@buildString
        }
        appendLine("config=${status.configLoaded} manual=${status.manualCount} auto=${status.autoAllow} scan=${status.scanState}")
        appendLine("GMS policy=${status.gmsPolicy} bucket=${status.gmsBucket} dozeAllow=${status.gmsDoze}")
        appendLine("FCM state=${status.fcmState} stalled=${status.fcmStall != null} vpnContext=${status.hasVpnContext()}")
        appendLine("reconnects=${status.fcmReconnects} outages=${status.fcmOutages} longestGapMs=${status.fcmLongestOutage}")
        if (comparison?.previous != null) {
            appendLine(language.text("上次固件", "Previous firmware") + " · " + comparison.previous.label())
            appendLine("newFailures=${comparison.newFailures.size} recovered=${comparison.recovered.size} moduleChanged=${comparison.moduleChanged}")
            for (key in comparison.newFailures) appendLine("  + ${key.label(language)}")
        }
        appendLine()
        appendLine(language.text(
            "push 表示检测到 GMS 发起投递。window、extend 和 service 分别表示保护窗口开启、续期和服务启动请求。",
            "push records a GMS delivery attempt. window, extend and service mark a protection window, its renewal and a service launch request.",
        ))
        val aliases = Aliases()
        val apps = if (packageName == null) status.appChecks.keys else listOf(packageName)
        if (packageName != null) appendLine("target=${aliases.app(packageName)}")
        for (pkg in apps) {
            val app = status.appChecks[pkg]
            append(aliases.app(pkg))
            if (app == null) {
                appendLine(" status=?")
                continue
            }
            appendLine(" auto=${app.auto} bucket=${app.bucket} running=${app.running} stopped=${app.stopped}")
            val profiles = app.profiles.ifEmpty {
                listOf(ProfileCheck(0, app.notify, app.blockedChannels, app.lastPush, app.pushCount))
            }
            for (profile in profiles) {
                append("  ${aliases.profile(profile.user)} uid=${aliases.uid(profile.uid)} notify=${profile.notify}")
                append(" blockedChannels=${profile.blockedChannels} attempts=${profile.pushCount}")
                appendLine(" lastAgoSec=${secondsAgo(status.sampledAt, profile.lastPush)}")
            }
        }
        val events = status.diagnosticEvents.filter {
            it.kind in eventKinds && (packageName == null || it.pkg.isEmpty() || it.pkg == packageName)
        }.takeLast(120)
        appendLine()
        appendLine(language.text("最近事件", "Recent events") + " (${events.size})")
        for (event in events) {
            append("agoSec=${secondsAgo(status.sampledElapsed, event.elapsed)} ${event.kind}")
            if (event.pkg.isNotEmpty()) {
                val profile = status.appChecks[event.pkg]?.profiles?.firstOrNull { it.user == event.user }
                append(" ${aliases.app(event.pkg)} ${aliases.profile(event.user)} uid=${aliases.uid(profile?.uid ?: -1)}")
            }
            append(" defaultNet=${aliases.network(event.netId)} screenOff=${event.screenOff}")
            if (event.kind == "gap") append(" durationMs=${event.duration}")
            appendLine()
        }
    }

    private fun secondsAgo(sample: Long, time: Long): String =
        if (time > 0 && sample >= time) ((sample - time) / 1000L).toString() else "?"

    /** Separate namespaces let two packages share a UID and a package span several Android users. */
    private class Aliases {
        private val packages = mutableMapOf<String, String>()
        private val profiles = mutableMapOf<Int, String>()
        private val uids = mutableMapOf<Int, String>()
        private val networks = mutableMapOf<Int, String>()

        fun app(pkg: String) = packages.getOrPut(pkg) { "App${packages.size + 1}" }
        fun profile(id: Int): String = when {
            id == 0 -> "primary"
            id < 0 -> "?"
            else -> profiles.getOrPut(id) { "profile${profiles.size + 1}" }
        }
        fun uid(id: Int) = if (id < 0) "?" else uids.getOrPut(id) { "U${uids.size + 1}" }
        fun network(id: Int) = if (id < 0) "?" else networks.getOrPut(id) { "N${networks.size + 1}" }
    }
}
