package com.kooritea.fcmfix.ui.model

import com.kooritea.fcmfix.util.SelfCheck
import com.kooritea.fcmfix.util.ConfigSnapshot
import com.kooritea.fcmfix.util.SelfCheck.EventKind
import com.kooritea.fcmfix.util.SelfCheck.Level
import com.kooritea.fcmfix.util.SelfCheck.Verdict
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The self-check is shown across three tabs; the copied text has all of them. */
enum class Page { OVERVIEW, APPS, EVENTS }

enum class RowKind { SECTION, CHECK, EVENT, NOTE }

sealed interface RowAction {
    data class RequestScope(val scopes: List<String>) : RowAction
    data class AppDetails(val packageName: String) : RowAction
    data object FcmDiagnostics : RowAction
    data object ReconnectFcm : RowAction
    data object Rescan : RowAction
}

data class Row(
    val kind: RowKind,
    val page: Page,
    /** INFO for sections, events and notes. */
    val level: Level,
    /** Section name, check name, or an event's time of day. */
    val title: String,
    val detail: String = "",
    val hint: String? = null,
    val action: RowAction? = null,
    /** Counted by the status summary as "needs attention". */
    val problem: Boolean = false,
    /** Extra lines only for the copied text. */
    val copyExtra: String? = null,
    /** App rows: shown with the app's icon. */
    val packageName: String? = null,
    val eventKind: EventKind? = null,
    val technical: Boolean = false,
)

/** LSPosed as the module app sees it. */
data class ModuleInfo(
    /** "LSPosed 1.10.2", or "LSPosed" when the framework could not be asked. */
    val framework: String,
    /** The libxposed API the module is built against. */
    val apiVersion: Int,
    /** Scopes FCMFix needs that are not ticked; null when the scope cannot be read. */
    val missingScopes: List<String>?,
)

/** The module app's own copy of the config, to compare with what system_server loaded. */
data class LocalConfig(val manualCount: Int, val autoAllow: Boolean, val digest: String? = null)

/** What the report needs besides the status answer. */
class ReportEnv(
    /** Null while LSPosed has not bound the service. */
    val module: ModuleInfo?,
    val sdkInt: Int,
    val display: String,
    val versionName: String,
    /** Null when the config cannot be read (service not bound). */
    val localConfig: LocalConfig?,
    val now: Long,
    val label: (String) -> String,
    /** DateUtils.getRelativeTimeSpanString on a device, e.g. "5 分钟前". */
    val relativeTime: (Long) -> String,
    val language: ReportLanguage = ReportLanguage(Locale.SIMPLIFIED_CHINESE),
)

/** The top of the status tab: the first problem, or the FCM connection when all is well. */
data class Summary(val level: Level, val title: String, val detail: String?, val footer: String?)

/** Notification, clone notification, and standby-bucket verdicts of an allowed app; level is the worst of them. */
class AppVerdict private constructor(
    val level: Level,
    val notify: Verdict,
    val bucket: Verdict?,
    val cloneNotify: Verdict?,
) {
    /** What the app row shows besides pushes, or null when all is well. */
    val text: String?
        get() = if (level == Level.OK) null else listOfNotNull(
            notify.text.takeIf { notify.level != Level.OK || bucket != null },
            cloneNotify?.takeIf { it.level != Level.OK }?.text,
            bucket?.text,
        ).joinToString(" · ")

    val hint: String?
        get() = listOfNotNull(notify, cloneNotify, bucket)
            .filter { it.hint != null }
            .minByOrNull { rank(it.level) }
            ?.hint

    /** Counted under "需要注意". */
    val attention: Boolean get() = level == Level.FAIL || level == Level.WARN

    companion object {
        fun of(app: AppCheck, language: ReportLanguage = ReportLanguage(Locale.SIMPLIFIED_CHINESE)): AppVerdict {
            val checks = SelfCheck.forLanguage(language.locale.language)
            val notify = checks.appNotify(app.notify, app.blockedChannels, app.auto)
            val cloneNotify = checks.cloneNotify(app.cloneNotify, app.cloneBlockedChannels, app.auto)
            val bucket = checks.appBucket(app.bucket)
            var level = notify.level
            if (cloneNotify != null && rank(cloneNotify.level) < rank(level)) level = cloneNotify.level
            if (bucket != null && rank(bucket.level) < rank(level)) level = bucket.level
            return AppVerdict(level, notify, bucket, cloneNotify)
        }

        internal fun rank(level: Level): Int = when (level) {
            Level.FAIL -> 0
            Level.WARN -> 1
            Level.UNKNOWN -> 2
            else -> 3
        }
    }
}

