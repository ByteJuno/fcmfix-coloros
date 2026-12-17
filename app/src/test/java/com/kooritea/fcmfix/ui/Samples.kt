package com.kooritea.fcmfix.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.kooritea.fcmfix.ui.data.IconSource
import com.kooritea.fcmfix.ui.model.LocalConfig
import com.kooritea.fcmfix.ui.model.ModuleInfo
import com.kooritea.fcmfix.ui.model.ReportEnv
import com.kooritea.fcmfix.ui.model.StatusReport
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import com.kooritea.fcmfix.ui.model.ReportLanguage
import org.robolectric.RuntimeEnvironment
import com.kooritea.fcmfix.util.SelfCheck

/** States for the UI tests: a healthy phone, one with problems, and LSPosed still connecting. */
object Samples {
    private val data = SampleData()
    val now = data.now
    private const val MINUTE = 60_000L

    fun relativeTime(time: Long): String {
        return language().relativeTime(time, now)
    }

    private fun language() = ReportLanguage(RuntimeEnvironment.getApplication().resources.configuration.locales[0])

    @Composable
    fun Provide(content: @Composable () -> Unit) {
        CompositionLocalProvider(
            LocalRelativeTime provides ::relativeTime,
            LocalIconSource provides IconSource.None,
            content = content,
        )
    }

    val apps = data.apps
    val config = data.config
    private val allowed = config.allowList
    private val healthySnapshot = data.healthySnapshot
    private val hooks = healthySnapshot.hooks

    private val problemSnapshot = healthySnapshot.copy(
        hooks = hooks + ("android" to hooks.getValue("android").copy(failed = listOf("OplusGoogleServiceFix#weakSignal: no method"))),
        gmsBucket = 45,
        fcmState = SelfCheck.FCM_CONNECTED,
        fcmStall = "约 42 分钟没有收到任何数据（不计休眠时间）",
        fcmOutages = 2, fcmLongestOutage = 18 * MINUTE,
        appChecks = healthySnapshot.appChecks + mapOf(
            "com.discord" to data.check(47, notify = 0, count = 3),
            "com.google.android.gm" to data.check(130, blocked = 2, count = 5),
        ),
    )

    private val module = ModuleInfo("LSPosed 1.10.2", 101, emptyList())

    private fun report(status: StatusSnapshot, module: ModuleInfo? = this.module) = StatusReport.build(
        ReportEnv(module, 36, "PLK110_17.0.0.105(CN01)", "13.2", LocalConfig(allowed.size, false), now, { name ->
            apps.firstOrNull { it.packageName == name }?.label ?: name
        }, ::relativeTime, language()),
        status,
    )

    fun healthy() = AppUiState(
        config, apps, report(healthySnapshot), versionName = "13.2",
    )

    fun problems() = AppUiState(
        config, apps,
        report(problemSnapshot, module.copy(missingScopes = listOf("com.oplus.battery"))), versionName = "13.2",
    )

    fun inactive() = AppUiState(null, apps, report(StatusSnapshot(), null), versionName = "13.2")

    fun loading() = AppUiState(null, null, null, versionName = "13.2", connecting = true)
}
