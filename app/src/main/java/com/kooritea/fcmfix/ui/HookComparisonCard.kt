package com.kooritea.fcmfix.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.model.HookComparison
import com.kooritea.fcmfix.ui.model.ReportLanguage
import com.kooritea.fcmfix.ui.theme.levelColor
import com.kooritea.fcmfix.util.SelfCheck.Level

@Composable
fun HookComparisonCard(comparison: HookComparison, onExport: () -> Unit) {
    val language = ReportLanguage(LocalConfiguration.current.locales[0])
    val level = when {
        comparison.newFailures.isNotEmpty() -> Level.WARN
        !comparison.hasBaseline || comparison.failures.isNotEmpty() -> Level.INFO
        else -> Level.OK
    }
    val title = when {
        !comparison.hasBaseline -> stringResource(R.string.hooks_first_reading)
        comparison.newFailures.isEmpty() -> stringResource(R.string.hooks_no_new_failures)
        else -> stringResource(R.string.hooks_new_failures, comparison.newFailures.size)
    }
    SectionHeader(stringResource(R.string.hooks_firmware))
    GroupCard {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { LevelIcon(level) },
            headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
            supportingContent = {
                Column {
                    val current = comparison.current
                    val previous = comparison.previous
                    if (previous == null) {
                        Text(current.display)
                        Text(stringResource(R.string.hooks_compare_next))
                    } else {
                        Text(stringResource(R.string.hooks_build_change, previous.display, current.display))
                        Text(stringResource(R.string.hooks_changed_counts, comparison.failures.size, comparison.recovered.size))
                        if (comparison.moduleChanged) {
                            Text(stringResource(R.string.hooks_module_changed, previous.module, current.module))
                        }
                    }
                    for ((impact, hooks) in comparison.newFailures.groupBy { it.impact }) {
                        Spacer(Modifier.height(8.dp))
                        Text(impact.describe(language), color = levelColor(Level.WARN), fontWeight = FontWeight.Medium)
                        Text(hooks.joinToString("\n") { it.label(language) }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
        )
        TextButton(onClick = onExport, modifier = Modifier.padding(start = 12.dp, end = 12.dp)) {
            Text(stringResource(R.string.hooks_export))
        }
    }
}
