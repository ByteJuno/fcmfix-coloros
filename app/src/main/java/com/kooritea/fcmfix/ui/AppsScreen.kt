package com.kooritea.fcmfix.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.data.InstalledApp
import com.kooritea.fcmfix.ui.model.AppCheck
import com.kooritea.fcmfix.ui.model.AppVerdict
import com.kooritea.fcmfix.ui.model.ProfileCheck
import com.kooritea.fcmfix.ui.model.ReportLanguage
import com.kooritea.fcmfix.ui.theme.levelColor
import com.kooritea.fcmfix.util.SelfCheck.Level
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.ChipDefaults
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.InfiniteProgressIndicator
import io.github.suqi8.coui.kmp.basic.InputField
import io.github.suqi8.coui.kmp.basic.LocalCardListPosition
import io.github.suqi8.coui.kmp.basic.PullToRefresh
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.Text as CouiText
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.cardListPositionOf
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollHorizontal
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import io.github.suqi8.coui.kmp.window.WindowBottomSheet
import java.util.Locale

/** An installed app with its allow state and, once allowed, what system_server reports for it. */
data class AppItem(
    val app: InstalledApp,
    val allowed: Boolean,
    /** Allowed by the auto-allow switch rather than ticked by hand. */
    val auto: Boolean,
    /** Only for allowed apps system_server already reported. */
    val check: AppCheck?,
    val language: ReportLanguage = ReportLanguage(Locale.SIMPLIFIED_CHINESE),
) {
    val verdict: AppVerdict? = check?.let { AppVerdict.of(it, language) }
    val attention: Boolean get() = allowed && verdict?.attention == true
}

fun appItems(state: AppUiState): List<AppItem> {
    val apps = state.apps ?: return emptyList()
    val config = state.config
    val checks = state.report?.status?.appChecks.orEmpty()
    return apps.map { app ->
        val allowed = config?.allows(app.packageName, app.includeFcm) == true
        AppItem(
            app, allowed,
            auto = config?.allowsAutomatically(app.packageName, app.includeFcm) == true,
            check = if (allowed) checks[app.packageName] else null,
            language = state.report?.language ?: ReportLanguage(Locale.getDefault()),
        )
    }
}

enum class AppFilter(val labelRes: Int) {
    ALL(R.string.filter_all), FCM(R.string.filter_fcm), ALLOWED(R.string.filter_allowed), ATTENTION(R.string.filter_attention);

    fun matches(item: AppItem): Boolean = when (this) {
        ALL -> true
        FCM -> item.app.includeFcm
        ALLOWED -> item.allowed
        ATTENTION -> item.attention
    }
}

fun AppItem.matches(query: String): Boolean {
    if (query.isBlank()) return true
    val q = query.trim().lowercase(Locale.ROOT)
    return app.label.lowercase(Locale.ROOT).contains(q) || app.packageName.lowercase(Locale.ROOT).contains(q)
}

/** Time the framework saw GMS submit a broadcast. */
@Composable
fun pushText(lastPush: Long): String = stringResource(R.string.push_received, LocalRelativeTime.current(lastPush))

