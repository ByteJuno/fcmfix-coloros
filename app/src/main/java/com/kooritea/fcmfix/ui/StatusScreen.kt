package com.kooritea.fcmfix.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.model.HookComparison
import com.kooritea.fcmfix.ui.model.Page
import com.kooritea.fcmfix.ui.model.Row
import com.kooritea.fcmfix.ui.model.RowAction
import com.kooritea.fcmfix.ui.model.RowKind
import com.kooritea.fcmfix.ui.model.Summary
import com.kooritea.fcmfix.ui.theme.levelColor
import com.kooritea.fcmfix.util.SelfCheck.Level
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ExpandableGroupArrow
import io.github.suqi8.coui.kmp.basic.ExpandableGroupContent
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.InfiniteProgressIndicator
import io.github.suqi8.coui.kmp.basic.PullToRefresh
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.VerticalDivider
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.launch

/** A page's rows as cards: each section's checks share one card; notes stand alone. */
sealed interface Block {
    data class Header(val title: String) : Block
    data class Checks(val rows: List<Row>) : Block
    data class Note(val text: String) : Block
}

fun blocks(rows: List<Row>): List<Block> {
    val blocks = ArrayList<Block>()
    var checks = ArrayList<Row>()
    fun flush() {
        if (checks.isNotEmpty()) blocks += Block.Checks(checks)
        checks = ArrayList()
    }
    for (row in rows) {
        when (row.kind) {
            RowKind.SECTION -> {
                flush()
                blocks += Block.Header(row.title)
            }
            RowKind.NOTE -> {
                flush()
                blocks += Block.Note(row.detail)
            }
            RowKind.CHECK, RowKind.EVENT -> checks += row
        }
    }
    flush()
    return blocks
}

private data class CheckSection(val title: String, val rows: List<Row>, val notes: List<String>)

private fun checkSections(blocks: List<Block>): List<CheckSection> {
    val sections = ArrayList<CheckSection>()
    var title = ""
    var rows = ArrayList<Row>()
    var notes = ArrayList<String>()
    fun flush() {
        if (title.isNotEmpty() || rows.isNotEmpty() || notes.isNotEmpty()) {
            sections += CheckSection(title, rows, notes)
        }
        title = ""
        rows = ArrayList()
        notes = ArrayList()
    }
    for (block in blocks) {
        when (block) {
            is Block.Header -> {
                flush()
                title = block.title
            }
            is Block.Checks -> rows += block.rows
            is Block.Note -> notes += block.text
        }
    }
    flush()
    return sections
}

