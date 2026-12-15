package com.kooritea.fcmfix.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.kooritea.fcmfix.ui.model.ReportLanguage
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.data.InstalledApp
import com.kooritea.fcmfix.ui.data.HistoryStore
import com.kooritea.fcmfix.ui.model.HookComparison
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import com.kooritea.fcmfix.ui.data.ModuleConfig
import com.kooritea.fcmfix.ui.data.ModuleConnection
import com.kooritea.fcmfix.ui.model.RowAction
import com.kooritea.fcmfix.ui.model.StatusReport
import kotlinx.coroutines.launch
import java.io.File

enum class Tab { STATUS, APPS, TIMELINE, DIAGNOSTICS }

/** Everything the screens show: from MainViewModel, or built by hand in screenshot tests. */
data class AppUiState(
    val connection: ModuleConnection.State,
    val config: ModuleConfig?,
    val apps: List<InstalledApp>?,
    val report: StatusReport?,
    val refreshing: Boolean = false,
    val scanning: Boolean = false,
    val versionName: String = "",
    val comparison: HookComparison? = null,
    val cooldown: Int = 0,
) {
    /** Nothing to show until LSPosed answered (or never will) and the first query returned. */
    val loading: Boolean get() = report == null || connection == ModuleConnection.State.Connecting
}

/** What the screens can change; MainViewModel implements it. */
interface AppActions {
    val history: HistoryStore? get() = null
    fun rescan() = Unit
    fun exportCompatibility() = Unit
    suspend fun recentTrace(): StatusSnapshot = StatusSnapshot()
    fun refreshStatus()
    fun scanApps()
    fun setAllowed(target: InstalledApp, allowed: Boolean)
    fun setAutoAllow(enabled: Boolean)
    fun setKeepNotifications(enabled: Boolean)
    fun setIceBox(enabled: Boolean)
    fun allowAllFcm()
    fun requestScope(scopes: List<String>)
    fun reconnectFcm()
    fun copyText(): String?
    fun startExport()
    fun export(packageName: String?)
    fun message(text: String)

    object None : AppActions {
        override fun refreshStatus() = Unit
        override fun scanApps() = Unit
        override fun setAllowed(target: InstalledApp, allowed: Boolean) = Unit
        override fun setAutoAllow(enabled: Boolean) = Unit
        override fun setKeepNotifications(enabled: Boolean) = Unit
        override fun setIceBox(enabled: Boolean) = Unit
        override fun allowAllFcm() = Unit
        override fun requestScope(scopes: List<String>) = Unit
        override fun reconnectFcm() = Unit
        override fun copyText(): String? = null
        override fun startExport() = Unit
        override fun export(packageName: String?) = Unit
        override fun message(text: String) = Unit
    }
}

@Composable
fun FcmFixApp(viewModel: MainViewModel) {
    val locale = LocalConfiguration.current.locales[0]
    val language = remember(locale) { ReportLanguage(locale) }
    LaunchedEffect(locale) { viewModel.onLanguageChanged(locale.toLanguageTag()) }
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    val config by viewModel.config.collectAsStateWithLifecycle()
    val apps by viewModel.apps.collectAsStateWithLifecycle()
    val report by viewModel.report.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val configError by viewModel.configError.collectAsStateWithLifecycle()
    val export by viewModel.export.collectAsStateWithLifecycle()
    val appListUnreadable by viewModel.appListUnreadable.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // Re-check on return: pushes may have arrived, or notifications were turned on in settings.
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshStatus()
        onPauseOrDispose { }
    }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }

    val comparison by viewModel.compatibility.collectAsStateWithLifecycle()
    val cooldown by viewModel.cooldown.collectAsStateWithLifecycle()
    val state = AppUiState(connection, config, apps, report, refreshing, scanning, viewModel.versionName, comparison, cooldown)
    CompositionLocalProvider(
        LocalIconSource provides viewModel.icons,
        LocalRelativeTime provides { language.relativeTime(it) },
    ) {
        FcmFixScreen(state, viewModel, snackbar)
    }

    configError?.let { error ->
        AlertDialog(
            onDismissRequest = viewModel::dismissConfigError,
            title = { Text(stringResource(R.string.config_error)) },
            text = { Text(error) },
            confirmButton = { TextButton(onClick = viewModel::dismissConfigError) { Text(stringResource(R.string.ok)) } },
        )
    }
    if (appListUnreadable) {
        AlertDialog(
            onDismissRequest = viewModel::dismissAppListUnreadable,
            title = { Text(stringResource(R.string.apps_unreadable)) },
            text = { Text(stringResource(R.string.apps_permission_hint)) },
            confirmButton = { TextButton(onClick = viewModel::dismissAppListUnreadable) { Text(stringResource(R.string.ok)) } },
        )
    }
    ExportDialogs(export, viewModel)
}

