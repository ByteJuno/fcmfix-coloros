package com.kooritea.fcmfix.ui

import com.kooritea.fcmfix.R
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.content.Context
import com.kooritea.fcmfix.ui.data.AppLanguage
import com.kooritea.fcmfix.ui.model.ReportLanguage
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kooritea.fcmfix.ui.data.AppIcons
import com.kooritea.fcmfix.ui.data.ConfigSaver
import com.kooritea.fcmfix.ui.data.ConfigStore
import com.kooritea.fcmfix.ui.data.InstalledApp
import com.kooritea.fcmfix.ui.data.InstalledApps
import com.kooritea.fcmfix.ui.data.ModuleConfig
import com.kooritea.fcmfix.ui.data.ModuleConnection
import com.kooritea.fcmfix.ui.data.ReportExporter
import com.kooritea.fcmfix.ui.data.HistoryStore
import com.kooritea.fcmfix.ui.data.HookHistory
import com.kooritea.fcmfix.ui.model.HookComparison
import com.kooritea.fcmfix.ui.data.StatusQuery
import com.kooritea.fcmfix.ui.model.LocalConfig
import com.kooritea.fcmfix.ui.model.ReportEnv
import com.kooritea.fcmfix.ui.model.StatusReport
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import com.kooritea.fcmfix.util.HookStatus
import com.kooritea.fcmfix.util.SelfCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

sealed interface ExportState {
    data object Idle : ExportState

    /** The report can include one app's notification state and logs; offer the allowed apps. */
    data class ChooseApp(val apps: List<Pair<String, String>>) : ExportState
    data class ChooseFormat(val packageName: String?) : ExportState

    data object Running : ExportState

    data class Failed(val message: String, val full: Boolean) : ExportState

    data class Done(val file: File, val full: Boolean) : ExportState
}