@Composable
fun StatusTab(
    state: AppUiState,
    actions: AppActions,
    nav: Navigation,
    modifier: Modifier = Modifier,
    bottomBarPadding: Dp = 0.dp,
    onOpenApps: (AppFilter) -> Unit = {},
) {
    val report = state.report
    var systemExpanded by rememberSaveable { mutableStateOf(false) }
    var toggledSections by rememberSaveable { mutableStateOf(emptySet<Int>()) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val overviewBlocks = remember(report) {
        report?.let { blocks(it.rows(Page.OVERVIEW).filterNot { row -> row.technical }) }.orEmpty()
    }
    val checkSections = remember(overviewBlocks) { checkSections(overviewBlocks) }

    fun sectionHasIssue(section: CheckSection): Boolean =
        section.rows.any { it.problem || it.level == Level.FAIL || it.level == Level.WARN || it.level == Level.UNKNOWN }

    fun isExpanded(index: Int, hasIssue: Boolean): Boolean =
        if (index in toggledSections) !hasIssue else hasIssue

    fun toggleSection(index: Int) {
        toggledSections = if (index in toggledSections) toggledSections - index else toggledSections + index
    }

    // Item 0 is the hero card, item 1 is the section header, and items 2+ are the check section cards.
    fun ensureExpandedAndScroll(index: Int) {
        if (index !in checkSections.indices) return
        if (!isExpanded(index, sectionHasIssue(checkSections[index]))) {
            toggleSection(index)
        }
        scope.launch { listState.animateScrollToItem(2 + index) }
    }

    TabScaffold(
        title = stringResource(R.string.app_name),
        modifier = modifier,
        largeTitle = true,
        actions = {
            IconButton(onClick = actions::refreshStatus, enabled = !state.refreshing) {
                if (state.refreshing) {
                    InfiniteProgressIndicator(size = 22.dp)
                } else {
                    Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.refresh))
                }
            }
            IconButton(onClick = nav.openSettings) {
                Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings))
            }
        },
    ) { padding, scrollBehavior ->
        PullToRefresh(
            isRefreshing = state.refreshing,
            onRefresh = actions::refreshStatus,
            refreshTexts = emptyList(),
            topAppBarScrollBehavior = scrollBehavior,
            modifier = Modifier.padding(top = padding.calculateTopPadding()).fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .overScrollVertical()
                    .scrollEndHaptic(),
                state = listState,
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomBarPadding + 24.dp),
            ) {
                item {
                    GroupCard(Modifier.padding(top = 8.dp)) {
                        StatusSummary(if (state.loading) null else report?.summary())
                        if (!state.loading && report != null) {
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            StatusMetrics(
                                state = state,
                                onOpenAllowed = { count -> onOpenApps(if (count == 0) AppFilter.FCM else AppFilter.ALLOWED) },
                                onOpenHooks = { if (checkSections.isNotEmpty()) ensureExpandedAndScroll(0) },
                                onOpenAttention = {
                                    val firstProblem = checkSections.indexOfFirst { section ->
                                        section.rows.any { it.problem }
                                    }
                                    when {
                                        firstProblem >= 0 -> ensureExpandedAndScroll(firstProblem)
                                        report.status.apps.isNullOrEmpty() -> onOpenApps(AppFilter.FCM)
                                        else -> onOpenApps(AppFilter.ATTENTION)
                                    }
                                },
                            )
                        }
                    }
                }
                if (report == null || state.loading) return@LazyColumn
                if (checkSections.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.status_checks)) }
                    checkSections.forEachIndexed { sectionIndex, section ->
                        item {
                            val hasIssue = sectionHasIssue(section)
                            val sectionLevel = when {
                                section.rows.any { it.level == Level.FAIL } -> Level.FAIL
                                section.rows.any { it.level == Level.WARN } -> Level.WARN
                                section.rows.any { it.level == Level.UNKNOWN } -> Level.UNKNOWN
                                else -> Level.OK
                            }
                            val counted = section.rows.filter { it.action != RowAction.FcmDiagnostics }
                            val checkCount = counted.size.coerceAtLeast(section.rows.size)
                            val problemCount = section.rows.count { it.problem }
                            val expanded = isExpanded(sectionIndex, hasIssue)
                            Column(Modifier.padding(top = if (sectionIndex > 0) 10.dp else 0.dp)) {
                                GroupCard {
                                    BasicComponent(
                                        startAction = { LevelIcon(sectionLevel, size = 36.dp) },
                                        endActions = { ExpandableGroupArrow(expanded = expanded) },
                                        onClick = { toggleSection(sectionIndex) },
                                    ) {
                                        if (section.title.isNotEmpty()) {
                                            Text(section.title, style = COUITheme.textStyles.headlineXS)
                                        }
                                        val summaryText = when {
                                            problemCount > 0 -> stringResource(R.string.status_section_issues, problemCount, checkCount)
                                            sectionLevel == Level.UNKNOWN -> stringResource(R.string.status_section_unknown, checkCount)
                                            else -> stringResource(R.string.status_section_ok, checkCount)
                                        }
                                        Text(
                                            summaryText,
                                            style = COUITheme.textStyles.bodyS,
                                            color = if (hasIssue) levelColor(sectionLevel) else COUITheme.colorScheme.labelSecondary,
                                        )
                                    }
                                    ExpandableGroupContent(expanded = expanded) {
                                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                        CardListGroup {
                                            for (row in section.rows) {
                                                item {
                                                    val check = if (row.action == RowAction.ReconnectFcm && state.cooldown > 0) {
                                                        row.copy(hint = stringResource(R.string.reconnect_countdown, state.cooldown), action = null)
                                                    } else row
                                                    val displayCheck = if (check.action == RowAction.FcmDiagnostics) {
                                                        check.copy(detail = stringResource(R.string.fcm_diagnostics_short))
                                                    } else check
                                                    val action = displayCheck.action
                                                    CheckRowItem(displayCheck, onClick = action?.let { { nav.run(it) } })
                                                }
                                            }
                                        }
                                    }
                                }
                                for (note in section.notes) {
                                    NoteText(note)
                                }
                            }
                        }
                    }
                }
                val urgentComparison = state.comparison?.takeIf { it.newFailures.isNotEmpty() }
                val baselineComparison = state.comparison?.takeIf { it.newFailures.isEmpty() }
                urgentComparison?.let { comparison ->
                    item { HookComparisonCard(comparison, actions::exportCompatibility) }
                }
                if (report.status.truncated) item { NoteText(stringResource(R.string.check_truncated)) }
                item { SectionHeader(stringResource(R.string.feedback)) }
                item {
                    val technicalRows = remember(report) {
                        report.rows.filter { it.technical && it.kind == RowKind.CHECK }
                    }
                    TroubleshootingCard(
                        technicalRows = technicalRows,
                        baselineComparison = baselineComparison,
                        systemExpanded = systemExpanded,
                        onToggleSystem = { systemExpanded = !systemExpanded },
                        onCopy = nav.copy,
                        onExport = actions::startExport,
                        onExportCompatibility = actions::exportCompatibility,
                    )
                }
            }
        }
    }
}

