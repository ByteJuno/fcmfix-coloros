package com.kooritea.fcmfix.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.data.AppLanguage
import com.kooritea.fcmfix.util.SelfCheck.Level

private const val PROJECT_URL = "https://github.com/ByteJuno/fcmfix-coloros"
private const val REPORT_GUIDE_URL = "$PROJECT_URL/blob/master/docs/report-issue.md"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: AppUiState,
    actions: AppActions,
    nav: Navigation,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val config = state.config
    val editable = config != null
    var confirmAllowAll by rememberSaveable { mutableStateOf(false) }
    var chooseLanguage by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val activity = LocalActivity.current
    val selectedLanguage = AppLanguage.selected(context)
    val languageNames = listOf(stringResource(R.string.language_system), "简体中文", "English")
    val fcmApps = state.apps?.filter { it.includeFcm }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { SectionHeader(stringResource(R.string.appearance)) }
            item {
                GroupCard {
                    ActionRow(
                        R.drawable.ic_language, stringResource(R.string.language),
                        languageNames[AppLanguage.tags.indexOf(selectedLanguage).coerceAtLeast(0)],
                        trailing = R.drawable.ic_chevron_right,
                    ) { chooseLanguage = true }
                }
            }
            item { SectionHeader(stringResource(R.string.push)) }
            item {
                GroupCard {
                    SwitchRow(
                        R.drawable.ic_notifications, stringResource(R.string.keep_notifications),
                        stringResource(R.string.keep_notifications_hint),
                        config?.keepNotifications == true, editable, actions::setKeepNotifications,
                    )
                    RowDivider()
                    SwitchRow(
                        R.drawable.ic_icebox, stringResource(R.string.icebox),
                        stringResource(R.string.icebox_hint),
                        config?.iceBox == true, editable, actions::setIceBox,
                    )
                }
            }
            item { SectionHeader(stringResource(R.string.tab_apps)) }
            item {
                GroupCard {
                    val auto = config?.autoAllowFcm == true
                    ActionRow(
                        R.drawable.ic_select_all, stringResource(R.string.allow_all),
                        when {
                            auto -> stringResource(R.string.allow_all_auto)
                            fcmApps == null -> stringResource(R.string.loading_apps)
                            else -> stringResource(R.string.allow_all_count, fcmApps.size)
                        },
                        enabled = editable && !auto && fcmApps != null,
                    ) { confirmAllowAll = true }
                }
            }
            item { SectionHeader(stringResource(R.string.about)) }
            item {
                GroupCard {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { LevelIcon(Level.INFO) },
                        headlineContent = { Text("FCMFix ColorOS ${state.versionName}", fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(stringResource(R.string.about_summary)) },
                    )
                    RowDivider()
                    ActionRow(R.drawable.ic_code, stringResource(R.string.project_home), "github.com/ByteJuno/fcmfix-coloros", trailing = R.drawable.ic_open_in_new) {
                        nav.openUrl(PROJECT_URL)
                    }
                    RowDivider()
                    ActionRow(R.drawable.ic_guide, stringResource(R.string.report_guide), stringResource(R.string.report_guide_hint), trailing = R.drawable.ic_open_in_new) {
                        nav.openUrl(REPORT_GUIDE_URL)
                    }
                }
            }
        }
    }
    if (chooseLanguage) {
        AlertDialog(
            onDismissRequest = { chooseLanguage = false },
            title = { Text(stringResource(R.string.language)) },
            text = {
                Column(Modifier.selectableGroup()) {
                    Text(stringResource(R.string.language_hint), style = MaterialTheme.typography.bodyMedium)
                    AppLanguage.tags.forEachIndexed { index, tag ->
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected = selectedLanguage == tag,
                                role = Role.RadioButton,
                                onClick = {
                                    chooseLanguage = false
                                    activity?.let { AppLanguage.select(it, tag) }
                                },
                            ).padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selectedLanguage == tag, onClick = null)
                            Text(languageNames[index], Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chooseLanguage = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmAllowAll && fcmApps != null) {
        AlertDialog(
            onDismissRequest = { confirmAllowAll = false },
            title = { Text(stringResource(R.string.allow_all_confirm)) },
            text = { Text(stringResource(R.string.allow_all_confirm_hint, fcmApps.size)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmAllowAll = false
                    actions.allowAllFcm()
                }) { Text(stringResource(R.string.allow)) }
            },
            dismissButton = { TextButton(onClick = { confirmAllowAll = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SettingIcon(icon: Int) {
    Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SwitchRow(icon: Int, title: String, summary: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable(enabled = enabled) { onChange(!checked) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { SettingIcon(icon) },
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) },
    )
}

@Composable
private fun ActionRow(
    icon: Int,
    title: String,
    summary: String,
    enabled: Boolean = true,
    trailing: Int? = null,
    onClick: () -> Unit,
) {
    val alpha = if (enabled) 1f else 0.38f
    ListItem(
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            supportingColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
        ),
        leadingContent = { SettingIcon(icon) },
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(summary) },
        trailingContent = trailing?.let { { SettingIcon(it) } },
    )
}
