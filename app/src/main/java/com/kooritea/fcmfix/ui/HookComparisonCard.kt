package com.kooritea.fcmfix.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.model.HookComparison
import com.kooritea.fcmfix.ui.model.ReportLanguage
import com.kooritea.fcmfix.ui.theme.levelColor
import com.kooritea.fcmfix.util.SelfCheck.Level
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme

@Composable
fun HookComparisonCard(comparison: HookComparison, onExport: () -> Unit) {
    SectionHeader(stringResource(R.string.hooks_firmware))
    GroupCard {
        HookComparisonContent(comparison, onExport)
    }
}

@Composable
fun HookComparisonContent(comparison: HookComparison, onExport: () -> Unit) {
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
    val current = comparison.current
    val previous = comparison.previous
    val summary = if (previous == null) {
        current.display + "\n" + stringResource(R.string.hooks_compare_next)
    } else {
        listOfNotNull(
            stringResource(R.string.hooks_build_change, previous.display, current.display),
            stringResource(R.string.hooks_changed_counts, comparison.failures.size, comparison.recovered.size),
            if (comparison.moduleChanged) stringResource(R.string.hooks_module_changed, previous.module, current.module) else null,
        ).joinToString("\n")
    }
    CardListGroup {
        item {
            BasicComponent(
                title = title,
                summary = summary,
                startAction = { LevelIcon(level, size = 32.dp) },
            )
        }
        for ((impact, hooks) in comparison.newFailures.groupBy { it.impact }) {
            item {
                BasicComponent(
                    title = impact.describe(language),
                    titleColor = BasicComponentDefaults.titleColor(color = levelColor(Level.WARN)),
                    summary = hooks.joinToString("\n") { it.label(language) },
                )
            }
        }
    }
    TextButton(
        text = stringResource(R.string.hooks_export),
        onClick = onExport,
        colors = ButtonDefaults.textButtonColors(textColor = COUITheme.colorScheme.primaryText),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).fillMaxWidth(),
        textStyle = COUITheme.textStyles.buttonM,
        maxLines = 2,
    )
}