@Composable
private fun ExportDialogs(export: ExportState, viewModel: MainViewModel) {
    val context = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
        viewModel.saveReport(it)
    }
    when (export) {
        ExportState.Idle -> Unit
        is ExportState.ChooseApp -> AlertDialog(
            onDismissRequest = viewModel::dismissExport,
            title = { Text(stringResource(R.string.export_choose_app)) },
            text = {
                LazyColumn {
                    item { ChoiceRow(stringResource(R.string.export_no_app)) { viewModel.export(null) } }
                    items(export.apps) { (packageName, label) -> ChoiceRow(label) { viewModel.export(packageName) } }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = viewModel::dismissExport) { Text(stringResource(R.string.cancel)) } },
        )
        is ExportState.ChooseFormat -> AlertDialog(
            onDismissRequest = viewModel::dismissExport,
            title = { Text(stringResource(R.string.export_report)) },
            text = {
                Column {
                    Text(stringResource(R.string.export_choice_hint), style = MaterialTheme.typography.bodyMedium)
                    ChoiceRow(stringResource(R.string.export_public)) { viewModel.exportSelected(false) }
                    ChoiceRow(stringResource(R.string.export_private)) { viewModel.exportSelected(true) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = viewModel::dismissExport) { Text(stringResource(R.string.cancel)) } },
        )
        ExportState.Running -> AlertDialog(
            onDismissRequest = {},
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.export_running))
                }
            },
            confirmButton = {},
        )
        is ExportState.Failed -> AlertDialog(
            onDismissRequest = viewModel::dismissExport,
            title = { Text(stringResource(R.string.export_failed)) },
            text = { Text(if (export.full) export.message + "\n\n" + stringResource(R.string.export_root_hint) else export.message) },
            confirmButton = { TextButton(onClick = viewModel::dismissExport) { Text(stringResource(R.string.ok)) } },
        )
        is ExportState.Done -> AlertDialog(
            onDismissRequest = viewModel::dismissExport,
            title = { Text(stringResource(R.string.export_done)) },
            text = {
                Text(stringResource(if (export.full) R.string.export_size else R.string.export_public_size, maxOf(1, export.file.length() / 1024)))
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        viewModel.dismissExport()
                        save.launch(export.file.name)
                    }) { Text(stringResource(R.string.save_file)) }
                    TextButton(onClick = {
                        viewModel.dismissExport()
                        shareReport(context, export.file)
                    }) { Text(stringResource(R.string.share)) }
                }
            },
            dismissButton = { TextButton(onClick = viewModel::dismissExport) { Text(stringResource(R.string.close)) } },
        )
    }
}

@Composable
private fun ChoiceRow(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(vertical = 12.dp),
        style = MaterialTheme.typography.bodyLarge,
    )
}

private fun shareReport(context: Context, report: File) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".reports", report)
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, context.getString(R.string.share_report)))
}