/**
 * Turns the self-check answer of the hooked processes into checklist rows. The status tab, the
 * app list and the copied text all use it, so they count the same problems.
 */
class StatusReport private constructor(
    private val env: ReportEnv,
    val status: StatusSnapshot,
    val rows: List<Row>,
) {
    val language: ReportLanguage get() = env.language
    private fun t(zh: String, en: String) = language.text(zh, en)

    val problems: List<Row> get() = rows.filter { it.problem }

    fun rows(page: Page): List<Row> = rows.filter { it.page == page }

    fun summary(): Summary {
        val problems = problems
        if (problems.isNotEmpty()) {
            val level = if (problems.any { it.level == Level.FAIL }) Level.FAIL else Level.WARN
            val title = if (problems.size == 1) t("有 1 项需要处理", "1 issue needs attention") else t("有 ${problems.size} 项需要处理", "${problems.size} issues need attention")
            val first = problems[0]
            return Summary(level, title, first.title + t("：", ": ") + first.detail.substringBefore('\n'), null)
        }
        if (!status.answered) return Summary(Level.UNKNOWN, t("系统框架没有响应", "The system framework did not respond"), null, null)
        val fcm = status.fcmVerdict(env.now, env.language).text.split("\n")
        val detail = when {
            fcm.size >= 3 -> "FCM " + fcm[0] + " · " + fcm[1] + "\n" + fcm[2]
            status.fcmState == SelfCheck.FCM_UNOBSERVABLE -> fcm.joinToString("\n")
            else -> null
        }
        return Summary(Level.OK, t("一切正常", "All checks passed"), detail, okFooter())
    }

    /** e.g. "LSPosed 1.10.2 · API 101 · 系统框架 14 项 · 电池 4 项". */
    private fun okFooter(): String? {
        val module = env.module ?: return null
        val parts = mutableListOf(module.framework + " · API " + module.apiVersion)
        for ((process, rawLabel) in StatusSnapshot.PROCESSES) {
            val label = processLabel(process, rawLabel, language)
            status.hooks(process).active?.let { parts += t("$label ${it.size} 项", "$label: ${it.size} hooks") }
        }
        return parts.joinToString(" · ")
    }

    fun toText(time: Date = Date(status.sampledAt.takeIf { it > 0 } ?: env.now)): String {
        val text = StringBuilder(t("FCMFix 自查 ", "FCMFix self-check "))
            .append(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(time))
        for (row in rows) {
            when (row.kind) {
                RowKind.SECTION -> text.append("\n\n【").append(row.title).append("】")
                RowKind.EVENT -> text.append('\n').append(row.title).append(' ').append(row.detail)
                RowKind.NOTE -> text.append("\n• ").append(row.detail)
                RowKind.CHECK -> {
                    text.append('\n').append(markOf(row.level)).append(' ').append(row.title).append(t("：", ": "))
                        .append(row.detail.replace("\n", t("；", "; ")))
                    row.hint?.let { text.append("\n  → ").append(it.replace("\n", "\n  → ")) }
                    row.copyExtra?.let { text.append("\n  ").append(it) }
                }
            }
        }
        return text.toString()
    }

    companion object {
        fun build(env: ReportEnv, status: StatusSnapshot): StatusReport =
            StatusReport(env, status, Builder(env, status).build())

        fun processLabel(process: String, fallback: String, language: ReportLanguage): String =
            if (language.chinese) fallback else if (process == "android") "System Framework" else "Battery"

        fun markOf(level: Level): String = when (level) {
            Level.OK -> "✓"
            Level.WARN -> "!"
            Level.FAIL -> "✗"
            Level.UNKNOWN -> "?"
            else -> "•"
        }

        /** "10-09" → "10 月 9 日". */
        fun dayLabel(monthDay: String, language: ReportLanguage = ReportLanguage(Locale.SIMPLIFIED_CHINESE)): String = try {
            val month = monthDay.substring(0, 2).toInt()
            val day = monthDay.substring(3, 5).toInt()
            if (language.chinese) "$month 月 $day 日"
            else java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.SHORT, language.locale) + " " + day
        } catch (e: RuntimeException) {
            monthDay
        }
    }

    private class Builder(private val env: ReportEnv, private val status: StatusSnapshot) {
        private val language = env.language
        private fun t(zh: String, en: String) = language.text(zh, en)
        private val checks = SelfCheck.forLanguage(language.locale.language)
        private val rows = ArrayList<Row>()
        private var page = Page.OVERVIEW

        fun build(): List<Row> {
            section(t("模块", "Module"))
            val module = env.module
            if (module == null) {
                add(Level.FAIL, "LSPosed", t("模块未激活", "Module inactive"), t("在 LSPosed 中启用 FCMFix，勾选系统框架和电池后重启手机", "Enable FCMFix in LSPosed, select System Framework and Battery, then reboot."))
            } else {
                add(Level.OK, "LSPosed", t("已激活 · ", "Active · ") + module.framework, null)
                addScopeRow(module)
            }
            if (env.sdkInt < 34) {
                add(Level.UNKNOWN, t("系统检查", "System checks"), t("需要 Android 14 及以上", "Requires Android 14 or later"), null)
            } else {
                for ((process, label) in StatusSnapshot.PROCESSES) addHookRow(process, processLabel(process, label, language))
            }
            if (status.answered) addConfigRows()

            section(t("Google 服务", "Google services"))
            if (status.answered) {
                addFcmRow()
                add(t("GMS 联网策略", "GMS network policy"), checks.gmsPolicy(status.gmsPolicy))
                add(t("GMS 待机分组", "GMS standby bucket"), checks.gmsBucket(status.gmsBucket))
                add(t("GMS 电池优化白名单", "GMS battery optimization allowlist"), checks.gmsDoze(status.gmsDoze))
            }
            add(
                Level.INFO, "FCM Diagnostics", t("点击打开 GMS 自带的诊断页，看是否为 connected。亮屏时也一直 disconnected 通常是网络问题（DNS 被污染或 5228 端口被封），模块无法解决", "Open the GMS diagnostics page and check whether it says connected. If it stays disconnected while the screen is on, the network may have DNS or port 5228 restrictions. The module cannot fix these."),
                null, RowAction.FcmDiagnostics, problem = false,
            )

            if (!status.answered) return rows
            section(t("系统信息（反馈问题时附上）", "System information (include in reports)"), technical = true)
            val info = StringBuilder()
                .append("FCMFix ").append(env.versionName)
                .append("\nsdk=").append(env.sdkInt)
                .append("\ndisplay=").append(env.display)
            status.settings?.forEach { info.append('\n').append(it) }
            status.ignoreGmsUserSet?.let { info.append("\nIgnoreGmsUserSet=").append(it) }
            add(Level.INFO, t("版本与系统设置", "Version and system settings"), info.toString(), null)
            rows[rows.lastIndex] = rows.last().copy(technical = true)

            page = Page.APPS
            addAppRows()
            page = Page.EVENTS
            addEventRows()
            return rows
        }

        private fun section(title: String, technical: Boolean = false) {
            rows += Row(RowKind.SECTION, page, Level.INFO, title, technical = technical)
        }

        private fun note(text: String) {
            rows += Row(RowKind.NOTE, page, Level.INFO, "", text)
        }

        private fun add(
            level: Level, title: String, detail: String, hint: String?, action: RowAction? = null,
            problem: Boolean = level == Level.FAIL || level == Level.WARN, copyExtra: String? = null,
        ) {
            rows += Row(RowKind.CHECK, page, level, title, detail, hint, action, problem, copyExtra)
        }

        private fun add(title: String, verdict: Verdict) = add(verdict.level, title, verdict.text, verdict.hint)

        private fun addFcmRow() {
            val verdict = status.fcmVerdict(env.now, env.language)
            val action = if (verdict.level == Level.WARN && env.sdkInt >= 34) RowAction.ReconnectFcm else null
            val hints = mutableListOf<String>()
            verdict.hint?.let { hints += it }
            if (action != null) {
                hints += t("点击此处可请求 GMS 立即重连 FCM", "Tap here to ask GMS to reconnect FCM now.")
            }
            if (verdict.level == Level.WARN && status.hasVpnContext()) {
                hints += t(
                    "检测到曾使用 VPN/代理：请确认代理应用本身已允许完全后台运行并关闭电池优化，且未丢弃 GMS 长连接",
                    "VPN/proxy detected: make sure the proxy app allows unrestricted background activity with battery optimization off and does not drop GMS connections.",
                )
            }
            add(
                verdict.level,
                t("FCM 连接（系统框架检测）", "FCM connection (system check)"),
                verdict.text,
                hints.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                action = action,
            )
        }

        private fun addScopeRow(module: ModuleInfo) {
            val missing = module.missingScopes
            when {
                missing == null -> add(Level.UNKNOWN, t("作用域", "Scope"), t("无法读取", "Unavailable"), null)
                missing.isEmpty() -> add(Level.OK, t("作用域", "Scope"), t("系统框架、电池", "System Framework, Battery"), null)
                else -> {
                    val labels = missing.map { if (it == "system") t("系统框架", "System Framework") else t("电池", "Battery") }
                    add(
                        Level.FAIL, t("作用域", "Scope"), t("缺少", "Missing: ") + labels.joinToString(t("、", ", ")),
                        t("点击向 LSPosed 申请添加，确认后重启手机", "Tap to request these scopes in LSPosed, confirm, then reboot."), RowAction.RequestScope(missing), problem = true,
                    )
                }
            }
        }

        private fun addHookRow(process: String, label: String) {
            val (active, failed, skipped) = status.hooks(process)
            val skippedSummary = if (skipped.isNullOrEmpty()) "" else t("，${skipped.size} 项不适用", ", ${skipped.size} not applicable")
            var copyExtra: String? = null
            if (!active.isNullOrEmpty()) copyExtra = t("生效：", "Active: ") + active.joinToString(t("、", ", "))
            if (!skipped.isNullOrEmpty()) {
                copyExtra = (if (copyExtra == null) "" else copyExtra + "\n") + t("不适用：", "Not applicable: ") + skipped.joinToString(t("；", "; ")) { language.wire(it).orEmpty() }
            }
            val title = "$label Hook"
            when {
                active == null || failed == null -> add(
                    Level.FAIL, title, t("未加载", "Not loaded"), t("确认已勾选${label}作用域，并在勾选后重启过手机", "Select $label in LSPosed and reboot after selecting it."), copyExtra = copyExtra,
                )
                failed.isNotEmpty() -> add(
                    Level.WARN, title,
                    t("${active.size} 项生效$skippedSummary，${failed.size} 项失配\n", "${active.size} active$skippedSummary, ${failed.size} incompatible\n") + failed.joinToString("\n") { language.wire(it).orEmpty() },
                    t("失配的项目与当前固件不匹配，请导出完整报告反馈", "These hooks do not match this firmware. Export a full report."), copyExtra = copyExtra,
                )
                else -> add(Level.OK, title, t("${active.size} 项生效$skippedSummary", "${active.size} active$skippedSummary"), null, copyExtra = copyExtra)
            }
        }

        private fun addConfigRows() {
            env.localConfig?.let { local ->
                val basic = checks.configSync(
                    status.configLoaded, status.manualCount, status.autoAllow, local.manualCount, local.autoAllow,
                )
                val verdict = when {
                    basic.level != Level.OK -> basic
                    status.configDigest == null || local.digest == null -> Verdict(
                        Level.INFO, t("仅核对了手动放行数量和自动开关", "Only the manual count and auto-allow switch were checked"),
                        t("更新模块并重启后可核对完整配置", "Update and reboot to verify all settings."),
                    )
                    status.configDigest != local.digest -> Verdict(
                        Level.WARN, t("放行名单、排除名单或选项尚未同步", "App lists or options are out of sync"),
                        t("稍后刷新，若持续不一致请重新保存配置", "Refresh shortly. Save the configuration again if this persists."),
                    )
                    else -> basic
                }
                add(t("配置同步", "Configuration sync"), verdict)
            }
            if (status.autoAllow) {
                val failed = status.scanState == ConfigSnapshot.SCAN_FAILED
                val running = status.scanState == ConfigSnapshot.SCAN_RUNNING
                val known = status.fcmPackages >= 0
                val action = if (env.sdkInt >= 34 && status.scanState >= 0 && !running) RowAction.Rescan else null
                val detail = when {
                    failed -> t("扫描失败", "App scan failed")
                    running -> t("正在扫描或等待重试", "Scanning or waiting to retry")
                    !known -> t("尚未完成应用扫描", "App scan pending")
                    else -> t("已识别 ${status.fcmPackages} 个 FCM 应用", "${status.fcmPackages} FCM apps detected")
                } + if (known && (failed || running)) t("，沿用上次结果", ". Using previous results.") else ""
                val hint = if (action != null) t("点此重新扫描", "Tap to rescan apps.")
                    else if (!known || running) t("稍后刷新查看结果", "Refresh shortly to check progress.") else null
                add(if (failed) Level.WARN else Level.INFO, t("自动放行", "Automatic allow"), detail, hint, action)
            }
        }

        /** Problems first, each group by the most recent push. */
        private fun addAppRows() {
            val apps = status.apps ?: return
            if (status.truncated) note(t("自查仅显示前 ${apps.size} 个应用，其他应用仍按配置放行", "Showing the first ${apps.size} apps. Other apps still follow the allowlist."))
            section(t("放行的应用（${apps.size}）", "Allowed apps (${apps.size})"))
            if (apps.isEmpty()) {
                add(Level.WARN, t("还没有放行任何应用", "No apps allowed yet"), t("在“应用”页放行需要推送的应用，或开启“自动放行包含 FCM 的应用”", "Allow apps on the Apps tab, or enable automatic allow for FCM apps."), null)
                return
            }
            val attention = ArrayList<Pair<Row, Long>>()
            val normal = ArrayList<Pair<Row, Long>>()
            for (name in apps) {
                val app = status.appChecks[name] ?: continue
                val verdict = AppVerdict.of(app, language)
                var label = env.label(name)
                if (app.auto) label += t("（自动）", " (auto)")
                fun attempts(last: Long, count: Long) = if (last == 0L) t("开机以来未观察到投递", "No delivery attempts observed since boot")
                    else t("${env.relativeTime(last)}检测到 GMS 发起投递 · 开机以来 $count 次", "GMS delivery attempt ${env.relativeTime(last)} · $count since boot")
                val pushes = attempts(app.lastPush, app.pushCount)
                val process = when {
                    app.running -> t("运行中", "Running")
                    app.stopped -> t("已停止，推送时由模块拉起", "Stopped; the module wakes it for a push")
                    else -> t("未运行", "Not running")
                }
                val detail = buildString {
                    verdict.text?.let { appendLine(it) }
                    if (app.profiles.size > 1) append(t("主应用 · ", "Primary · "))
                    append(pushes).append(" · ").append(process)
                    for (profile in app.profiles.drop(1)) {
                        append(t("\n分身 #", "\nClone #")).append(profile.user).append(" · ")
                        append(attempts(profile.lastPush, profile.pushCount))
                    }
                }
                // Only a fully disabled app counts in the summary; a muted channel is often deliberate.
                val row = Row(
                    RowKind.CHECK, page, verdict.level, label, detail, verdict.hint, RowAction.AppDetails(name),
                    problem = verdict.level == Level.FAIL, packageName = name,
                )
                (if (verdict.attention) attention else normal) += row to app.lastPush
            }
            val order = compareBy<Pair<Row, Long>> { AppVerdict.rank(it.first.level) }.thenByDescending { it.second }
            if (attention.isNotEmpty()) {
                section(t("需要注意（${attention.size}）", "Needs attention (${attention.size})"))
                rows += attention.sortedWith(order).map { it.first }
            }
            if (normal.isNotEmpty()) {
                section(t("正常（${normal.size}）", "Normal (${normal.size})"))
                rows += normal.sortedWith(order).map { it.first }
            }
            note(t("记录的是 GMS 发起的投递。应用处理结果和通知显示情况需另行确认。", "Counts reflect GMS delivery attempts. Check app processing and notification display separately."))
        }

        /** One row per event, newest first, under a section for each day. */
        private fun addEventRows() {
            val events = status.events ?: return
            section(t("最近事件（开机以来，最新在上）", "Recent events (since boot, newest first)"))
            val timeline = SelfCheck.mergeEvents(events, status.pushEvents)
            if (timeline.lines.isEmpty()) {
                note(t("熄屏、深度 Doze、网络切换、FCM 连接变化和收到推送会记录在这里", "Screen state, deep Doze, network changes, FCM connections and pushes appear here."))
                return
            }
            note(t("FCM 断线前后的熄屏、深度 Doze 和网络切换可用于关联排查，但不能单独确定原因。“重连”只表示两次采样看到的连接不同，不能证明中间没有断线或推送延迟；设备休眠时不采样", "Screen state, deep Doze and network changes help correlate events, but do not prove the cause. “Reconnected” means two samples saw different connections; there may have been a disconnection or push delay in between. Sampling pauses while the device sleeps."))
            var day: String? = null
            for (line in timeline.lines) {
                val timeEnd = line.indexOf(' ', startIndex = 6)
                val stamped = (timeEnd == 14 || timeEnd == 18) && line[5] == ' '
                val lineDay = if (stamped) line.substring(0, 5) else ""
                if (lineDay != day) {
                    day = lineDay
                    section(if (stamped) dayLabel(lineDay, language) else t("其他", "Other"))
                }
                val text = if (stamped) line.substring(timeEnd + 1) else line
                rows += Row(
                    RowKind.EVENT, page, Level.INFO, if (stamped) line.substring(6, timeEnd) else "", language.wire(text).orEmpty(),
                    eventKind = SelfCheck.eventKind(text),
                )
            }
            timeline.notes.forEach {
                val translated = it.replace("连接、网络、亮灭屏和 Doze 事件", "Connection, network, screen and Doze events")
                    .replace("推送记录", "Push history")
                note(if (language.chinese) it else language.wire(translated).orEmpty())
            }
        }
    }
}
