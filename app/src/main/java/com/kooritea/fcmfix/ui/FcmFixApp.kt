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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.anim.COUIEaseEasing
import io.github.suqi8.coui.kmp.anim.COUIMoveEaseEasing
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarScrim
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar
import io.github.suqi8.coui.kmp.basic.SnackbarHost
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.ListDialogItem
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.window.WindowDialog
import io.github.suqi8.coui.kmp.window.WindowListDialog
import io.github.suqi8.coui.kmp.window.WindowLoadingDialog
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.data.InstalledApp
import com.kooritea.fcmfix.ui.data.HistoryStore
import com.kooritea.fcmfix.ui.model.HookComparison
import com.kooritea.fcmfix.ui.model.StatusSnapshot
import com.kooritea.fcmfix.ui.data.ModuleConfig
import com.kooritea.fcmfix.ui.model.RowAction
import com.kooritea.fcmfix.ui.model.StatusReport
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

enum class Tab { STATUS, APPS, TIMELINE, DIAGNOSTICS }

/** Everything the screens show: from MainViewModel, or built by hand in screenshot tests. */
data class AppUiState(
    val config: ModuleConfig?,
    val apps: List<InstalledApp>?,
    val report: StatusReport?,
    val refreshing: Boolean = false,
    val scanning: Boolean = false,
    val versionName: String = "",
    val comparison: HookComparison? = null,
    val cooldown: Int = 0,
    val connecting: Boolean = false,
    val canExport: Boolean = false,
) {
    /** Nothing to show until LSPosed answered (or never will) and the first query returned. */
    val loading: Boolean get() = report == null || connecting
}

/** What the screens can change; MainViewModel implements it. */
interface AppActions {
    val history: HistoryStore? get() = null
    fun interceptDeviceAction(): Boolean = false
    fun rescan() = Unit
    fun exportCompatibility() = Unit
    suspend fun recentTrace(): StatusSnapshot = StatusSnapshot()
    fun refreshStatus()
    fun scanApps()
    fun setAllowed(target: InstalledApp, allowed: Boolean)
    fun setAutoAllow(enabled: Boolean)
    fun setKeepNotifications(enabled: Boolean)
    fun setIceBox(enabled: Boolean)
    fun setAdaptiveWifiHeartbeat(enabled: Boolean)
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
        override fun setAdaptiveWifiHeartbeat(enabled: Boolean) = Unit
        override fun allowAllFcm() = Unit
        override fun requestScope(scopes: List<String>) = Unit
        override fun reconnectFcm() = Unit
        override fun copyText(): String? = null
        override fun startExport() = Unit
        override fun export(packageName: String?) = Unit
        override fun message(text: String) = Unit
    }
}

sealed interface ExportState {
    data object Idle : ExportState

    /** The report can include one app's notification state and logs; offer the allowed apps. */
    data class ChooseApp(val apps: List<Pair<String, String>>) : ExportState
    data class ChooseFormat(val packageName: String?) : ExportState

    data object Running : ExportState

    data class Failed(val message: String, val full: Boolean) : ExportState

    data class Done(val file: File, val full: Boolean) : ExportState
}

@Composable
fun MessageDialog(title: String, message: String, dismiss: () -> Unit, show: Boolean = true) {
    WindowDialog(show = show, title = title, summary = message, onDismissRequest = dismiss) {
        DialogButtonBar(
            negative = null,
            positive = DialogButtonBarAction(stringResource(R.string.ok), onClick = dismiss),
        )
    }
}