/** The verdict at the top: the first problem, or the FCM connection when all is well. */
@Composable
private fun StatusSummary(summary: Summary?) {
    val colors = COUITheme.colorScheme
    val textStyles = COUITheme.textStyles
    val level = summary?.level ?: Level.UNKNOWN
    val statusColor = levelColor(level)
    val tint = if (level == Level.WARN || level == Level.FAIL) statusColor else colors.primary
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.12f), tint.copy(alpha = 0.03f), Color.Transparent)))
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.status_overview), style = textStyles.bodyS, color = colors.labelSecondary)
                Text(summary?.title ?: stringResource(R.string.checking), style = textStyles.displayXS)
            }
            Spacer(Modifier.width(12.dp))
            if (summary == null) {
                InfiniteProgressIndicator(size = 40.dp, strokeWidth = 3.dp)
            } else {
                Box(
                    Modifier.size(58.dp).background(statusColor.copy(alpha = 0.10f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(44.dp).background(statusColor.copy(alpha = 0.16f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(levelIcon(level)), contentDescription = null, tint = statusColor, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
        summary?.detail?.let {
            Spacer(Modifier.height(10.dp))
            Text(it.substringBefore('\n'), style = textStyles.bodyM, color = colors.labelPrimaryVariant)
        }
        summary?.footer?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = textStyles.bodyXS, color = colors.labelSecondary)
        }
    }
}

private data class MetricEntry(val labelRes: Int, val value: Int?, val onClick: (() -> Unit)?)

@Composable
private fun StatusMetrics(
    state: AppUiState,
    onOpenAllowed: (Int?) -> Unit,
    onOpenHooks: () -> Unit,
    onOpenAttention: () -> Unit,
) {
    val status = state.report?.status
    val hooks = status?.takeIf { it.answered }?.hooks?.values?.sumOf { it.active?.size ?: 0 }
    val allowed = remember(state.config, state.apps) {
        state.config?.let { config -> state.apps?.count { config.allows(it.packageName, it.includeFcm) } }
    }
    val problems = state.report?.problems?.size
    val hasAttentionTarget = remember(state.config, state.apps, state.report) {
        (problems ?: 0) > 0 || appItems(state).any { it.attention }
    }
    val metrics = listOf(
        MetricEntry(R.string.metric_allowed, allowed, if (state.apps != null) ({ onOpenAllowed(allowed) }) else null),
        MetricEntry(R.string.metric_hooks, hooks, onOpenHooks.takeIf { hooks != null }),
        MetricEntry(R.string.metric_attention, problems, onOpenAttention.takeIf { hasAttentionTarget }),
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth / LocalDensity.current.fontScale < 300.dp) {
            Column {
                for (entry in metrics) {
                    BasicComponent(
                        title = stringResource(entry.labelRes),
                        endActions = { MetricValue(entry) },
                        onClick = entry.onClick,
                    )
                }
            }
        } else {
            val cellShape = SquircleShape(14.dp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                metrics.forEachIndexed { index, entry ->
                    if (index > 0) VerticalDivider(Modifier.height(28.dp))
                    val clickable = entry.onClick?.let { Modifier.clickable(onClick = it) } ?: Modifier
                    Column(
                        Modifier.weight(1f)
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                            .clip(cellShape)
                            .then(clickable)
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        MetricValue(entry)
                        Text(
                            stringResource(entry.labelRes),
                            style = COUITheme.textStyles.bodyXS,
                            color = COUITheme.colorScheme.labelSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricValue(entry: MetricEntry) {
    val color = when {
        entry.value == null -> COUITheme.colorScheme.labelSecondary
        entry.labelRes == R.string.metric_attention && entry.value > 0 -> levelColor(Level.WARN)
        entry.onClick != null -> COUITheme.colorScheme.primaryText
        else -> COUITheme.colorScheme.labelPrimary
    }
    Text(entry.value?.toString() ?: "—", style = COUITheme.textStyles.displayXS.tabular(), color = color)
}

@Composable
private fun TroubleshootingCard(
    technicalRows: List<Row>,
    baselineComparison: HookComparison?,
    systemExpanded: Boolean,
    onToggleSystem: () -> Unit,
    onCopy: () -> Unit,
    onExport: () -> Unit,
    onExportCompatibility: () -> Unit,
) {
    val hasSystemDetails = technicalRows.isNotEmpty() || baselineComparison != null
    GroupCard {
        CardListGroup {
            item {
                ArrowPreference(
                    title = stringResource(R.string.export_full),
                    summary = stringResource(R.string.export_row_hint),
                    startAction = { StatusActionIcon(R.drawable.ic_report, Color(0xFF367FF6)) },
                    onClick = onExport,
                )
            }
            item {
                ArrowPreference(
                    title = stringResource(R.string.copy_results),
                    summary = stringResource(R.string.copy_row_hint),
                    startAction = { StatusActionIcon(R.drawable.ic_copy, Color(0xFF16B878)) },
                    onClick = onCopy,
                )
            }
            if (hasSystemDetails) {
                item {
                    BasicComponent(
                        title = stringResource(R.string.system_details),
                        summary = stringResource(R.string.system_details_hint),
                        startAction = { StatusActionIcon(R.drawable.ic_level_info, Color(0xFF596477)) },
                        onClick = onToggleSystem,
                        endActions = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    stringResource(if (systemExpanded) R.string.collapse else R.string.expand),
                                    color = COUITheme.colorScheme.primaryText,
                                    style = COUITheme.textStyles.buttonM,
                                )
                                ExpandableGroupArrow(
                                    expanded = systemExpanded,
                                    color = COUITheme.colorScheme.primaryText,
                                )
                            }
                        },
                    )
                }
            }
        }
        if (hasSystemDetails) {
            ExpandableGroupContent(expanded = systemExpanded) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                if (baselineComparison != null) {
                    HookComparisonContent(baselineComparison, onExportCompatibility)
                    if (technicalRows.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    }
                }
                if (technicalRows.isNotEmpty()) {
                    CardListGroup {
                        for (row in technicalRows) {
                            item { CheckRowItem(row) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusActionIcon(@DrawableRes icon: Int, color: Color) {
    Icon(
        painter = painterResource(icon),
        contentDescription = null,
        tint = Color.White,
        modifier = Modifier.size(32.dp)
            .background(color, SquircleShape(10.dp))
            .padding(5.dp),
    )
}