/**
 * State of the module app: LSPosed binding, the config in LSPosed's remote preferences, the
 * installed apps, and the self-check answered by the hooked system_server and Battery.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application), AppActions {
    private val app: Context get() = AppLanguage.wrap(getApplication<Application>())
    private val languageTag = MutableStateFlow(app.resources.configuration.locales[0].toLanguageTag())

    fun onLanguageChanged(tag: String) {
        languageTag.value = tag
    }

    val connection: StateFlow<ModuleConnection.State> = ModuleConnection.state
    override val history = HistoryStore(app)
    private val statusLock = Mutex()
    private val mutableCompatibility = MutableStateFlow<HookComparison?>(null)
    val compatibility = mutableCompatibility.asStateFlow()
    private val mutableCooldown = MutableStateFlow(0)
    val cooldown = mutableCooldown.asStateFlow()

    private val mutableConfig = MutableStateFlow<ModuleConfig?>(null)

    /** Null until read from LSPosed, and while the module is not active. */
    val config: StateFlow<ModuleConfig?> = mutableConfig.asStateFlow()

    private val mutableApps = MutableStateFlow<List<InstalledApp>?>(null)

    /** Null while scanning; allowed apps first, in the order of the last scan. */
    val apps: StateFlow<List<InstalledApp>?> = mutableApps.asStateFlow()

    /**
     * The last status answer with the config as it was when the answer came: comparing it
     * with a config changed since would report a sync problem that is not there.
     */
    private data class Answer(val snapshot: StatusSnapshot, val local: LocalConfig?)

    private val answer = MutableStateFlow<Answer?>(null)

    /** Null until the first status query returns. */
    val report: StateFlow<StatusReport?> = combine(answer, connection, mutableApps) { answer, connection, apps ->
        Triple(answer, connection, apps)
    }.combine(languageTag) { data, _ -> data }.mapLatest { (answer, connection, apps) ->
        answer?.let { buildReport(it, connection, apps) }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val mutableRefreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = mutableRefreshing.asStateFlow()

    private val mutableScanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = mutableScanning.asStateFlow()

    private val messageChannel = Channel<String>(Channel.BUFFERED)

    /** Short confirmations and errors for the snackbar. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val mutableConfigError = MutableStateFlow<String?>(null)

    /** A failed config write, shown in a dialog. */
    val configError: StateFlow<String?> = mutableConfigError.asStateFlow()

    private val mutableExport = MutableStateFlow<ExportState>(ExportState.Idle)
    val export: StateFlow<ExportState> = mutableExport.asStateFlow()
    private var lastReport: File? = null

    private val mutableAppListUnreadable = MutableStateFlow(false)

    /** One app or none: the app-list permission was denied. */
    val appListUnreadable: StateFlow<Boolean> = mutableAppListUnreadable.asStateFlow()

    val icons = AppIcons(app.packageManager, (56 * app.resources.displayMetrics.density).roundToInt())

    /** BuildConfig is not generated for this module. */
    val versionName: String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
    } catch (e: PackageManager.NameNotFoundException) {
        "?"
    }

    private var refreshJob: Job? = null
    private var delayedRefresh: Job? = null
    private val configSaver = ConfigSaver(
        scope = viewModelScope,
        persist = { next ->
            val service = (connection.value as? ModuleConnection.State.Bound)?.service
                ?: throw IllegalStateException(app.getString(R.string.config_inactive))
            ConfigStore.save(app, service, next)
        },
        onSaved = { _, live ->
            if (!live) message(app.getString(R.string.config_saved_reboot))
            refreshSoon()
        },
        onError = { rollback, e ->
            Log.e(TAG, "updateConfig", e)
            if (rollback != null) mutableConfig.value = rollback
            mutableConfigError.value = e.message ?: e.toString()
        },
    )

    init {
        ModuleConnection.start()
        viewModelScope.launch {
            connection.collect { state ->
                when (state) {
                    is ModuleConnection.State.Bound -> {
                        val loaded = withContext(Dispatchers.IO) { loadConfig(state.service) }
                        configSaver.reset(loaded)
                        mutableConfig.value = loaded
                        // The answer so far was compared with no config; ask again.
                        refreshJob?.join()
                        refreshStatus()
                    }
                    ModuleConnection.State.Missing -> {
                        configSaver.reset(null)
                        mutableConfig.value = null
                    }
                    ModuleConnection.State.Connecting -> Unit
                }
            }
        }
        scanApps()
    }

    private fun loadConfig(service: XposedService): ModuleConfig? = try {
        ConfigStore.load(service)
    } catch (e: Throwable) {
        Log.e(TAG, "loadConfig", e)
        null
    }

    /** The report and the history share one sample. A concurrent export queues a new sample. */
    private suspend fun collectStatus(): Answer = statusLock.withLock {
        val bundle = try {
            StatusQuery.query(app)
        } catch (e: RuntimeException) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Self-check unavailable", e)
            android.os.Bundle()
        }
        val config = configSaver.committed ?: mutableConfig.value
        val next = withContext(Dispatchers.Default) {
            Answer(StatusSnapshot.from(bundle), config?.let { LocalConfig(it.allowList.size, it.autoAllowFcm, it.digest()) })
        }
        answer.value = next
        history.record(next.snapshot)
        mutableCompatibility.value = HookHistory.record(app, next.snapshot, versionName)
        next
    }

    /** Called on every resume: pushes may have arrived, or a setting was changed elsewhere. */
    override fun refreshStatus() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            mutableRefreshing.value = true
            try {
                collectStatus()
            } finally {
                mutableRefreshing.value = false
            }
        }
    }

    /** After a config change, once system_server has had a moment to reload it. */
    private fun refreshSoon() {
        delayedRefresh?.cancel()
        delayedRefresh = viewModelScope.launch {
            delay(800)
            refreshJob?.join()
            refreshStatus()
        }
    }

    override fun scanApps() {
        if (mutableScanning.value) return
        mutableScanning.value = true
        viewModelScope.launch {
            try {
                val scanned = withContext(Dispatchers.IO) { InstalledApps.scan(app.packageManager) }
                // Allowed apps go first, so wait briefly for the config; the order then stays put
                // while apps are ticked and unticked.
                val config = withTimeoutOrNull(5000) {
                    combine(mutableConfig, connection) { config, state -> config to state }
                        .first { (config, state) -> config != null || state == ModuleConnection.State.Missing }
                        .first
                }
                mutableApps.value = scanned.sortedBy { config?.allows(it.packageName, it.includeFcm) != true }
                if (scanned.size <= 1) mutableAppListUnreadable.value = true
            } finally {
                mutableScanning.value = false
            }
        }
    }

    fun dismissAppListUnreadable() {
        mutableAppListUnreadable.value = false
    }

    private fun buildReport(answer: Answer, connection: ModuleConnection.State, apps: List<InstalledApp>?): StatusReport {
        val module = (connection as? ModuleConnection.State.Bound)?.let { ModuleConnection.moduleInfo(it.service) }
        val labels = apps?.associate { it.packageName to it.label }
        val language = ReportLanguage(java.util.Locale.forLanguageTag(languageTag.value))
        val env = ReportEnv(
            module = module,
            sdkInt = Build.VERSION.SDK_INT,
            display = Build.DISPLAY,
            versionName = versionName,
            localConfig = answer.local,
            now = answer.snapshot.sampledAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
            label = { name -> labels?.get(name) ?: label(name) },
            relativeTime = { time -> language.relativeTime(time) },
            language = language,
        )
        return StatusReport.build(env, answer.snapshot)
    }

    fun label(packageName: String): String = try {
        val pm = app.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        packageName
    }

    override fun setAllowed(target: InstalledApp, allowed: Boolean) =
        updateConfig { it.withAllowed(target.packageName, target.includeFcm, allowed) }

    override fun setAutoAllow(enabled: Boolean) = updateConfig { it.copy(autoAllowFcm = enabled) }

    override fun setKeepNotifications(enabled: Boolean) = updateConfig { it.copy(keepNotifications = enabled) }

    override fun setIceBox(enabled: Boolean) = updateConfig { it.copy(iceBox = enabled) }

    override fun allowAllFcm() {
        val fcm = apps.value?.filter { it.includeFcm }?.map { it.packageName } ?: return
        updateConfig { it.copy(allowList = it.allowList + fcm) }
    }

    /** Updates UI optimistically and persists sequentially off the main thread. */
    private fun updateConfig(change: (ModuleConfig) -> ModuleConfig) {
        val service = (connection.value as? ModuleConnection.State.Bound)?.service
        val current = mutableConfig.value
        if (service == null || current == null) {
            message(
                if (connection.value == ModuleConnection.State.Missing) app.getString(R.string.config_inactive)
                else app.getString(R.string.config_loading),
            )
            return
        }
        val next = change(current)
        if (next == current) return
        mutableConfig.value = next
        configSaver.submit(next)
    }

    fun dismissConfigError() {
        mutableConfigError.value = null
    }

    /** LSPosed asks the user to approve through a notification; hooks still need a reboot. */
    override fun requestScope(scopes: List<String>) {
        val service = (connection.value as? ModuleConnection.State.Bound)?.service ?: return
        try {
            service.requestScope(scopes, object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(approved: List<String>) {
                    message(app.getString(R.string.scope_added))
                    viewModelScope.launch { refreshStatus() }
                }

                override fun onScopeRequestFailed(reason: String) {
                    message(app.getString(R.string.scope_failed_reason, reason))
                }
            })
            message(app.getString(R.string.scope_requested))
        } catch (e: Throwable) {
            Log.w(TAG, "requestScope", e)
            message(app.getString(R.string.scope_failed))
        }
    }

    override fun rescan() {
        val sent = try {
            ConfigStore.requestRescan(app)
        } catch (e: RuntimeException) {
            Log.w(TAG, "rescan", e)
            false
        }
        message(app.getString(if (sent) R.string.rescan_requested else R.string.rescan_failed))
        if (sent) refreshSoon()
    }

    override suspend fun recentTrace(): StatusSnapshot = try {
        StatusSnapshot.from(StatusQuery.query(app, SelfCheck.EXTRA_TRACE))
    } catch (e: RuntimeException) {
        if (e is CancellationException) throw e
        Log.w(TAG, "trace", e)
        StatusSnapshot()
    }

    override fun reconnectFcm() {
        if (mutableCooldown.value > 0) return
        mutableCooldown.value = 3
        viewModelScope.launch {
            try {
                if (!StatusQuery.reconnectFcm(app)) {
                    message(app.getString(R.string.reconnect_failed))
                    return@launch
                }
                message(app.getString(R.string.reconnect_sent))
                for (seconds in 3 downTo 1) {
                    mutableCooldown.value = seconds
                    delay(1000)
                }
                val fresh = collectStatus().snapshot
                val result = when {
                    !fresh.answered || fresh.fcmState == SelfCheck.UNKNOWN || fresh.fcmState == SelfCheck.FCM_UNOBSERVABLE -> R.string.reconnect_unknown
                    fresh.fcmState == SelfCheck.FCM_CONNECTED && fresh.fcmStall == null -> R.string.reconnect_ok
                    else -> R.string.reconnect_pending
                }
                message(app.getString(result))
            } catch (e: RuntimeException) {
                if (e is CancellationException) throw e
                Log.w(TAG, "reconnect", e)
                message(app.getString(R.string.reconnect_failed))
            } finally {
                mutableCooldown.value = 0
            }
        }
    }

    override fun copyText(): String? = report.value?.toText()

    override fun startExport() {
        val allowed = answer.value?.snapshot?.apps
        if (allowed.isNullOrEmpty()) {
            export(null)
        } else {
            val labels = apps.value?.associate { it.packageName to it.label }
            mutableExport.value = ExportState.ChooseApp(allowed.map { it to (labels?.get(it) ?: label(it)) })
        }
    }

    override fun export(packageName: String?) {
        if (mutableExport.value != ExportState.Running) mutableExport.value = ExportState.ChooseFormat(packageName)
    }

    override fun exportCompatibility() {
        val comparison = compatibility.value ?: return
        createReport(false) { language -> ReportExporter.exportCompatibility(app, comparison, language) }
    }

    fun exportSelected(full: Boolean) {
        val selection = mutableExport.value as? ExportState.ChooseFormat ?: return
        createReport(full) { language ->
            val fresh = collectStatus()
            if (full) {
                val logs = StatusQuery.query(app, HookStatus.EXTRA_LOGS)
                val appendix = withContext(Dispatchers.IO) {
                    val text = buildReport(fresh, connection.value, apps.value).toText()
                    "\n== " + app.getString(R.string.self_check) + "\n" + text + "\n" + ReportExporter.logsText(logs, language)
                }
                ReportExporter.export(app, selection.packageName, appendix)
            } else {
                ReportExporter.exportPublic(app, selection.packageName, fresh.snapshot, versionName, language, compatibility.value)
            }
        }
    }

    private fun createReport(full: Boolean, generate: suspend (ReportLanguage) -> File) {
        if (mutableExport.value == ExportState.Running) return
        mutableExport.value = ExportState.Running
        viewModelScope.launch {
            mutableExport.value = try {
                val file = generate(ReportLanguage(java.util.Locale.forLanguageTag(languageTag.value)))
                lastReport = file
                ExportState.Done(file, full)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                ExportState.Failed(e.message.orEmpty(), full)
            }
        }
    }

    fun dismissExport() {
        if (mutableExport.value != ExportState.Running) mutableExport.value = ExportState.Idle
    }

    fun saveReport(uri: Uri?) {
        val report = lastReport
        if (uri == null || report == null) return
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    val out = app.contentResolver.openOutputStream(uri) ?: throw IOException(app.getString(R.string.write_failed))
                    out.use { output -> report.inputStream().use { it.copyTo(output) } }
                    null
                } catch (e: IOException) {
                    e.message ?: e.toString()
                }
            }
            message(if (error == null) app.getString(R.string.saved) else app.getString(R.string.save_failed, error))
        }
    }

    override fun message(text: String) {
        messageChannel.trySend(text)
    }

    private companion object {
        const val TAG = "FCMFix"
    }
}
