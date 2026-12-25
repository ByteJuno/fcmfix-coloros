package com.kooritea.fcmfix.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.model.History
import com.kooritea.fcmfix.ui.model.HistoryCounts
import com.kooritea.fcmfix.ui.model.HistoryNight
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.ChipDefaults
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollHorizontal
import io.github.suqi8.coui.kmp.window.WindowDialog
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun HistorySection(state: AppUiState, actions: AppActions, showHistory: Boolean) {
    val store = actions.history ?: return
    val data by store.state.collectAsStateWithLifecycle()
    val history = data.history
    val night = history.night
    val scope = rememberCoroutineScope()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    val ready = history.monitorId != 0L && state.report?.status?.monitorId == history.monitorId
    var period by rememberSaveable { mutableIntStateOf(7) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (!showHistory) {
        SectionHeader(stringResource(R.string.history_night))
        HistoryCard {
            if (data.failed) Message(R.string.history_store_failed)
            else if (!ready) Message(R.string.history_offline)
            if (night != null) OvernightSummary(night)
            if (night?.active != true) Message(R.string.history_night_explain)
            val label = when {
                night?.stopping == true -> R.string.history_night_stopping
                night?.active == true -> R.string.history_night_stop
                else -> R.string.history_night_start
            }
            TextButton(
                text = stringResource(label),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 2,
                colors = ButtonDefaults.textButtonColors(textColor = COUITheme.colorScheme.primaryText),
                enabled = ready && !data.failed && !writing && !state.refreshing && night?.stopping != true,
                onClick = {
                    writing = true
                    scope.launch {
                        store.toggleNight()
                        writing = false
                        actions.refreshStatus()
                    }
                },
            )
        }
        return
    }
    if (data.failed) NoteText(stringResource(R.string.history_store_failed))
    if (history.days.isEmpty()) {
        HistoryCard { Message(R.string.history_missing) }
    } else {
        ActivityReport(
            state, history, period, expanded,
            onPeriod = { period = it }, onToggle = { expanded = !expanded },
        )
    }
    NoteText(stringResource(R.string.history_privacy))
    TextButton(
        text = stringResource(R.string.history_clear),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = ButtonDefaults.textButtonColorsBorderless(
            textColor = COUITheme.colorScheme.error,
            disabledTextColor = COUITheme.colorScheme.disabledNeutral,
        ),
        enabled = !writing && (history.days.isNotEmpty() || night != null || data.failed),
        onClick = { confirmClear = true },
    )
    WindowDialog(
        show = confirmClear,
        onDismissRequest = { confirmClear = false },
        title = stringResource(R.string.history_clear),
        summary = stringResource(R.string.history_confirm),
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(
                text = stringResource(R.string.cancel),
                onClick = { confirmClear = false },
            ),
            positive = DialogButtonBarAction(
                text = stringResource(R.string.history_clear),
                enabled = !writing,
                recommended = true,
                onClick = {
                    confirmClear = false
                    writing = true
                    scope.launch {
                        store.clear()
                        writing = false
                    }
                },
            ),
            recommendedColors = ButtonDefaults.textButtonColorsPrimary(
                color = COUITheme.colorScheme.error,
                textColor = COUITheme.colorScheme.labelOnColor,
            ),
        )
    }
}

@Composable
private fun HistoryCard(content: @Composable ColumnScope.() -> Unit) {
    GroupCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun OvernightSummary(night: HistoryNight) {
    val start = stamp(night.start)
    val label = if (night.active) stringResource(R.string.history_night_running, start)
    else stringResource(R.string.history_night_result, start, stamp(night.end))
    Text(label, style = COUITheme.textStyles.buttonM, color = COUITheme.colorScheme.primaryText)
    if (night.interrupted) Message(R.string.history_night_reboot)
    else if (night.totals.partial) Message(R.string.history_night_partial)
    Text(stringResource(R.string.history_counts, night.totals.pushes, night.totals.off, night.totals.extensions), style = COUITheme.textStyles.bodyM)
    Connection(night.totals)
    Text(stringResource(R.string.history_night_timing, duration(night.doze), duration(night.gaps)))
    Text(stringResource(R.string.history_night_burst, night.afterExit))
    if (night.gaps > 0) Message(R.string.history_night_gap)
}

@Composable
private fun ActivityReport(
    state: AppUiState,
    history: History,
    period: Int,
    expanded: Boolean,
    onPeriod: (Int) -> Unit,
    onToggle: () -> Unit,
) {
    val today = LocalDate.now()
    val days = remember(history.days, period, today) {
        (period - 1 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            date to history.days[date]
        }
    }
    val counts = remember(days) { days.mapNotNull { it.second }.reduceOrNull(HistoryCounts::plus) }
    HistoryCard {
        val chipColors = ChipDefaults.chipColors(
            containerColor = COUITheme.colorScheme.fillThin,
            contentColor = COUITheme.colorScheme.labelPrimary,
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for ((length, label) in listOf(1 to R.string.history_today, 7 to R.string.history_week, 30 to R.string.history_month)) {
                Chip(
                    selected = period == length, label = stringResource(label),
                    onClick = { onPeriod(length) }, colors = chipColors, insideMargin = PaddingValues(horizontal = 12.dp),
                )
            }
        }
        if (counts == null) Message(R.string.history_missing) else {
            if (counts.partial || days.any { it.second == null }) Message(R.string.history_partial)
            Totals(counts)
            RowDivider(startIndent = 0.dp)
            val bars = if (period == 1) {
                val lastHour = Instant.ofEpochMilli(history.sampledAt).atZone(ZoneId.systemDefault()).hour
                (0..lastHour).map { hour ->
                    Bar(hour.toString().padStart(2, '0') + ":00", counts.hourly[hour], counts.partial)
                }
            } else {
                val format = DateTimeFormatter.ofPattern("MM/dd")
                days.map { (day, totals) -> Bar(day.format(format), totals?.pushes, totals?.partial == true) }
            }
            androidx.compose.runtime.key(period) { Trend(bars, period == 1) }
            Connection(counts)
        }
    }
    if (counts != null && counts.apps.isNotEmpty()) {
        SectionHeader(stringResource(R.string.history_rank))
        HistoryCard { AppRanking(state, counts, expanded, onToggle) }
    }
    NoteText(stringResource(R.string.history_expired, stamp(history.sampledAt)) + "\n" + stringResource(R.string.history_data_note))
}

@Composable
private fun Totals(counts: HistoryCounts) {
    val totals = listOf(
        R.string.diagnostics_attempts to counts.pushes,
        R.string.diagnostics_off to counts.off,
        R.string.diagnostics_extensions to counts.extensions,
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth / LocalDensity.current.fontScale < 288.dp || totals.any { it.second >= 100_000 }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                totals.forEach { (label, value) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(label), Modifier.weight(1f), style = COUITheme.textStyles.bodyM)
                        Text(value.toString(), style = COUITheme.textStyles.headlineS.tabular(), color = COUITheme.colorScheme.primaryText)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                totals.forEachIndexed { index, (label, value) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            value.toString(), style = COUITheme.textStyles.displayXS.tabular(),
                            color = if (index == 0) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary,
                        )
                        Text(stringResource(label), style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
                    }
                }
            }
        }
    }
}

