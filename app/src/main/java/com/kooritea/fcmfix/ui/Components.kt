package com.kooritea.fcmfix.ui

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kooritea.fcmfix.R
import com.kooritea.fcmfix.ui.data.IconSource
import com.kooritea.fcmfix.ui.model.Row
import com.kooritea.fcmfix.ui.theme.levelColor
import com.kooritea.fcmfix.util.SelfCheck.Level
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.DividerDefaults
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.LocalCardListPosition
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.PreferenceCategoryDefaults
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.squircle.squircleSurface
import io.github.suqi8.coui.kmp.theme.COUITheme

val LocalIconSource = compositionLocalOf<IconSource> { IconSource.None }

/** "5 分钟前"; screenshot tests replace it to get the same text on every run. */
val LocalRelativeTime = staticCompositionLocalOf<(Long) -> String> {
    { time -> DateUtils.getRelativeTimeSpanString(time).toString() }
}

fun levelIcon(level: Level): Int = when (level) {
    Level.OK -> R.drawable.ic_level_ok
    Level.WARN -> R.drawable.ic_level_warn
    Level.FAIL -> R.drawable.ic_level_fail
    Level.UNKNOWN -> R.drawable.ic_level_unknown
    Level.INFO -> R.drawable.ic_level_info
}

/** The check result as an icon in a tinted circle. */
@Composable
fun LevelIcon(level: Level, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val color = levelColor(level)
    Box(
        modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(levelIcon(level)), contentDescription = null, tint = color, modifier = Modifier.size(size * 0.6f))
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    PreferenceCategory(
        title = text,
        modifier = modifier.fillMaxWidth().padding(top = PreferenceCategoryDefaults.TopMarginSmall),
    )
}

/** Grouped rows, as in the system settings. */
@Composable
fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth().padding(horizontal = 16.dp), content = content)
}

@Composable
fun RowDivider(startIndent: Dp = 72.dp) {
    // A zero indent is used inside cards whose content already includes both insets.
    val endIndent = if (startIndent == 0.dp) 0.dp else DividerDefaults.CardInset
    HorizontalDivider(Modifier.padding(start = startIndent, end = endIndent))
}

@Composable
fun NoteText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
        style = COUITheme.textStyles.bodyS,
        color = COUITheme.colorScheme.labelSecondary,
    )
}

/** A check: result icon, name, details, and what to do about it in the result's colour. */
@Composable
fun CheckRowItem(
    row: Row,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    cardListPosition: CardListPosition = LocalCardListPosition.current,
) {
    BasicComponent(
        modifier = modifier,
        onClick = onClick,
        cardListPosition = cardListPosition,
        startAction = { LevelIcon(row.level) },
        endActions = if (row.action != null || onClick != null) {
            {
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = COUITheme.colorScheme.labelSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else null,
    ) {
        Text(row.title, style = COUITheme.textStyles.headlineXS)
        if (row.detail.isNotEmpty()) {
            Text(row.detail, style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelSecondary)
        }
        row.hint?.let {
            Text(it, Modifier.padding(top = 4.dp), color = levelColor(row.level), style = COUITheme.textStyles.bodyS)
        }
    }
}

/** The app's icon, or its first letter while the icon loads or when there is none. */
@Composable
fun AppIcon(packageName: String, label: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val source = LocalIconSource.current
    val icon by produceState(source.cached(packageName), packageName, source) {
        if (value == null) value = source.load(packageName)
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = modifier.size(size))
    } else {
        Box(
            modifier.size(size).background(COUITheme.colorScheme.containerThemeHalftone, SquircleShape(size * 0.3f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.trim().take(1).uppercase(),
                style = COUITheme.textStyles.headlineXS,
                color = COUITheme.colorScheme.primaryText,
            )
        }
    }
}

@Composable
fun Pill(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.background(container, CircleShape).padding(horizontal = 6.dp, vertical = 1.dp),
        style = COUITheme.textStyles.bodyXS,
        color = content,
    )
}

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * One row of a card that a lazy list draws item by item: the first item rounds the top
 * corners, the last the bottom ones, using COUI G2 squircle geometry.
 */
@Composable
fun Modifier.groupItem(index: Int, count: Int, color: Color): Modifier {
    val top = if (index == 0) CardDefaults.CornerRadius else 0.dp
    val bottom = if (index == count - 1) CardDefaults.CornerRadius else 0.dp
    return padding(horizontal = 16.dp).squircleSurface(
        color = color,
        topStart = top,
        topEnd = top,
        bottomEnd = bottom,
        bottomStart = bottom,
    )
}