/** Tabs and settings. The start arguments let screenshot tests open any page. */
@Composable
fun FcmFixScreen(
    state: AppUiState,
    actions: AppActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    startTab: Tab = Tab.STATUS,
    startInSettings: Boolean = false,
) {
    var tab by rememberSaveable { mutableStateOf(startTab) }
    var appFilter by rememberSaveable { mutableStateOf(AppFilter.ALL) }
    var settings by rememberSaveable { mutableStateOf(startInSettings) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var testPackage by rememberSaveable { mutableStateOf<String?>(null) }
    val tabState = rememberSaveableStateHolder()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copyLabel = stringResource(R.string.self_check)
    val copiedMessage = stringResource(R.string.copied)
    val nav = remember(actions, context, copyLabel, copiedMessage) {
        Navigation(
            context = context,
            actions = actions,
            openSettings = { settings = true },
            openApp = { detail = it },
            copy = {
                val text = actions.copyText()
                if (text != null) {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText(copyLabel, text))
                    scope.launch { snackbar.showSnackbar(copiedMessage) }
                }
            },
        )
    }

    if (settings) {
        BackHandler { settings = false }
        SettingsScreen(state, actions, nav, snackbar, onBack = { settings = false })
        return
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        // Each tab's top bar takes the status bar; the navigation bar takes the bottom.
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            val attention = remember(state) { appItems(state).count { it.attention } }
            val density = LocalDensity.current
            val compact = LocalWindowInfo.current.containerSize.width < 350f * density.density * density.fontScale
            NavigationBar {
                NavigationBarItem(
                    selected = tab == Tab.STATUS,
                    onClick = { tab = Tab.STATUS },
                    icon = {
                        Icon(
                            painterResource(if (tab == Tab.STATUS) R.drawable.ic_nav_status_filled else R.drawable.ic_nav_status),
                            contentDescription = null,
                        )
                    },
                    label = { Text(stringResource(R.string.tab_status)) },
                )
                NavigationBarItem(
                    selected = tab == Tab.APPS,
                    onClick = { tab = Tab.APPS },
                    icon = {
                        BadgedBox(badge = { if (attention > 0) Badge { Text("$attention") } }) {
                            Icon(painterResource(R.drawable.ic_nav_apps), contentDescription = null)
                        }
                    },
                    label = { Text(stringResource(R.string.tab_apps)) },
                )
                NavigationBarItem(
                    selected = tab == Tab.TIMELINE,
                    onClick = { tab = Tab.TIMELINE },
                    icon = { Icon(painterResource(R.drawable.ic_nav_timeline), contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_timeline)) },
                )
                NavigationBarItem(
                    selected = tab == Tab.DIAGNOSTICS,
                    onClick = { tab = Tab.DIAGNOSTICS },
                    icon = { Icon(painterResource(R.drawable.ic_nav_diagnostics), contentDescription = null) },
                    label = { Text(stringResource(if (compact) R.string.tab_tools else R.string.tab_diagnostics), maxLines = 1) },
                )
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
            Tab.STATUS -> StatusTab(
                state, actions, nav, modifier,
                onOpenApps = { selected ->
                    appFilter = selected
                    tab = Tab.APPS
                },
            )
            Tab.APPS -> AppsTab(
                state, actions, nav, modifier,
                filter = appFilter,
                onFilterChange = { appFilter = it },
            )
            Tab.TIMELINE -> TimelineTab(state, actions, nav, modifier)
            Tab.DIAGNOSTICS -> tabState.SaveableStateProvider("diagnostics") {
                DiagnosticsTab(state, actions, modifier, testPackage)
            }
        }
    }

    detail?.let { packageName ->
        // Gone after a rescan if the app was uninstalled meanwhile.
        val item = remember(state, packageName) { appItems(state).firstOrNull { it.app.packageName == packageName } }
        if (item != null) AppDetailSheet(item, state, actions, nav, onDismiss = { detail = null }, onTest = {
            tabState.removeState("diagnostics")
            testPackage = packageName
            detail = null
            tab = Tab.DIAGNOSTICS
        })
    }
}

/** Things that leave the app or open another page. */
class Navigation(
    private val context: Context,
    private val actions: AppActions,
    val openSettings: () -> Unit,
    val openApp: (String) -> Unit,
    val copy: () -> Unit,
) {
    fun run(action: RowAction) {
        when (action) {
            is RowAction.RequestScope -> actions.requestScope(action.scopes)
            is RowAction.AppDetails -> openApp(action.packageName)
            RowAction.FcmDiagnostics -> start(
                Intent(Intent.ACTION_VIEW).setComponent(
                    ComponentName("com.google.android.gms", "com.google.android.gms.gcm.GcmDiagnostics"),
                ),
                context.getString(R.string.diagnostics_unavailable),
            )
            RowAction.ReconnectFcm -> actions.reconnectFcm()
            RowAction.Rescan -> actions.rescan()
        }
    }

    fun openAppSettings(packageName: String) = start(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        context.getString(R.string.app_settings_unavailable),
    )

    fun openUrl(url: String) = start(Intent(Intent.ACTION_VIEW, url.toUri()), context.getString(R.string.link_unavailable))

    private fun start(intent: Intent, failure: String) {
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            actions.message(failure)
        } catch (e: SecurityException) {
            actions.message(failure)
        }
    }
}

/** A tab's own top bar; the outer scaffold only adds the navigation bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabScaffold(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    scrollBehavior: TopAppBarScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(),
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit,
) {
    Scaffold(
        modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = title,
                navigationIcon = navigationIcon,
                actions = actions,
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        content = content,
    )
}
