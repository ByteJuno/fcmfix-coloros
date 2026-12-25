package com.kooritea.fcmfix.ui

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.data.HistoryStore
import com.kooritea.fcmfix.ui.data.InstalledApp
import com.kooritea.fcmfix.ui.data.ModuleConfig
import com.kooritea.fcmfix.ui.model.DiagnosticEvent
import com.kooritea.fcmfix.ui.model.FirmwareHooks
import com.kooritea.fcmfix.ui.model.HookComparison
import com.kooritea.fcmfix.ui.model.LocalConfig
import com.kooritea.fcmfix.ui.model.ModuleInfo
import com.kooritea.fcmfix.ui.model.ReportEnv
import com.kooritea.fcmfix.ui.model.ReportLanguage
import com.kooritea.fcmfix.ui.model.StatusReport
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import com.kooritea.fcmfix.util.ConfigSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** Lives only in the preview APK. No access to installed apps, module preferences or services. */
internal class PreviewModel(app: Application) : AndroidViewModel(app), AppActions {
    private val data = SampleData()
    private val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
    private var language = ReportLanguage(app.resources.configuration.locales[0])
    private var config = data.config.copy(keepNotifications = true)
    private val build = "PLK110_17.0.0.105(CN01)"
    private val names = data.apps.associate { it.packageName to it.label }
    private val pushes = samplePushes()
    override val history = HistoryStore.inMemory()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    var state by mutableStateOf(screen())
        private set
    var exportState by mutableStateOf<ExportState>(ExportState.Idle)
        private set
    var notice by mutableStateOf<Int?>(null)

    init {
        viewModelScope.launch { history.record(checkNotNull(state.report).status) }
    }

    fun changeLanguage(next: ReportLanguage) {
        language = next
        state = screen()
    }

    private fun screen(): AppUiState {
        val base = data.healthySnapshot
        val allowed = data.apps.filter { config.allows(it.packageName, it.includeFcm) }
        val now = System.currentTimeMillis()
        val snapshot = base.copy(
            apps = allowed.map { it.packageName },
            appChecks = allowed.associate { app ->
                val check = base.appChecks[app.packageName] ?: data.check(null)
                app.packageName to check.copy(auto = config.allowsAutomatically(app.packageName, app.includeFcm))
            },
            manualCount = config.allowList.size, autoAllow = config.autoAllowFcm, configDigest = config.digest(),
            scanState = ConfigSnapshot.SCAN_READY, fcmPackages = data.apps.count { it.includeFcm },
            monitorId = 1L, diagnosticEvents = pushes, sampledAt = now, sampledElapsed = SystemClock.elapsedRealtime(),
        )
        val env = ReportEnv(
            ModuleInfo("LSPosed 1.10.2", 101, emptyList()), 36, build, version,
            LocalConfig(snapshot.manualCount, snapshot.autoAllow, snapshot.configDigest), now,
            { names[it] ?: it }, { language.relativeTime(it, now) }, language,
        )
        val captured = FirmwareHooks.capture(snapshot, env.sdkInt, build, "105", version)
        return AppUiState(
            config, data.apps, StatusReport.build(env, snapshot), versionName = version,
            comparison = captured?.let { HookComparison(null, it) }, canExport = true,
        )
    }

    private fun samplePushes(): List<DiagnosticEvent> {
        val elapsed = SystemClock.elapsedRealtime()
        val apps = data.config.allowList.toList()
        return List(72) { index ->
            val ago = ((71 - index) * 137L + 3) * 60_000L
            DiagnosticEvent(index + 1L, data.now - ago, elapsed - ago, "push", apps[(71 - index) % apps.size], 0, index % 3 == 0)
        }
    }

    override suspend fun recentTrace(): StatusSnapshot {
        // Repeated polls have identical IDs, so a trial observes just one delivery per app.
        val snapshot = checkNotNull(state.report).status
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val events = buildList {
            for (pkg in snapshot.apps.orEmpty()) {
                for (kind in listOf("push", "window", "service")) {
                    add(DiagnosticEvent(pushes.size + size + 1L, wall, elapsed, kind, pkg, 0))
                }
            }
        }
        return snapshot.copy(diagnosticEvents = events)
    }

    override fun refreshStatus() {
        if (state.refreshing) return
        state = state.copy(refreshing = true)
        viewModelScope.launch {
            delay(450)
            state = screen()
            history.record(checkNotNull(state.report).status)
        }
    }

    override fun scanApps() {
        state = state.copy(scanning = true)
        refreshStatus()
    }
    override fun rescan() = scanApps()
    private fun update(next: ModuleConfig) {
        config = next
        state = screen()
    }
    override fun setAllowed(target: InstalledApp, allowed: Boolean) =
        update(config.withAllowed(target.packageName, target.includeFcm, allowed))
    override fun setAutoAllow(enabled: Boolean) = update(config.copy(autoAllowFcm = enabled))
    override fun setKeepNotifications(enabled: Boolean) = update(config.copy(keepNotifications = enabled))
    override fun setIceBox(enabled: Boolean) = update(config.copy(iceBox = enabled))
    override fun setAdaptiveWifiHeartbeat(enabled: Boolean) = update(config.copy(adaptiveWifiHeartbeat = enabled))
    override fun allowAllFcm() {
        update(config.copy(allowList = config.allowList + data.apps.filter { it.includeFcm }.map { it.packageName }))
        message(language.text("已在预览中放行示例应用", "Sample apps allowed in this preview"))
    }

    override fun interceptDeviceAction(): Boolean {
        notice = R.string.preview_device
        return true
    }
    override fun requestScope(scopes: List<String>) { interceptDeviceAction() }
    override fun reconnectFcm() { interceptDeviceAction() }
    override fun message(text: String) { messages.tryEmit(text) }
    override fun copyText() = language.text("FCMFix 预览 · 示例数据", "FCMFix Preview · Sample data") +
        "\n" + state.report?.toText().orEmpty()
    override fun startExport() {
        val apps = state.report?.status?.apps.orEmpty()
        if (apps.isEmpty()) export(null)
        else exportState = ExportState.ChooseApp(apps.map { it to names.getValue(it) })
    }
    override fun export(packageName: String?) { exportState = ExportState.ChooseFormat(packageName) }
    override fun exportCompatibility() = showExportHint()
    fun dismissExport() { exportState = ExportState.Idle }
    fun showExportHint() {
        dismissExport()
        notice = R.string.preview_export
    }
}
