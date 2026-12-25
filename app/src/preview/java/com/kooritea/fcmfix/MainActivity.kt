package com.kooritea.fcmfix

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kooritea.fcmfix.ui.ExportDialogs
import com.kooritea.fcmfix.ui.FcmFixScreen
import com.kooritea.fcmfix.ui.LocalRelativeTime
import com.kooritea.fcmfix.ui.MessageDialog
import com.kooritea.fcmfix.ui.PreviewModel
import com.kooritea.fcmfix.ui.data.AppLanguage
import com.kooritea.fcmfix.ui.model.ReportLanguage
import com.kooritea.fcmfix.ui.theme.FcmFixTheme

/** Same screens as the module, backed exclusively by local sample data. */
class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val preview: PreviewModel = viewModel()
            val locale = LocalConfiguration.current.locales[0]
            val language = remember(locale) { ReportLanguage(locale) }
            val snackbar = remember { SnackbarHostState() }
            LaunchedEffect(language) { preview.changeLanguage(language) }
            LaunchedEffect(preview) {
                preview.messages.collect { snackbar.showSnackbar(it) }
            }
            FcmFixTheme {
                CompositionLocalProvider(LocalRelativeTime provides { language.relativeTime(it) }) {
                    FcmFixScreen(preview.state, preview, snackbar)
                }
                ExportDialogs(
                    preview.exportState, preview::dismissExport, preview::export,
                    selectFormat = { preview.showExportHint() }, saveReport = {},
                )
                var lastNotice by remember { mutableStateOf<Int?>(null) }
                if (preview.notice != null) lastNotice = preview.notice
                lastNotice?.let { id ->
                    MessageDialog(
                        title = stringResource(R.string.app_name),
                        message = stringResource(id),
                        dismiss = { preview.notice = null },
                        show = preview.notice != null,
                    )
                }
            }
        }
    }
}
