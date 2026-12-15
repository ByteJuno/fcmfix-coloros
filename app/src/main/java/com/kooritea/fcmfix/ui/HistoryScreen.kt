package com.kooritea.fcmfix.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.model.History
import com.kooritea.fcmfix.ui.model.HistoryCounts
import com.kooritea.fcmfix.ui.model.HistoryNight
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun HistorySection(state: AppUiState, actions: AppActions) {
    val store = actions.history ?: return
    val data by store.state.collectAsStateWithLifecycle()
    val history = data.history
    val night = history.night
    val scope = rememberCoroutineScope()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    val ready = history.monitorId != 0L && state.report?.status?.monitorId == history.monitorId
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HistoryCard(R.string.history_night) {
            if (!ready) Message(R.string.history_offline)
            if (night != null) OvernightSummary(night)
            if (night?.active != true) Message(R.string.history_night_explain)
            FilledTonalButton(
                enabled = ready && !data.failed && !writing && !state.refreshing && night?.stopping != true,
                onClick = {
                    writing = true
                    scope.launch {
                        store.toggleNight()
                        writing = false
                        actions.refreshStatus()
                    }
                },
            ) {
                val label = when {
                    night?.stopping == true -> R.string.history_night_stopping
                    night?.active == true -> R.string.history_night_stop
                    else -> R.string.history_night_start
                }
                Text(stringResource(label))
            }
        }
        HistoryCard(R.string.history_title) {
            if (data.failed) Message(R.string.history_store_failed)
            if (history.days.isEmpty()) Message(R.string.history_missing) else ActivityReport(state, history)
            Message(R.string.history_privacy)
            TextButton(
                enabled = !writing && (history.days.isNotEmpty() || night != null || data.failed),
                onClick = { confirmClear = true },
            ) { Text(stringResource(R.string.history_clear), color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.history_clear)) },
            text = { Text(stringResource(R.string.history_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    writing = true
                    scope.launch {
                        store.clear()
                        writing = false
                    }
                }) { Text(stringResource(R.string.history_clear), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun HistoryCard(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun OvernightSummary(night: HistoryNight) {
    val start = stamp(night.start)
    val label = if (night.active) stringResource(R.string.history_night_running, start)
    else stringResource(R.string.history_night_result, start, stamp(night.end))
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    if (night.interrupted) Message(R.string.history_night_reboot)
    else if (night.totals.partial) Message(R.string.history_night_partial)
    Metrics(night.totals)
    Text(stringResource(R.string.history_night_timing, duration(night.doze), duration(night.gaps)))
    Text(stringResource(R.string.history_night_burst, night.afterExit))
    if (night.gaps > 0) Message(R.string.history_night_gap)
}

@Composable
private fun ActivityReport(state: AppUiState, history: History) {
    var period by rememberSaveable { mutableIntStateOf(7) }
    val today = LocalDate.now()
    val days = remember(history.days, period, today) {
        (period - 1 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            date to history.days[date]
        }
    }
    val counts = remember(days) { days.mapNotNull { it.second }.reduceOrNull(HistoryCounts::plus) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in listOf(1, 7, 30)) {
            FilterChip(
                selected = period == option,
                onClick = { period = option },
                label = {
                    val label = when (option) {
                        1 -> R.string.history_today
                        7 -> R.string.history_week
                        else -> R.string.history_month
                    }
                    Text(stringResource(label))
                },
            )
        }
    }
    if (counts == null) Message(R.string.history_missing) else {
        if (counts.partial || days.any { it.second == null }) Message(R.string.history_partial)
        Metrics(counts)
        val bars = if (period == 1) {
            val lastHour = Instant.ofEpochMilli(history.sampledAt).atZone(ZoneId.systemDefault()).hour
            (0..lastHour).map { hour ->
                Bar(hour.toString().padStart(2, '0') + ":00", counts.hourly[hour], counts.partial)
            }
        } else {
            val format = DateTimeFormatter.ofPattern("MM/dd")
            days.map { (day, totals) -> Bar(day.format(format), totals?.pushes, totals?.partial == true) }
        }
        Trend(bars, period == 1)
        if (counts.apps.isNotEmpty()) AppRanking(state, counts)
    }
    Text(stringResource(R.string.history_expired, stamp(history.sampledAt)), style = MaterialTheme.typography.labelMedium)
    Message(R.string.history_data_note)
}

private data class Bar(val date: String, val attempts: Int?, val partial: Boolean)

@Composable
private fun Trend(bars: List<Bar>, hourly: Boolean) {
    val maxCount = bars.maxOf { it.attempts ?: 0 }.coerceAtLeast(1)
    val title = if (hourly) R.string.history_hourly else R.string.history_chart
    Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), reverseScrolling = true),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for ((date, attempts, partial) in bars) {
            val count = attempts ?: 0
            val label = when {
                attempts == null || partial && count == 0 -> date + " · " + stringResource(R.string.history_missing)
                partial -> stringResource(R.string.history_chart_count, date, count) + " · " + stringResource(R.string.history_partial)
                else -> stringResource(R.string.history_chart_count, date, count)
            }
            Column(
                Modifier.width(52.dp).clearAndSetSemantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val value = when {
                    attempts == null || partial && count == 0 -> "—"
                    partial -> "≥" + count
                    else -> count.toString()
                }
                Text(value, style = MaterialTheme.typography.labelMedium)
                if (count > 0) {
                    Box(
                        Modifier.width(20.dp).height((56f * count / maxCount).coerceAtLeast(2f).dp)
                            .clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primary),
                    )
                }
                Text(date, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun AppRanking(state: AppUiState, counts: HistoryCounts) {
    val labels = remember(state.apps) { state.apps.orEmpty().associate { it.packageName to it.label } }
    val ranked = remember(counts) { counts.apps.entries.sortedByDescending { it.value } }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.history_rank), style = MaterialTheme.typography.labelLarge)
    for ((app, count) in if (expanded) ranked else ranked.take(5)) {
        val label = labels[app.pkg] ?: app.pkg
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(app.pkg, label, size = 28.dp)
            Text(
                when {
                    app.user < 0 -> stringResource(R.string.history_unresolved, label)
                    app.user == 0 -> label
                    else -> stringResource(R.string.history_user, label, app.user)
                },
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            )
            Text(count.toString(), color = MaterialTheme.colorScheme.primary)
        }
    }
    if (ranked.size > 5) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) stringResource(R.string.history_less) else stringResource(R.string.history_more, ranked.size))
        }
    }
}

@Composable
private fun Metrics(counts: HistoryCounts) {
    Text(stringResource(R.string.history_counts, counts.pushes, counts.off, counts.extensions))
    Text(stringResource(R.string.history_connection, counts.reconnects, counts.stalls, counts.outages))
    if (counts.issueAt > 0L) {
        val res = if (counts.issue == "down") R.string.history_latest_down else R.string.history_latest_stall
        Text(stringResource(res, stamp(counts.issueAt)), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun Message(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