@Composable
fun AppsTab(
    state: AppUiState,
    actions: AppActions,
    nav: Navigation,
    modifier: Modifier = Modifier,
    bottomBarPadding: Dp = 0.dp,
    filter: AppFilter = AppFilter.ALL,
    onFilterChange: (AppFilter) -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val items = remember(state.apps, state.config, state.report) { appItems(state) }
    val shown = remember(items, query, filter) { items.filter { filter.matches(it) && it.matches(query) } }
    val editable = state.config != null
    val keyboard = LocalSoftwareKeyboardController.current

    fun closeSearch() {
        searching = false
        query = ""
    }
    BackHandler(searching, onBack = ::closeSearch)
    TabScaffold(
        title = stringResource(R.string.tab_apps),
        modifier = modifier,
        largeTitle = true,
        search = if (searching) {
            {
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                InputField(
                    query = query,
                    onQueryChange = { query = it },
                    onSearch = { keyboard?.hide() },
                    expanded = true,
                    onExpandedChange = { if (!it) closeSearch() },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    label = stringResource(R.string.search_hint),
                )
            }
        } else null,
        navigationIcon = {
            if (searching) {
                IconButton(onClick = ::closeSearch) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.search_close))
                }
            }
        },
        actions = {
            if (!searching) {
                IconButton(onClick = { searching = true }) {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.search))
                }
                IconButton(onClick = nav.openSettings) {
                    Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings))
                }
            }
        },
    ) { padding, scrollBehavior ->
        PullToRefresh(
            isRefreshing = (state.scanning || state.refreshing) && state.apps != null,
            refreshTexts = emptyList(),
            topAppBarScrollBehavior = scrollBehavior,
            onRefresh = {
                actions.scanApps()
                actions.refreshStatus()
            },
            modifier = Modifier.padding(top = padding.calculateTopPadding()).fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .overScrollVertical()
                    .scrollEndHaptic(),
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomBarPadding + 24.dp),
            ) {
                if (!searching) {
                    item {
                        AutoAllowCard(
                            checked = state.config?.autoAllowFcm == true,
                            enabled = editable,
                            onChange = actions::setAutoAllow,
                        )
                    }
                }
                item {
                    FilterRow(filter, items, onFilterChange)
                }
                if (state.apps != null && shown.isNotEmpty()) {
                    item { NoteText(stringResource(R.string.apps_count, shown.size, items.size)) }
                }
                when {
                    state.apps == null -> item {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                            InfiniteProgressIndicator()
                        }
                    }
                    shown.isEmpty() -> item {
                        val noProblems = filter == AppFilter.ATTENTION && query.isBlank()
                        EmptyState(
                            title = stringResource(if (noProblems) R.string.apps_no_problems else R.string.apps_no_matches),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        )
                    }
                    else -> itemsIndexed(shown, key = { _, item -> item.app.packageName }) { index, item ->
                        Column(Modifier.groupItem(index, shown.size, COUITheme.colorScheme.cardBackground)) {
                            if (index > 0) RowDivider()
                            AppRowItem(
                                item,
                                enabled = editable,
                                cardListPosition = cardListPositionOf(index, shown.size),
                                onToggle = { actions.setAllowed(item.app, it) },
                                onClick = { nav.openApp(item.app.packageName) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoAllowCard(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    GroupCard(Modifier.padding(top = 8.dp)) {
        CardListGroup {
            item {
                SwitchPreference(
                    title = stringResource(R.string.auto_allow_title),
                    summary = stringResource(R.string.auto_allow_hint),
                    checked = checked,
                    onCheckedChange = onChange,
                    enabled = enabled,
                    startAction = {
                        Icon(
                            painter = painterResource(R.drawable.ic_select_all),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(32.dp).alpha(if (enabled) 1f else 0.4f)
                                .background(Color(0xFF16B878), SquircleShape(10.dp)).padding(5.dp),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun FilterRow(selected: AppFilter, items: List<AppItem>, onSelect: (AppFilter) -> Unit) {
    val colors = ChipDefaults.chipColors(
        containerColor = COUITheme.colorScheme.cardBackground,
        contentColor = COUITheme.colorScheme.labelPrimary,
    )
    Row(
        Modifier.fillMaxWidth()
            .overScrollHorizontal()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (filter in AppFilter.entries) {
            val count = items.count { filter.matches(it) }
            if (filter == AppFilter.ATTENTION && count == 0 && filter != selected) continue
            Chip(
                selected = filter == selected,
                onClick = { onSelect(filter) },
                label = if (items.isEmpty()) stringResource(filter.labelRes) else "${stringResource(filter.labelRes)} $count",
                colors = colors,
                insideMargin = PaddingValues(horizontal = 12.dp),
            )
        }
    }
}

@Composable
fun AppRowItem(
    item: AppItem,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
    cardListPosition: CardListPosition = LocalCardListPosition.current,
) {
    val verdict = item.verdict
    BasicComponent(
        startAction = { AppIcon(item.app.packageName, item.app.label) },
        endActions = { Switch(checked = item.allowed, onCheckedChange = onToggle, enabled = enabled) },
        onClick = onClick,
        cardListPosition = cardListPosition,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CouiText(
                text = item.app.label,
                style = COUITheme.textStyles.headlineXS,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (item.app.includeFcm) {
                Spacer(Modifier.width(6.dp))
                Pill("FCM", COUITheme.colorScheme.containerThemeHalftone, COUITheme.colorScheme.primaryText)
            }
        }
        CouiText(
            text = item.app.packageName,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelSecondary,
        )
        val problem = verdict?.text
        val lastProfile = item.check?.profiles?.maxByOrNull { it.lastPush }
        val lastPush = lastProfile?.lastPush ?: item.check?.lastPush ?: 0
        when {
            problem != null -> CouiText(problem, color = levelColor(verdict.level), style = COUITheme.textStyles.bodyS)
            item.allowed && lastPush > 0 -> CouiText(
                (if (lastProfile != null && lastProfile.user > 0) stringResource(R.string.clone_app, lastProfile.user) + " · " else "") + pushText(lastPush),
                color = COUITheme.colorScheme.primaryText, style = COUITheme.textStyles.bodyS,
            )
        }
    }
}

@Composable
fun AppDetailSheet(
    item: AppItem,
    state: AppUiState,
    actions: AppActions,
    nav: Navigation,
    onDismiss: () -> Unit,
    onTest: () -> Unit,
    show: Boolean = true,
) {
    WindowBottomSheet(
        show = show,
        onDismissRequest = onDismiss,
        showDragHandle = true,
        backgroundColor = COUITheme.colorScheme.backgroundWithCard,
    ) {
        AppDetailContent(
            item,
            editable = state.config != null,
            onToggle = { actions.setAllowed(item.app, it) },
            onOpenSettings = { nav.openAppSettings(item.app.packageName) },
            onExport = {
                onDismiss()
                actions.export(item.app.packageName)
            },
            exportable = state.canExport,
            onTest = onTest.takeIf { !item.check?.profiles.isNullOrEmpty() },
        )
    }
}

/** The sheet's content, apart so screenshot tests can render it without a window. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppDetailContent(
    item: AppItem,
    editable: Boolean,
    onToggle: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onExport: () -> Unit,
    exportable: Boolean,
    modifier: Modifier = Modifier,
    onTest: (() -> Unit)? = null,
) {
    Column(
        modifier.overScrollVertical()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 24.dp),
    ) {
        Row(Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(item.app.packageName, item.app.label, size = 56.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                CouiText(item.app.label, style = COUITheme.textStyles.headlineM)
                CouiText(item.app.packageName, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                if (item.app.includeFcm || item.auto) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (item.app.includeFcm) {
                            Pill(stringResource(R.string.filter_fcm), COUITheme.colorScheme.containerThemeHalftone, COUITheme.colorScheme.primaryText)
                        }
                        if (item.auto) {
                            Pill(stringResource(R.string.auto_allowed), COUITheme.colorScheme.fillThin, COUITheme.colorScheme.labelPrimaryVariant)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        GroupCard {
            SwitchPreference(
                title = stringResource(R.string.allow),
                summary = allowSummary(item),
                checked = item.allowed,
                onCheckedChange = onToggle,
                enabled = editable,
            )
        }
        val check = item.check
        val verdict = item.verdict
        if (check != null && verdict != null) {
            SectionHeader(stringResource(R.string.since_boot))
            GroupCard {
                CardListGroup {
                    item {
                        DetailRow(verdict.notify.level, stringResource(R.string.notifications), verdict.notify.text, verdict.notify.hint)
                    }
                    verdict.cloneNotify?.let {
                        item {
                            DetailRow(it.level, stringResource(R.string.clone_notifications), it.text, it.hint)
                        }
                    }
                    verdict.bucket?.let {
                        item {
                            DetailRow(
                                it.level,
                                stringResource(R.string.standby_bucket),
                                it.text.substringAfter(item.language.text("待机分组：", "Standby bucket: ")),
                                it.hint,
                            )
                        }
                    }
                    for (profile in check.profiles.ifEmpty {
                        listOf(ProfileCheck(0, check.notify, check.blockedChannels, check.lastPush, check.pushCount))
                    }) {
                        item {
                            val title = when {
                                check.profiles.size <= 1 -> stringResource(R.string.push)
                                profile.user == 0 -> stringResource(R.string.primary_app)
                                else -> stringResource(R.string.clone_app, profile.user)
                            }
                            DetailRow(
                                Level.INFO, title,
                                if (profile.lastPush == 0L) stringResource(R.string.push_none)
                                else stringResource(R.string.push_count, pushText(profile.lastPush), profile.pushCount),
                                null,
                            )
                        }
                    }
                    item {
                        DetailRow(
                            Level.INFO, stringResource(R.string.process),
                            when {
                                check.running -> stringResource(R.string.process_running)
                                check.stopped -> stringResource(R.string.process_stopped)
                                else -> stringResource(R.string.process_not_running)
                            },
                            null,
                        )
                    }
                }
            }
            NoteText(stringResource(R.string.push_explanation))
        } else {
            NoteText(
                if (item.allowed) stringResource(R.string.app_waiting) else stringResource(R.string.app_allow_hint),
                Modifier.padding(top = 8.dp),
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onTest != null) {
                TextButton(
                    text = stringResource(R.string.test_title),
                    onClick = onTest,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    maxLines = 2,
                )
            }
            val showExport = item.allowed && exportable
            if (!showExport) {
                TextButton(
                    text = stringResource(R.string.app_settings),
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2,
                )
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stacked = maxWidth / LocalDensity.current.fontScale < 280.dp
                    val buttons: @Composable (Modifier) -> Unit = { btnModifier ->
                        TextButton(
                            text = stringResource(R.string.app_settings),
                            onClick = onOpenSettings,
                            modifier = btnModifier,
                            maxLines = 2,
                        )
                        TextButton(
                            text = stringResource(R.string.export_report),
                            onClick = onExport,
                            modifier = btnModifier,
                            maxLines = 2,
                        )
                    }
                    if (stacked) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { buttons(Modifier.fillMaxWidth()) }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun allowSummary(item: AppItem): String = when {
    item.auto -> stringResource(R.string.allow_auto_hint)
    item.allowed -> stringResource(R.string.allow_enabled_hint)
    item.app.includeFcm -> stringResource(R.string.allow_fcm_hint)
    else -> stringResource(R.string.allow_no_fcm_hint)
}

@Composable
private fun DetailRow(level: Level, title: String, text: String, hint: String?) {
    BasicComponent(startAction = { LevelIcon(level, size = 36.dp) }) {
        CouiText(title, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
        CouiText(text, style = COUITheme.textStyles.bodyXL)
        if (hint != null) {
            CouiText(hint, color = levelColor(level), style = COUITheme.textStyles.bodyS)
        }
    }
}
