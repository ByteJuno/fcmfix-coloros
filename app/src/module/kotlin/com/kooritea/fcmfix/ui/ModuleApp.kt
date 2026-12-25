package com.kooritea.fcmfix.ui

import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.data.ModuleConnection
import com.kooritea.fcmfix.ui.model.ReportLanguage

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
    val state = AppUiState(
        config, apps, report, refreshing, scanning, viewModel.versionName, comparison, cooldown,
        connecting = connection == ModuleConnection.State.Connecting,
        canExport = connection is ModuleConnection.State.Bound,
    )
    CompositionLocalProvider(
        LocalIconSource provides viewModel.icons,
        LocalRelativeTime provides { language.relativeTime(it) },
    ) {
        FcmFixScreen(state, viewModel, snackbar)
    }


    var lastConfigError by remember { mutableStateOf<String?>(null) }
    if (configError != null) lastConfigError = configError
    lastConfigError?.let { error ->
        MessageDialog(
            title = stringResource(R.string.config_error),
            message = error,
            dismiss = viewModel::dismissConfigError,
            show = configError != null,
        )
    }
    MessageDialog(
        title = stringResource(R.string.apps_unreadable),
        message = stringResource(R.string.apps_permission_hint),
        dismiss = viewModel::dismissAppListUnreadable,
        show = appListUnreadable,
    )
    ExportDialogs(
        export, viewModel::dismissExport, viewModel::export, viewModel::exportSelected, viewModel::saveReport,
    )
}
