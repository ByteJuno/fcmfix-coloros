package com.kooritea.fcmfix.ui

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.model.DeliveryTest
import com.kooritea.fcmfix.ui.model.DiagnosticEvent
import com.kooritea.fcmfix.ui.model.ReportLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

private data class Target(val pkg: String, val title: String, val user: Int, val notify: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsTab(state: AppUiState, actions: AppActions, modifier: Modifier, initialPackage: String? = null) {
    val status = state.report?.status
    val locale = LocalConfiguration.current.locales[0]
    val language = remember(locale) { ReportLanguage(locale) }
    val targets = remember(status, state.apps, language) {
        val labels = state.apps.orEmpty().associate { it.packageName to it.label }
        status?.appChecks.orEmpty().flatMap { (pkg, check) ->
            check.profiles.map { profile ->
                val label = labels[pkg] ?: pkg
                val suffix = if (profile.user == 0) "" else language.text(" · 分身 #", " · Clone #") + profile.user
                Target(pkg, label + suffix, profile.user, profile.notify)
            }
        }.sortedBy { it.title.lowercase(locale) }
    }
    var pkg by rememberSaveable(initialPackage) { mutableStateOf(initialPackage) }
    var user by rememberSaveable(initialPackage) { mutableStateOf(0) }
    var trial by rememberSaveable { mutableStateOf<DeliveryTest?>(null) }
    var stopping by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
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
    if (choosing) {
        androidx.activity.compose.BackHandler { choosing = false }
        TabScaffold(
            title = { Text(stringResource(R.string.test_choose)) }, modifier = modifier,
            navigationIcon = {
                IconButton(onClick = { choosing = false }) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.cancel))
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding).padding(horizontal = 16.dp)) {
                OutlinedTextField(
                    filter, { filter = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.search)) },
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(targets.filter { it.title.contains(filter, true) || it.pkg.contains(filter, true) }) { target ->
                        Column(Modifier.fillMaxWidth().clickable {
                            pkg = target.pkg
                            user = target.user
                            trial = null
                            choosing = false
                        }.padding(vertical = 12.dp)) {
                            Text(target.title)
                            Text(target.pkg, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        return
    }
    TabScaffold(
        title = { Text(stringResource(R.string.tab_diagnostics)) }, modifier = modifier,
        actions = {
            IconButton(onClick = actions::refreshStatus, enabled = !state.refreshing) {
                Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.refresh))
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.test_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(if (targets.isEmpty()) R.string.test_empty else R.string.test_hint),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (targets.isNotEmpty()) {
                            TextButton(enabled = !running, onClick = { filter = ""; choosing = true }) {
                                Text(selected?.title ?: stringResource(R.string.test_choose))
                            }
                        }
                        if (selected?.notify == 0) Text(stringResource(R.string.test_muted), color = MaterialTheme.colorScheme.error)
                        if (selected != null || running) {
                            Button(enabled = !stopping, onClick = {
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
                            }) { Text(stringResource(when {
                                running -> R.string.test_stop
                                current != null -> R.string.test_again
                                else -> R.string.test_start
                            })) }
                        }
                        if (current != null) TestResult(current)
                    }
                }
            }
            item { HistorySection(state, actions) }
        }
    }
}

@Composable
private fun TestResult(test: DeliveryTest) {
    val absent = stringResource(if (test.finished) R.string.test_unseen else R.string.test_wait)
    @Composable fun stage(title: String, event: DiagnosticEvent?) {
        val time = event?.let { DeliveryTest.clock.format(Instant.ofEpochMilli(it.wall).atZone(ZoneId.systemDefault())) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(time ?: absent, color = if (time != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Text(stringResource(if (test.finished) R.string.test_result else R.string.test_live), style = MaterialTheme.typography.labelLarge)
    stage(stringResource(R.string.test_broadcast), test.push)
    stage(stringResource(R.string.test_window), test.window)
    stage(stringResource(R.string.test_service), test.service)
    Text(stringResource(R.string.test_extensions, test.extensions), style = MaterialTheme.typography.bodyMedium)
    val hint = when {
        test.unavailable || test.partial -> R.string.test_partial
        test.repeated -> R.string.test_multiple
        test.finished && test.push == null -> R.string.test_no_push
        test.finished && test.window == null -> R.string.test_no_window
        else -> R.string.test_limits
    }
    Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    var sent by rememberSaveable(test.started) { mutableStateOf("") }
    var shown by rememberSaveable(test.started) { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(sent, { sent = it.take(8) }, Modifier.weight(1f), singleLine = true,
            label = { Text(stringResource(R.string.test_sent)) }, placeholder = { Text("HH:mm:ss") })
        OutlinedTextField(shown, { shown = it.take(8) }, Modifier.weight(1f), singleLine = true,
            label = { Text(stringResource(R.string.test_shown)) }, placeholder = { Text("HH:mm:ss") })
    }
    if (sent.isNotEmpty() && shown.isNotEmpty()) {
        val seconds = DeliveryTest.latency(sent, shown)
        Text(if (seconds == null) stringResource(R.string.test_time_hint) else stringResource(R.string.test_latency, seconds),
            color = MaterialTheme.colorScheme.primary)
    }
}
