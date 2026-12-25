package com.kooritea.fcmfix.ui

import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.data.AppLanguage
import io.github.suqi8.coui.kmp.basic.BasicComponent as CouiBasicComponent
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.Card as CouiCard
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListGroupScope
import io.github.suqi8.coui.kmp.basic.Icon as CouiIcon
import io.github.suqi8.coui.kmp.basic.IconButton as CouiIconButton
import io.github.suqi8.coui.kmp.basic.Scaffold as CouiScaffold
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar as CouiSmallTopAppBar
import io.github.suqi8.coui.kmp.basic.SnackbarHost
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.Text as CouiText
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.ListDialogItem
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.PreferenceCategoryDefaults
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import io.github.suqi8.coui.kmp.window.WindowDialog
import io.github.suqi8.coui.kmp.window.WindowSingleChoiceDialog

private const val PROJECT_URL = "https://github.com/ByteJuno/fcmfix-coloros"
private const val REPORT_GUIDE_URL = "$PROJECT_URL/blob/master/docs/report-issue.md"

data class SettingsState(
    val versionName: String,
    val fcmAppCount: Int?,
    val editable: Boolean,
    val keepNotifications: Boolean,
    val iceBox: Boolean,
    val adaptiveWifiHeartbeat: Boolean = false,
    val autoAllowFcm: Boolean,
)

