package com.kooritea.fcmfix.ui.screenshots

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import com.kooritea.fcmfix.ui.AppDetailContent
import com.kooritea.fcmfix.ui.AppUiState
import com.kooritea.fcmfix.ui.AppActions
import com.kooritea.fcmfix.ui.FcmFixScreen
import com.kooritea.fcmfix.ui.Samples
import com.kooritea.fcmfix.ui.Tab
import com.kooritea.fcmfix.ui.appItems
import com.kooritea.fcmfix.ui.theme.FcmFixTheme
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every screen to app/build/outputs/roborazzi for review. Needs Robolectric's native
 * graphics (x86_64 or macOS), so it only runs with -Pscreenshots; see app/build.gradle.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h892dp-xxhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()
    private val scene = mutableStateOf<Pair<String, @Composable () -> Unit>?>(null)
    private var installed = false
    private var prefix = ""
    private fun capture(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        if (!installed) {
            compose.setContent {
                scene.value?.let { (id, screen) -> key(id) { screen() } }
            }
            installed = true
        }
        val id = "$prefix$name${if (dark) "_dark" else ""}"
        compose.runOnIdle {
            scene.value = id to { Samples.Provide { FcmFixTheme(darkTheme = dark, dynamicColor = false, content = content) } }
        }
        // Compose's test clock knows about infinite animations such as the loading spinner.
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$id.png")
    }

    private fun screens(dark: Boolean) {
        capture("1_status_ok", dark) { FcmFixScreen(Samples.healthy(), AppActions.None) }
        capture("2_status_problems", dark) { FcmFixScreen(Samples.problems(), AppActions.None) }
        capture("3_apps", dark) { FcmFixScreen(Samples.problems(), AppActions.None, startTab = Tab.APPS) }
        capture("4_app_detail", dark) { Detail(Samples.problems(), "com.discord") }
        capture("5_timeline", dark) { FcmFixScreen(Samples.healthy(), AppActions.None, startTab = Tab.TIMELINE) }
        capture("6_settings", dark) { FcmFixScreen(Samples.healthy(), AppActions.None, startInSettings = true) }
        val diagnosticActions = object : AppActions by AppActions.None {
            override val history = com.kooritea.fcmfix.ui.data.HistoryStore(RuntimeEnvironment.getApplication())
        }
        capture("13_diagnostics", dark) { FcmFixScreen(Samples.healthy(), diagnosticActions, startTab = Tab.DIAGNOSTICS) }
    }

    @Test
    fun light() = screens(dark = false)

    @Test
    fun dark() = screens(dark = true)

    @Test
    fun otherStates() {
        capture("7_loading") { FcmFixScreen(Samples.loading(), AppActions.None) }
        capture("8_inactive") { FcmFixScreen(Samples.inactive(), AppActions.None) }
        capture("9_app_detail_not_allowed") { Detail(Samples.healthy(), "com.whatsapp") }
    }

    @Test
    fun largeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        capture("10_status_font130") { FcmFixScreen(Samples.problems(), AppActions.None) }
        capture("11_apps_font130") { FcmFixScreen(Samples.problems(), AppActions.None, startTab = Tab.APPS) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w412dp-h892dp-xxhdpi")
    fun english() {
        prefix = "en_"
        screens(dark = false)
        screens(dark = true)
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
    fun englishSmallScreenLargeFont() {
        RuntimeEnvironment.setFontScale(1.5f)
        prefix = "en_small_font150_"
        screens(dark = false)
    }

    @Composable
    private fun Detail(state: AppUiState, packageName: String) {
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
            AppDetailContent(
                appItems(state).first { it.app.packageName == packageName },
                editable = true, onToggle = {}, onOpenSettings = {}, onExport = {}, exportable = true,
            )
        }
    }
}
