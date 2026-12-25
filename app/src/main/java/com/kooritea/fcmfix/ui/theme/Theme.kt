package com.kooritea.fcmfix.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.kooritea.fcmfix.util.SelfCheck.EventKind
import com.kooritea.fcmfix.util.SelfCheck.Level
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ThemeController

/** Check results keep their meaning under any wallpaper colour, so they are not themed. */
@Immutable
data class StatusColors(val ok: Color, val warn: Color, val fail: Color, val neutral: Color, val push: Color)

private val StatusLight = StatusColors(Color(0xFF0A9E63), Color(0xFFD66A11), Color(0xFFDB382C), Color(0xFF64748B), Color(0xFF008661))
private val StatusDark = StatusColors(Color(0xFF4ADE80), Color(0xFFFBBF24), Color(0xFFF87171), Color(0xFF9CA3AF), Color(0xFF6CDBB0))

val LocalStatusColors = staticCompositionLocalOf { StatusLight }

@Composable
fun FcmFixTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val controller = remember(darkTheme) { ThemeController(isDark = darkTheme) }
    COUITheme(controller = controller) {
        CompositionLocalProvider(
            LocalStatusColors provides if (darkTheme) StatusDark else StatusLight,
            content = content,
        )
    }
}

@Composable
fun levelColor(level: Level): Color {
    val colors = LocalStatusColors.current
    return when (level) {
        Level.OK -> colors.ok
        Level.WARN -> colors.warn
        Level.FAIL -> colors.fail
        else -> colors.neutral
    }
}

@Composable
fun eventColor(kind: EventKind?): Color {
    val colors = LocalStatusColors.current
    return when (kind) {
        EventKind.FCM_UP -> colors.ok
        EventKind.FCM_RECONNECT -> colors.warn
        EventKind.FCM_DOWN -> colors.fail
        EventKind.NETWORK -> COUITheme.colorScheme.primaryText
        EventKind.PUSH -> colors.push
        else -> colors.neutral
    }
}