@Composable
fun SettingsScreen(
    state: SettingsState,
    snackbar: SnackbarHostState,
    onKeepNotifications: (Boolean) -> Unit,
    onIceBox: (Boolean) -> Unit,
    onAdaptiveWifiHeartbeat: (Boolean) -> Unit = {},
    onAllowAll: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onBack: () -> Unit,
) {
    val editable = state.editable
    var confirmAllowAll by rememberSaveable { mutableStateOf(false) }
    var chooseLanguage by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val activity = LocalActivity.current
    val selectedLanguage = AppLanguage.selected(context)
    val languageNames = listOf(stringResource(R.string.language_system), "简体中文", "English")
    val languageIndex = AppLanguage.tags.indexOf(selectedLanguage).coerceAtLeast(0)
    val appCount = state.fcmAppCount
    val auto = state.autoAllowFcm
    val canAllowAll = editable && !auto && (appCount ?: 0) > 0

    val scrollBehavior = COUIScrollBehavior()
    CouiScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            CouiSmallTopAppBar(
                title = stringResource(R.string.settings),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    CouiIconButton(onClick = onBack) {
                        CouiIcon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.back),
                            tint = COUITheme.colorScheme.labelPrimary,
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(top = padding.calculateTopPadding())
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .overScrollVertical()
                .scrollEndHaptic(),
            contentPadding = PaddingValues(top = 4.dp, bottom = padding.calculateBottomPadding() + 28.dp),
        ) {
            item {
                SettingsGroup(R.string.appearance) {
                    item {
                        ArrowPreference(
                            title = stringResource(R.string.language),
                            startAction = { SettingIcon(R.drawable.ic_language, Color(0xFF367FF6)) },
                            endActions = {
                                CouiText(
                                    text = languageNames[languageIndex],
                                    color = COUITheme.colorScheme.labelSecondary,
                                    style = COUITheme.textStyles.bodyL,
                                )
                            },
                            onClick = { chooseLanguage = true },
                        )
                    }
                }
            }
            item {
                SettingsGroup(R.string.push) {
                    item {
                        SwitchPreference(
                            title = stringResource(R.string.keep_notifications),
                            summary = stringResource(R.string.keep_notifications_hint),
                            checked = state.keepNotifications,
                            onCheckedChange = onKeepNotifications,
                            enabled = editable,
                            startAction = { SettingIcon(R.drawable.ic_notifications, Color(0xFFFF8942), editable) },
                        )
                    }
                    item {
                        SwitchPreference(
                            title = stringResource(R.string.icebox),
                            summary = stringResource(R.string.icebox_hint),
                            checked = state.iceBox,
                            onCheckedChange = onIceBox,
                            enabled = editable,
                            startAction = { SettingIcon(R.drawable.ic_icebox, Color(0xFF12A7D6), editable) },
                        )
                    }
                    item {
                        SwitchPreference(
                            title = stringResource(R.string.adaptive_wifi_heartbeat),
                            summary = stringResource(R.string.adaptive_wifi_heartbeat_hint),
                            checked = state.adaptiveWifiHeartbeat,
                            onCheckedChange = onAdaptiveWifiHeartbeat,
                            enabled = editable,
                            startAction = { SettingIcon(R.drawable.ic_wifi_heartbeat, Color(0xFF009688), editable) },
                        )
                    }
                }
            }
            item {
                SettingsGroup(R.string.tab_apps) {
                    item {
                        ArrowPreference(
                            title = stringResource(R.string.allow_all),
                            summary = when {
                                auto -> stringResource(R.string.allow_all_auto)
                                appCount == null -> stringResource(R.string.loading_apps)
                                else -> stringResource(R.string.allow_all_count, appCount)
                            },
                            startAction = { SettingIcon(R.drawable.ic_select_all, Color(0xFF16B878), canAllowAll) },
                            enabled = canAllowAll,
                            onClick = { confirmAllowAll = true },
                        )
                    }
                }
            }
            item {
                SettingsGroup(R.string.about) {
                    item {
                        CouiBasicComponent(
                            title = "${stringResource(R.string.app_name)} ${state.versionName}",
                            summary = stringResource(R.string.about_summary),
                            startAction = { SettingIcon(R.drawable.ic_level_info, Color(0xFF367FF6)) },
                        )
                    }
                    item {
                        ArrowPreference(
                            title = stringResource(R.string.project_home),
                            summary = PROJECT_URL.removePrefix("https://"),
                            startAction = { SettingIcon(R.drawable.ic_code, Color(0xFF596477)) },
                            onClick = { onOpenUrl(PROJECT_URL) },
                        )
                    }
                    item {
                        ArrowPreference(
                            title = stringResource(R.string.report_guide),
                            summary = stringResource(R.string.report_guide_hint),
                            startAction = { SettingIcon(R.drawable.ic_guide, Color(0xFF8464E9)) },
                            onClick = { onOpenUrl(REPORT_GUIDE_URL) },
                        )
                    }
                }
            }
        }
    }

    WindowSingleChoiceDialog(
        show = chooseLanguage,
        items = languageNames.map { ListDialogItem(text = it) },
        selectedIndex = languageIndex,
        onSelectedIndexChange = { index ->
            chooseLanguage = false
            activity?.let { AppLanguage.select(it, AppLanguage.tags[index]) }
        },
        title = stringResource(R.string.language),
        summary = stringResource(R.string.language_hint),
        negative = DialogButtonBarAction(
            text = stringResource(R.string.cancel),
            onClick = { chooseLanguage = false },
        ),
        onDismissRequest = { chooseLanguage = false },
    )
    WindowDialog(
        show = confirmAllowAll && canAllowAll,
        title = stringResource(R.string.allow_all_confirm),
        summary = appCount?.let { stringResource(R.string.allow_all_confirm_hint, it) },
        onDismissRequest = { confirmAllowAll = false },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(
                text = stringResource(R.string.cancel),
                onClick = { confirmAllowAll = false },
            ),
            positive = DialogButtonBarAction(
                text = stringResource(R.string.allow),
                recommended = true,
                onClick = {
                    confirmAllowAll = false
                    if (canAllowAll) onAllowAll()
                },
            ),
        )
    }
}

@Composable
private fun SettingsGroup(@StringRes title: Int, content: CardListGroupScope.() -> Unit) {
    PreferenceCategory(
        title = stringResource(title),
        modifier = Modifier.padding(top = PreferenceCategoryDefaults.TopMarginSmall),
    )
    CouiCard(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        CardListGroup(content = content)
    }
}

@Composable
private fun SettingIcon(@DrawableRes icon: Int, color: Color, enabled: Boolean = true) {
    CouiIcon(
        painter = painterResource(icon),
        contentDescription = null,
        tint = Color.White,
        modifier = Modifier.size(32.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .background(color, SquircleShape(10.dp))
            .padding(5.dp),
    )
}
