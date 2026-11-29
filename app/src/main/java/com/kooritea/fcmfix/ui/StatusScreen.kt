package com.kooritea.fcmfix.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.model.Page
import com.kooritea.fcmfix.ui.model.Row
import com.kooritea.fcmfix.ui.model.RowKind
import com.kooritea.fcmfix.ui.model.Summary
import com.kooritea.fcmfix.ui.theme.levelColor
import com.kooritea.fcmfix.util.SelfCheck.Level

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusTab(state: AppUiState, actions: AppActions, nav: Navigation, modifier: Modifier = Modifier) {
    val report = state.report
    var systemExpanded by rememberSaveable { mutableStateOf(false) }
    TabScaffold(
        title = { Text("FCMFix") },
        modifier = modifier,
        actions = {
            IconButton(onClick = actions::refreshStatus) { Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.refresh)) }
            IconButton(onClick = nav.openSettings) { Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings)) }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing && !state.loading,
            onRefresh = actions::refreshStatus,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item { SummaryCard(if (state.loading) null else report?.summary()) }
                if (report == null || state.loading) return@LazyColumn
                item { StatusMetrics(state) }
                for (block in blocks(report.rows(Page.OVERVIEW).filterNot { it.technical })) {
                    when (block) {
                        is Block.Header -> item { SectionHeader(block.title) }
                        is Block.Note -> item { NoteText(block.text) }
                        is Block.Checks -> item {
                            GroupCard {
                                block.rows.forEachIndexed { index, row ->
                                    if (index > 0) RowDivider()
                                    val action = row.action
                                    CheckRowItem(
                                        row,
                                        if (action != null) Modifier.clickable { nav.run(action) } else Modifier,
                                    )
                                }
                            }
                        }
                    }
                }
                if (report.rows.any { it.technical }) {
                    item { SectionHeader(stringResource(R.string.system_details)) }
                    item {
                        GroupCard {
                            ListItem(
                                modifier = Modifier.clickable { systemExpanded = !systemExpanded },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                headlineContent = { Text(stringResource(R.string.system_details_hint)) },
                                trailingContent = {
                                    TextButton(onClick = { systemExpanded = !systemExpanded }) {
                                        Text(stringResource(if (systemExpanded) R.string.collapse else R.string.expand))
                                    }
                                },
                            )
                            if (systemExpanded) {
                                report.rows.filter { it.technical && it.kind == RowKind.CHECK }.forEach { CheckRowItem(it) }
                            }
                        }
                    }
                }
                item { SectionHeader(stringResource(R.string.feedback)) }
                item { FeedbackCard(onCopy = nav.copy, onExport = actions::startExport) }
            }
        }
    }
}

/** The verdict at the top: the first problem, or the FCM connection when all is well. */
@Composable
fun SummaryCard(summary: Summary?, modifier: Modifier = Modifier) {
    val level = summary?.level ?: Level.UNKNOWN
    val tint = levelColor(level).copy(alpha = if (summary == null) 0f else 0.12f)
    Card(
        modifier.fillMaxWidth().padding(16.dp),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = tint.compositeOver(MaterialTheme.colorScheme.surfaceBright)),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.Top) {
            if (summary == null) {
                CircularProgressIndicator(Modifier.size(48.dp).padding(6.dp), strokeWidth = 3.dp)
            } else {
                LevelIcon(level, size = 48.dp)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.status_overview), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    summary?.title ?: stringResource(R.string.checking),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                summary?.detail?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it.substringBefore('\n'), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                summary?.footer?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun StatusMetrics(state: AppUiState) {
    val status = state.report?.status
    val hooks = status?.hooks?.values?.sumOf { it.active?.size ?: 0 }
    val allowed = state.config?.let { config -> state.apps?.count { config.allows(it.packageName, it.includeFcm) } }
    val metrics = listOf(
        R.string.metric_allowed to allowed,
        R.string.metric_hooks to if (status?.answered == true) hooks else null,
        R.string.metric_attention to state.report?.problems?.size,
    )
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (maxWidth / LocalDensity.current.fontScale < 300.dp) {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceBright, CardShape).padding(16.dp)) {
                metrics.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(value?.toString() ?: "—", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                metrics.forEach { (label, value) ->
                    Column(
                        Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceBright, RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 16.dp),
                    ) {
                        Text(value?.toString() ?: "—", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeedbackCard(onCopy: () -> Unit, onExport: () -> Unit) {
    GroupCard {
        Text(
            stringResource(R.string.feedback_hint),
            Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onCopy, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(painterResource(R.drawable.ic_copy), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.copy_results))
            }
            FilledTonalButton(onClick = onExport, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(painterResource(R.drawable.ic_report), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.export_full))
            }
        }
    }
}