private data class Bar(val date: String, val attempts: Int?, val partial: Boolean)

@Composable
private fun Trend(bars: List<Bar>, hourly: Boolean) {
    val maxCount = bars.maxOf { it.attempts ?: 0 }.coerceAtLeast(1)
    val title = if (hourly) R.string.history_hourly else R.string.history_chart
    Text(stringResource(title), style = COUITheme.textStyles.buttonM)
    val minimum = 42.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(
        Modifier.fillMaxWidth().overScrollHorizontal().horizontalScroll(rememberScrollState(), reverseScrolling = true),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.Bottom,
    ) {
        for ((index, bar) in bars.withIndex()) {
            val (date, attempts, partial) = bar
            val count = attempts ?: 0
            val label = when {
                attempts == null || partial && count == 0 -> date + " · " + stringResource(R.string.history_missing)
                partial -> stringResource(R.string.history_chart_count, date, count) + " · " + stringResource(R.string.history_partial)
                else -> stringResource(R.string.history_chart_count, date, count)
            }
            Column(
                Modifier.widthIn(min = minimum).clearAndSetSemantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val value = when {
                    attempts == null || partial && count == 0 -> "—"
                    partial -> "≥" + count
                    else -> count.toString()
                }
                Text(value, style = COUITheme.textStyles.description.tabular())
                if (count > 0) {
                    Box(
                        Modifier.width(16.dp).height((74f * count / maxCount).coerceAtLeast(2f).dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(COUITheme.colorScheme.primary.copy(alpha = if (index == bars.lastIndex) 1f else 0.52f)),
                    )
                }
                Text(date, style = COUITheme.textStyles.bodyXS.tabular(), color = COUITheme.colorScheme.labelSecondary)
            }
        }
    }
}

@Composable
private fun AppRanking(state: AppUiState, counts: HistoryCounts, expanded: Boolean, onToggle: () -> Unit) {
    val labels = remember(state.apps) { state.apps.orEmpty().associate { it.packageName to it.label } }
    val ranked = remember(counts) { counts.apps.entries.sortedByDescending { it.value } }
    val top = ranked.first().value.coerceAtLeast(1)
    for ((app, count) in if (expanded) ranked else ranked.take(5)) {
        val label = labels[app.pkg] ?: app.pkg
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(app.pkg, label, size = 34.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    when {
                        app.user < 0 -> stringResource(R.string.history_unresolved, label)
                        app.user == 0 -> label
                        else -> stringResource(R.string.history_user, label, app.user)
                    },
                    style = COUITheme.textStyles.bodyM,
                )
                LinearProgressIndicator(
                    progress = count.toFloat() / top,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(count.toString(), style = COUITheme.textStyles.buttonL.tabular())
        }
    }
    if (ranked.size > 5) {
        TextButton(
            text = if (expanded) stringResource(R.string.history_less) else stringResource(R.string.history_more, ranked.size),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColorsBorderless(),
            onClick = onToggle,
        )
    }
}

@Composable
private fun Connection(counts: HistoryCounts) {
    Text(
        stringResource(R.string.history_connection, counts.reconnects, counts.stalls, counts.outages),
        style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary,
    )
    if (counts.issueAt > 0L) {
        val res = if (counts.issue == "down") R.string.history_latest_down else R.string.history_latest_stall
        Text(stringResource(res, stamp(counts.issueAt)), color = COUITheme.colorScheme.error)
    }
}

@Composable
private fun Message(@StringRes text: Int) {
    Text(stringResource(text), style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
}

@Composable
private fun duration(ms: Long): String = if (ms >= 3_600_000L) {
    stringResource(R.string.history_night_hour, ms / 3_600_000L, ms / 60_000L % 60)
} else {
    stringResource(R.string.history_night_minute, ms / 60_000L, ms / 1000L % 60)
}

@Composable
private fun stamp(wall: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val format = remember(locale) { DateTimeFormatter.ofPattern("MM-dd HH:mm", locale) }
    return Instant.ofEpochMilli(wall).atZone(ZoneId.systemDefault()).format(format)
}
