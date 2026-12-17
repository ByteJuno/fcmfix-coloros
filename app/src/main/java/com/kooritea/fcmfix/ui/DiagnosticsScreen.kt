package com.kooritea.fcmfix.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.model.DeliveryTest
import com.kooritea.fcmfix.ui.model.DiagnosticEvent
import com.kooritea.fcmfix.ui.model.ReportLanguage
import io.github.suqi8.coui.kmp.anim.COUIMoveEaseEasing
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.InfiniteProgressIndicator
import io.github.suqi8.coui.kmp.basic.InputView
import io.github.suqi8.coui.kmp.basic.InputViewDefaults
import io.github.suqi8.coui.kmp.basic.PullToRefresh
import io.github.suqi8.coui.kmp.basic.SegmentButton
import io.github.suqi8.coui.kmp.basic.SegmentButtonDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.cardListPositionOf
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

private data class Target(val pkg: String, val title: String, val user: Int, val notify: Int, val lastPush: Long)

@Composable
fun DiagnosticsTab(
    state: AppUiState,
    actions: AppActions,
    modifier: Modifier,
    initialPackage: String? = null,
    bottomBarPadding: Dp = 0.dp,
    onOpenSettings: () -> Unit = {},
    onChoosingChange: (Boolean) -> Unit = {},
) {
    val status = state.report?.status
    val locale = LocalConfiguration.current.locales[0]
    val language = remember(locale) { ReportLanguage(locale) }
    val targets = remember(status, state.apps, language) {
        val labels = state.apps.orEmpty().associate { it.packageName to it.label }
        status?.appChecks.orEmpty().flatMap { (pkg, check) ->
            check.profiles.map { profile ->
                val label = labels[pkg] ?: pkg
                val suffix = if (profile.user == 0) "" else language.text(" · 分身 #", " · Clone #") + profile.user
                Target(pkg, label + suffix, profile.user, profile.notify, profile.lastPush)
            }
        }.sortedBy { it.title.lowercase(locale) }
    }
    val recent = remember(targets) { targets.filter { it.lastPush > 0L }.sortedByDescending { it.lastPush }.take(3) }
    val pages = rememberSaveableStateHolder()
    var showHistory by rememberSaveable(initialPackage) { mutableStateOf(false) }
    var pkg by rememberSaveable(initialPackage) { mutableStateOf(initialPackage) }
    var user by rememberSaveable(initialPackage) { mutableStateOf(0) }
    var trial by rememberSaveable { mutableStateOf<DeliveryTest?>(null) }
    var stopping by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var choosing by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
    fun select(target: Target) {
        pkg = target.pkg
        user = target.user
        trial = null
        choosing = false
    }
    val selected = targets.firstOrNull { it.pkg == pkg && it.user == user }
    val current = trial
    val running = current != null && !current.finished
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Foreground only. After sleep, read the framework ring instead of waking it for polling.
    LaunchedEffect(current?.started, running, stopping, lifecycle) {
        if (!running || stopping) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            repeat((DeliveryTest.TIMEOUT / 2000).toInt() + 1) {
                if (trial?.finished != false) return@repeatOnLifecycle
                val next = actions.recentTrace()
                trial = trial?.observe(next, SystemClock.elapsedRealtime())
                delay(2000)
            }
            trial = trial?.copy(finished = true)
        }
    }
    val testScroll = rememberScrollState()
    val statsScroll = rememberScrollState()
    DisposableEffect(choosing) {
        onChoosingChange(choosing)
        onDispose { onChoosingChange(false) }
    }
    BackHandler(enabled = choosing) { choosing = false }
    AnimatedContent(
        targetState = choosing,
        label = "chooseTargetTransition",
        transitionSpec = {
            if (targetState) {
                slideInHorizontally(tween(300, easing = COUIMoveEaseEasing)) { it } togetherWith
                    (slideOutHorizontally(tween(300, easing = COUIMoveEaseEasing)) { -it / 4 } +
                        fadeOut(tween(240, easing = COUIMoveEaseEasing), targetAlpha = 0.85f))
            } else {
                (slideInHorizontally(tween(280, easing = COUIMoveEaseEasing)) { -it / 4 } +
                    fadeIn(tween(240, easing = COUIMoveEaseEasing), initialAlpha = 0.85f)) togetherWith
                    slideOutHorizontally(tween(280, easing = COUIMoveEaseEasing)) { it }
            }
        },
    ) { isChoosing ->
        if (isChoosing) {
            TabScaffold(
                title = stringResource(R.string.test_choose),
                modifier = modifier,
                largeTitle = false,
                navigationIcon = {
                    IconButton(onClick = { choosing = false }) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.cancel))
                    }
                },
            ) { padding, scrollBehavior ->
                Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                    InputView(
                        value = filter,
                        onValueChange = { filter = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        label = stringResource(R.string.search_hint),
                        showClearButton = true,
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                    )
                    val matches = remember(targets, filter) {
                        targets.filter { it.title.contains(filter, true) || it.pkg.contains(filter, true) }
                    }
                    LazyColumn(
                        Modifier.weight(1f)
                            .nestedScroll(scrollBehavior.nestedScrollConnection)
                            .overScrollVertical()
                            .scrollEndHaptic(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        if (matches.isEmpty()) item { NoteText(stringResource(R.string.apps_no_matches)) }
                        itemsIndexed(matches, key = { _, target -> "${target.pkg}:${target.user}" }) { index, target ->
                            Column(Modifier.groupItem(index, matches.size, COUITheme.colorScheme.cardBackground)) {
                                if (index > 0) RowDivider()
                                BasicComponent(
                                    title = target.title,
                                    summary = target.pkg,
                                    startAction = { AppIcon(target.pkg, target.title) },
                                    cardListPosition = cardListPositionOf(index, matches.size),
                                    selected = target == selected,
                                    onClick = { select(target) },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            TabScaffold(
                title = stringResource(R.string.tab_diagnostics),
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
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings))
                    }
                },
            ) { padding, scrollBehavior ->
                val stats = showHistory && actions.history != null
                Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                    if (actions.history != null) BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        val compact = maxWidth / LocalDensity.current.fontScale < 240.dp
                        SegmentButton(
                            items = listOf(
                                stringResource(if (compact) R.string.diagnostics_tests_short else R.string.diagnostics_tests),
                                stringResource(if (compact) R.string.diagnostics_stats_short else R.string.history_title),
                            ),
                            selectedIndex = if (stats) 1 else 0,
                            onSelectedIndexChange = { showHistory = it == 1 },
                            modifier = Modifier.fillMaxWidth(),
                            height = maxOf(40.dp, 28.dp * LocalDensity.current.fontScale),
                            colors = SegmentButtonDefaults.segmentButtonColors(selectedTextColor = COUITheme.colorScheme.primaryText),
                        )
                    }
                    PullToRefresh(
                        isRefreshing = state.refreshing,
                        onRefresh = actions::refreshStatus,
                        refreshTexts = emptyList(),
                        topAppBarScrollBehavior = scrollBehavior,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.fillMaxSize()
                                .nestedScroll(scrollBehavior.nestedScrollConnection)
                                .overScrollVertical()
                                .scrollEndHaptic()
                                .verticalScroll(if (stats) statsScroll else testScroll)
                                .padding(top = 4.dp, bottom = bottomBarPadding + 24.dp),
                        ) {
                            if (!stats) pages.SaveableStateProvider("test") {
                                TestCard(
                                    available = targets.isNotEmpty(), selected = selected, current = current,
                                    recent = recent, stopping = stopping, onSelect = ::select,
                                    onChoose = {
                                        filter = ""
                                        choosing = true
                                    },
                                    onTest = {
                                        if (running) {
                                            // Include the message that arrived between the last poll and this tap.
                                            stopping = true
                                            scope.launch {
                                                val finalSample = actions.recentTrace()
                                                trial = current.observe(finalSample, SystemClock.elapsedRealtime()).copy(finished = true)
                                                stopping = false
                                                actions.refreshStatus()
                                            }
                                        } else if (selected != null && status != null) {
                                            trial = DeliveryTest(
                                                selected.pkg, selected.user, status.monitorId, SystemClock.elapsedRealtime(),
                                                status.diagnosticEvents.lastOrNull()?.id ?: 0L,
                                            )
                                        }
                                    },
                                )
                                if (current != null) {
                                    SectionHeader(stringResource(if (current.finished) R.string.test_result else R.string.test_live))
                                    GroupCard { TestResult(current) }
                                }
                            }
                            HistorySection(state, actions, stats)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TestCard(
    available: Boolean,
    selected: Target?,
    current: DeliveryTest?,
    recent: List<Target>,
    stopping: Boolean,
    onSelect: (Target) -> Unit,
    onChoose: () -> Unit,
    onTest: () -> Unit,
) {
    val running = current != null && !current.finished
    GroupCard {
        if (available) {
            ArrowPreference(
                title = selected?.title ?: stringResource(R.string.test_choose),
                summary = selected?.pkg,
                startAction = {
                    if (selected != null) AppIcon(selected.pkg, selected.title)
                    else Box(
                        Modifier.size(40.dp).background(COUITheme.colorScheme.containerThemeHalftone, SquircleShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_nav_apps), null, tint = COUITheme.colorScheme.primaryText)
                    }
                },
                enabled = !running,
                onClick = onChoose,
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = if (available) 0.dp else 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (current?.finished != true || !available) {
                Text(
                    stringResource(if (available) R.string.test_hint else R.string.test_empty),
                    style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelSecondary,
                )
            }
            if (selected?.notify == 0) Text(stringResource(R.string.test_muted), color = COUITheme.colorScheme.error)
            if (selected != null || running) {
                val buttonLabel = when {
                    running -> R.string.test_stop
                    current != null -> R.string.test_again
                    else -> R.string.test_start
                }
                TextButton(
                    text = stringResource(buttonLabel),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    enabled = !stopping,
                    onClick = onTest,
                )
            } else if (recent.isNotEmpty() && current == null) {
                RowDivider(startIndent = 0.dp)
                Text(stringResource(R.string.diagnostics_recent), style = COUITheme.textStyles.buttonM)
                RecentTargets(recent, onSelect)
            }
        }
    }
}

@Composable
private fun RecentTargets(recent: List<Target>, onSelect: (Target) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth / LocalDensity.current.fontScale < 270.dp || recent.any { it.user != 0 }) {
            Column {
                for (target in recent) {
                    BasicComponent(
                        title = target.title, startAction = { AppIcon(target.pkg, target.title, size = 32.dp) },
                        onClick = { onSelect(target) },
                    )
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (target in recent) {
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { onSelect(target) }.padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppIcon(target.pkg, target.title)
                        Text(target.title, style = COUITheme.textStyles.bodyS, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun TestResult(test: DeliveryTest) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TestStages(test)
        TestTimes(test)
    }
}

@Composable
private fun TestStages(test: DeliveryTest) {
    val absent = stringResource(if (test.finished) R.string.test_unseen else R.string.test_wait)
    @Composable fun stage(title: String, event: DiagnosticEvent?) {
        val time = event?.let { DeliveryTest.clock.format(Instant.ofEpochMilli(it.wall).atZone(ZoneId.systemDefault())) }
        val color = if (time != null) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelSecondary
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            if (LocalDensity.current.fontScale > 1.25f) {
                Column {
                    Text(title, style = COUITheme.textStyles.bodyM)
                    Text(time ?: absent, color = color, style = COUITheme.textStyles.buttonM.tabular())
                }
            } else {
                Text(title, Modifier.weight(1f), style = COUITheme.textStyles.bodyM)
                Text(time ?: absent, color = color, style = COUITheme.textStyles.buttonM.tabular())
            }
        }
    }
    stage(stringResource(R.string.test_broadcast), test.push)
    stage(stringResource(R.string.test_window), test.window)
    stage(stringResource(R.string.test_service), test.service)
    Text(stringResource(R.string.test_extensions, test.extensions), style = COUITheme.textStyles.bodyM)
    RowDivider(startIndent = 0.dp)
    val hint = when {
        test.unavailable || test.partial -> R.string.test_partial
        test.repeated -> R.string.test_multiple
        test.finished && test.push == null -> R.string.test_no_push
        test.finished && test.window == null -> R.string.test_no_window
        else -> R.string.test_limits
    }
    Text(stringResource(hint), style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
}

@Composable
private fun TestTimes(test: DeliveryTest) {
    var sent by rememberSaveable(test.started) { mutableStateOf("") }
    var shown by rememberSaveable(test.started) { mutableStateOf("") }
    val colors = InputViewDefaults.inputViewColors(cardColor = COUITheme.colorScheme.fillThin)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth / LocalDensity.current.fontScale < 260.dp
        @Composable fun inputs(modifier: Modifier) {
            InputView(
                value = sent,
                onValueChange = { sent = it.take(8) },
                modifier = modifier,
                title = stringResource(R.string.test_sent),
                label = "HH:mm:ss",
                singleLine = true,
                showClearButton = true,
                cornerRadius = 12.dp,
                colors = colors,
            )
            InputView(
                value = shown,
                onValueChange = { shown = it.take(8) },
                modifier = modifier,
                title = stringResource(R.string.test_shown),
                label = "HH:mm:ss",
                singleLine = true,
                showClearButton = true,
                cornerRadius = 12.dp,
                colors = colors,
            )
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { inputs(Modifier.fillMaxWidth()) }
        else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { inputs(Modifier.weight(1f)) }
    }
    if (sent.isNotEmpty() && shown.isNotEmpty()) {
        val seconds = DeliveryTest.latency(sent, shown)
        Text(
            if (seconds == null) stringResource(R.string.test_time_hint) else stringResource(R.string.test_latency, seconds),
            color = COUITheme.colorScheme.primaryText,
        )
    }
}