@Composable
fun ExportDialogs(
    export: ExportState,
    dismiss: () -> Unit,
    selectApp: (String?) -> Unit,
    selectFormat: (Boolean) -> Unit,
    saveReport: (Uri?) -> Unit,
) {
    val context = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain"), saveReport)
    val cancel = DialogButtonBarAction(stringResource(R.string.cancel), onClick = dismiss)
    var lastChooseApp by remember { mutableStateOf<ExportState.ChooseApp?>(null) }
    var lastChooseFormat by remember { mutableStateOf<ExportState.ChooseFormat?>(null) }
    var lastFailed by remember { mutableStateOf<ExportState.Failed?>(null) }
    var lastDone by remember { mutableStateOf<ExportState.Done?>(null) }
    when (export) {
        is ExportState.ChooseApp -> lastChooseApp = export
        is ExportState.ChooseFormat -> lastChooseFormat = export
        is ExportState.Failed -> lastFailed = export
        is ExportState.Done -> lastDone = export
        ExportState.Idle, ExportState.Running -> Unit
    }
    lastChooseApp?.let { state ->
        WindowListDialog(
            show = export is ExportState.ChooseApp,
            title = stringResource(R.string.export_choose_app),
            items = listOf(ListDialogItem(text = stringResource(R.string.export_no_app))) +
                state.apps.map { (_, label) -> ListDialogItem(text = label) },
            onItemClick = { index -> selectApp(state.apps.getOrNull(index - 1)?.first) },
            negative = cancel,
            onDismissRequest = dismiss,
        )
    }
    lastChooseFormat?.let {
        WindowListDialog(
            show = export is ExportState.ChooseFormat,
            title = stringResource(R.string.export_report),
            summary = stringResource(R.string.export_choice_hint),
            items = listOf(
                ListDialogItem(text = stringResource(R.string.export_public)),
                ListDialogItem(text = stringResource(R.string.export_private)),
            ),
            onItemClick = { selectFormat(it == 1) },
            negative = cancel,
            onDismissRequest = dismiss,
        )
    }
    WindowLoadingDialog(show = export is ExportState.Running, text = stringResource(R.string.export_running))
    lastFailed?.let { state ->
        MessageDialog(
            title = stringResource(R.string.export_failed),
            message = if (state.full) state.message + "\n\n" + stringResource(R.string.export_root_hint) else state.message,
            dismiss = dismiss,
            show = export is ExportState.Failed,
        )
    }
    lastDone?.let { state ->
        WindowListDialog(
            show = export is ExportState.Done,
            title = stringResource(R.string.export_done),
            summary = stringResource(
                if (state.full) R.string.export_size else R.string.export_public_size,
                maxOf(1, state.file.length() / 1024),
            ),
            items = listOf(
                ListDialogItem(text = stringResource(R.string.save_file)),
                ListDialogItem(text = stringResource(R.string.share)),
            ),
            onItemClick = { index ->
                dismiss()
                if (index == 0) save.launch(state.file.name) else shareReport(context, state.file)
            },
            negative = DialogButtonBarAction(stringResource(R.string.close), onClick = dismiss),
            onDismissRequest = dismiss,
        )
    }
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
    var hideBottomBar by remember { mutableStateOf(false) }
    val tabState = rememberSaveableStateHolder()
    LaunchedEffect(tab) {
        if (tab != Tab.DIAGNOSTICS) hideBottomBar = false
    }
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

    BackHandler(enabled = settings) { settings = false }
    AnimatedContent(
        targetState = settings,
        label = "settingsTransition",
        transitionSpec = {
            if (targetState) {
                slideInHorizontally(tween(300, easing = COUIMoveEaseEasing)) { it } togetherWith
                    (slideOutHorizontally(tween(300, easing = COUIMoveEaseEasing)) { -it / 4 } +
                        fadeOut(tween(240, easing = COUIMoveEaseEasing), targetAlpha = 0.85f))
            } else {
                (slideInHorizontally(tween(280, easing = COUIMoveEaseEasing)) { -it / 4 } +
                    fadeIn(tween(240, easing = COUIMoveEaseEasing), initialAlpha = 0.85f)) togetherWith
                    slideOutHorizontally(tween(280, easing = COUIMoveEaseEasing)) { it }
            }
        },
    ) { inSettings ->
        if (inSettings) {
            val config = state.config
            SettingsScreen(
                state = SettingsState(
                    versionName = state.versionName,
                    fcmAppCount = state.apps?.count { it.includeFcm },
                    editable = config != null,
                    keepNotifications = config?.keepNotifications == true,
                    iceBox = config?.iceBox == true,
                    adaptiveWifiHeartbeat = config?.adaptiveWifiHeartbeat == true,
                    autoAllowFcm = config?.autoAllowFcm == true,
                ),
                snackbar = snackbar,
                onKeepNotifications = actions::setKeepNotifications,
                onIceBox = actions::setIceBox,
                onAdaptiveWifiHeartbeat = actions::setAdaptiveWifiHeartbeat,
                onAllowAll = actions::allowAllFcm,
                onOpenUrl = nav::openUrl,
                onBack = { settings = false },
            )
        } else {
            tabState.SaveableStateProvider("main") {
                Scaffold(
                    // Each tab's top bar takes the status bar; the navigation bar takes the bottom.
                    contentWindowInsets = WindowInsets(0),
                    snackbarHost = { SnackbarHost(snackbar) },
                    bottomBar = {
                        val attention = remember(state) { appItems(state).count { it.attention } }
                        val density = LocalDensity.current
                        val compact = LocalWindowInfo.current.containerSize.width < 350f * density.density * density.fontScale
                        Box(Modifier.fillMaxWidth()) {
                            AnimatedVisibility(
                                visible = !hideBottomBar,
                                modifier = Modifier.align(Alignment.BottomCenter),
                                enter = fadeIn(tween(200)),
                                exit = fadeOut(tween(150)),
                            ) {
                                FloatingNavigationBarScrim(
                                    color = COUITheme.colorScheme.backgroundWithCard,
                                )
                            }
                            FloatingNavigationBar(visible = !hideBottomBar) {
                                FloatingNavigationBarItem(
                                    selected = tab == Tab.STATUS,
                                    onClick = { tab = Tab.STATUS },
                                    icon = ImageVector.vectorResource(R.drawable.ic_nav_status),
                                    selectedIcon = ImageVector.vectorResource(R.drawable.ic_nav_status_filled),
                                    label = stringResource(R.string.tab_status),
                                )
                                FloatingNavigationBarItem(
                                    selected = tab == Tab.APPS,
                                    onClick = { tab = Tab.APPS },
                                    icon = ImageVector.vectorResource(R.drawable.ic_nav_apps),
                                    selectedIcon = ImageVector.vectorResource(R.drawable.ic_nav_apps_filled),
                                    label = stringResource(R.string.tab_apps),
                                    badge = attention.takeIf { it > 0 },
                                )
                                FloatingNavigationBarItem(
                                    selected = tab == Tab.TIMELINE,
                                    onClick = { tab = Tab.TIMELINE },
                                    icon = ImageVector.vectorResource(R.drawable.ic_nav_timeline),
                                    selectedIcon = ImageVector.vectorResource(R.drawable.ic_nav_timeline_filled),
                                    label = stringResource(R.string.tab_timeline),
                                )
                                FloatingNavigationBarItem(
                                    selected = tab == Tab.DIAGNOSTICS,
                                    onClick = { tab = Tab.DIAGNOSTICS },
                                    icon = ImageVector.vectorResource(R.drawable.ic_nav_diagnostics),
                                    selectedIcon = ImageVector.vectorResource(R.drawable.ic_nav_diagnostics_filled),
                                    label = stringResource(if (compact) R.string.tab_tools else R.string.tab_diagnostics),
                                )
                            }
                        }
                    },
                ) { padding ->
                    val modifier = Modifier.fillMaxSize()
                    val bottomBarPadding = padding.calculateBottomPadding()
                    AnimatedContent(
                        targetState = tab,
                        label = "tabTransition",
                        transitionSpec = {
                            fadeIn(tween(180, easing = COUIEaseEasing)) togetherWith
                                fadeOut(tween(120, easing = COUIEaseEasing))
                        },
                    ) { currentTab ->
                        tabState.SaveableStateProvider(currentTab.name.lowercase(Locale.ROOT)) {
                            when (currentTab) {
                                Tab.STATUS -> StatusTab(
                                    state, actions, nav, modifier,
                                    bottomBarPadding = bottomBarPadding,
                                    onOpenApps = { selected ->
                                        appFilter = selected
                                        tab = Tab.APPS
                                    },
                                )
                                Tab.APPS -> AppsTab(
                                    state, actions, nav, modifier,
                                    bottomBarPadding = bottomBarPadding,
                                    filter = appFilter,
                                    onFilterChange = { appFilter = it },
                                )
                                Tab.TIMELINE -> TimelineTab(
                                    state, actions, nav, modifier,
                                    bottomBarPadding = bottomBarPadding,
                                )
                                Tab.DIAGNOSTICS -> DiagnosticsTab(
                                    state, actions, modifier, testPackage,
                                    bottomBarPadding = bottomBarPadding,
                                    onOpenSettings = nav.openSettings,
                                    onChoosingChange = { hideBottomBar = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val activeDetail = remember(state, detail) {
        detail?.let { packageName -> appItems(state).firstOrNull { it.app.packageName == packageName } }
    }
    var lastDetail by remember { mutableStateOf<AppItem?>(null) }
    if (activeDetail != null) lastDetail = activeDetail
    val sheetItem = activeDetail ?: lastDetail
    if (sheetItem != null) {
        AppDetailSheet(
            item = sheetItem,
            state = state,
            actions = actions,
            nav = nav,
            show = activeDetail != null,
            onDismiss = { detail = null },
            onTest = {
                tabState.removeState("diagnostics")
                testPackage = sheetItem.app.packageName
                detail = null
                tab = Tab.DIAGNOSTICS
            },
        )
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
            RowAction.FcmDiagnostics -> if (!actions.interceptDeviceAction()) start(
                Intent(Intent.ACTION_VIEW).setComponent(
                    ComponentName("com.google.android.gms", "com.google.android.gms.gcm.GcmDiagnostics"),
                ),
                context.getString(R.string.diagnostics_unavailable),
            )
            RowAction.ReconnectFcm -> actions.reconnectFcm()
            RowAction.Rescan -> actions.rescan()
        }
    }

    fun openAppSettings(packageName: String) {
        if (actions.interceptDeviceAction()) return
        start(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            context.getString(R.string.app_settings_unavailable),
        )
    }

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

/** Each tab owns its status bar inset and collapsible header; the outer scaffold owns the floating bottom bar. */
@Composable
fun TabScaffold(
    title: String,
    modifier: Modifier = Modifier,
    largeTitle: Boolean = true,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    search: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues, ScrollBehavior) -> Unit,
) {
    val scrollBehavior = COUIScrollBehavior()
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (search == null) {
                if (largeTitle) {
                    TopAppBar(
                        title = title,
                        largeTitle = title,
                        navigationIcon = navigationIcon,
                        actions = actions,
                        scrollBehavior = scrollBehavior,
                    )
                } else {
                    SmallTopAppBar(
                        title = title,
                        navigationIcon = navigationIcon,
                        actions = actions,
                        scrollBehavior = scrollBehavior,
                    )
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    navigationIcon()
                    Box(Modifier.weight(1f).padding(start = 6.dp)) { search() }
                    actions()
                }
            }
        },
        content = { padding -> content(padding, scrollBehavior) },
    )
}
