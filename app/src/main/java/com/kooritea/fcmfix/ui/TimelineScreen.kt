package com.kooritea.fcmfix.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.model.Page
import com.kooritea.fcmfix.ui.model.Row
import com.kooritea.fcmfix.ui.model.RowKind
import com.kooritea.fcmfix.ui.theme.eventColor
import com.kooritea.fcmfix.util.SelfCheck.EventKind
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.ChipDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.InfiniteProgressIndicator
import io.github.suqi8.coui.kmp.basic.PullToRefresh
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic

enum class EventFilter(val labelRes: Int, val kinds: Set<EventKind>) {
    FCM(R.string.event_fcm, setOf(EventKind.FCM_UP, EventKind.FCM_RECONNECT, EventKind.FCM_DOWN, EventKind.FCM_INFO)),
    NETWORK(R.string.event_network, setOf(EventKind.NETWORK)),
    DEVICE(R.string.event_device, setOf(EventKind.SCREEN, EventKind.DOZE)),
    PUSH(R.string.push, setOf(EventKind.PUSH)),
}

data class TimelineDay(val label: String, val events: List<Row>)

/** The EVENTS rows as notes above, one group per day, and the ring-overflow notes below. */
data class Timeline(val intro: List<String>, val days: List<TimelineDay>, val notes: List<String>)

fun timeline(rows: List<Row>): Timeline {
    val intro = ArrayList<String>()
    val days = ArrayList<TimelineDay>()
    val notes = ArrayList<String>()
    var label: String? = null
    var events = ArrayList<Row>()
    var seenTitle = false
    for (row in rows) {
        when (row.kind) {
            RowKind.SECTION -> {
                // The first section is the page title, "最近事件"; the others are days.
                if (!seenTitle) {
                    seenTitle = true
                    continue
                }
                label?.let { days += TimelineDay(it, events) }
                label = row.title
                events = ArrayList()
            }
            RowKind.NOTE -> if (label == null) intro += row.detail else notes += row.detail
            RowKind.EVENT -> events += row
            RowKind.CHECK -> Unit
        }
    }
    label?.let { days += TimelineDay(it, events) }
    return Timeline(intro, days, notes)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TimelineTab(
    state: AppUiState,
    actions: AppActions,
    nav: Navigation,
    modifier: Modifier = Modifier,
    bottomBarPadding: Dp = 0.dp,
) {
    var hidden by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val rows = state.report?.rows(Page.EVENTS).orEmpty()
    val timeline = remember(rows) { timeline(rows) }
    TabScaffold(
        title = stringResource(R.string.tab_timeline),
        modifier = modifier,
        largeTitle = true,
        actions = {
            IconButton(onClick = actions::refreshStatus) { Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.refresh)) }
            IconButton(onClick = nav.openSettings) { Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings)) }
        },
    ) { padding, scrollBehavior ->
        PullToRefresh(
            isRefreshing = state.refreshing && !state.loading,
            refreshTexts = emptyList(),
            topAppBarScrollBehavior = scrollBehavior,
            onRefresh = actions::refreshStatus,
            modifier = Modifier.padding(top = padding.calculateTopPadding()).fillMaxSize(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .overScrollVertical()
                    .scrollEndHaptic(),
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomBarPadding + 24.dp),
            ) {
                item {
                    val chipColors = ChipDefaults.chipColors(
                        containerColor = COUITheme.colorScheme.cardBackground,
                        selectedContainerColor = COUITheme.colorScheme.containerThemeHalftone,
                        contentColor = COUITheme.colorScheme.labelSecondary,
                        selectedContentColor = COUITheme.colorScheme.primaryText,
                    )
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (filter in EventFilter.entries) {
                            val shown = filter.name !in hidden
                            Chip(
                                selected = shown,
                                onClick = { hidden = if (shown) hidden + filter.name else hidden - filter.name },
                                label = stringResource(filter.labelRes),
                                colors = chipColors,
                                insideMargin = PaddingValues(horizontal = 12.dp),
                            )
                        }
                    }
                }
                when {
                    state.loading -> item {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                            InfiniteProgressIndicator()
                        }
                    }
                    rows.isEmpty() -> item {
                        NoteText(stringResource(R.string.timeline_unavailable))
                    }
                    else -> {
                        val kinds = EventFilter.entries.filter { it.name in hidden }.flatMap { it.kinds }.toSet()
                        if (timeline.days.isNotEmpty() && timeline.days.all { day -> day.events.all { it.eventKind in kinds } }) {
                            item {
                                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(R.string.timeline_empty_filter), style = COUITheme.textStyles.bodyXL)
                                    TextButton(
                                        text = stringResource(R.string.filter_reset),
                                        onClick = { hidden = emptySet() },
                                        colors = ButtonDefaults.textButtonColorsBorderless(),
                                    )
                                }
                            }
                        }
                        for (day in timeline.days) {
                            val events = day.events.filter { it.eventKind !in kinds }
                            if (events.isEmpty()) continue
                            stickyHeader {
                                SectionHeader(day.label, Modifier.background(COUITheme.colorScheme.backgroundWithCard))
                            }
                            itemsIndexed(events) { index, row -> EventItem(row, index, events.size) }
                        }
                        timeline.notes.forEach { item { NoteText(it) } }
                        timeline.intro.forEach { item { NoteText(it) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun EventItem(row: Row, index: Int, count: Int) {
    val color = eventColor(row.eventKind)
    val divider = COUITheme.colorScheme.divider
    Row(
        Modifier.fillMaxWidth().groupItem(index, count, COUITheme.colorScheme.cardBackground)
            .drawBehind {
                val dot = Offset(22.dp.toPx(), center.y)
                val gap = 8.dp.toPx()
                if (index > 0) drawLine(divider, Offset(dot.x, 0f), dot.copy(y = dot.y - gap), 1.dp.toPx())
                if (index < count - 1) drawLine(divider, dot.copy(y = dot.y + gap), Offset(dot.x, size.height), 1.dp.toPx())
                drawCircle(color.copy(alpha = 0.14f), 8.dp.toPx(), dot)
                drawCircle(color, 4.dp.toPx(), dot)
            }
            .padding(start = 42.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(row.detail, Modifier.weight(1f), style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelPrimary)
        Text(
            row.title,
            style = COUITheme.textStyles.bodyXS.tabular().copy(fontFamily = FontFamily.Monospace),
            color = COUITheme.colorScheme.labelSecondary,
            softWrap = false,
        )
    }
}
