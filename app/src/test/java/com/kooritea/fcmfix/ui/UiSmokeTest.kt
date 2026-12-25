package com.kooritea.fcmfix.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.kooritea.fcmfix.ui.data.InstalledApp
import com.kooritea.fcmfix.ui.theme.FcmFixTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

/** Every screen composes with real data and the main interactions reach AppActions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h892dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class UiSmokeTest {
    @get:Rule
    val compose = createComposeRule()

    private class Recorder : AppActions by AppActions.None {
        val calls = mutableListOf<String>()
        override fun setAllowed(target: InstalledApp, allowed: Boolean) { calls += "allow ${target.packageName} $allowed" }
        override fun setAutoAllow(enabled: Boolean) { calls += "auto $enabled" }
        override fun setKeepNotifications(enabled: Boolean) { calls += "notifications $enabled" }
        override fun setIceBox(enabled: Boolean) { calls += "icebox $enabled" }
        override fun setAdaptiveWifiHeartbeat(enabled: Boolean) { calls += "wifiHeartbeat $enabled" }
        override fun allowAllFcm() { calls += "allowAll" }
        override fun requestScope(scopes: List<String>) { calls += "scope $scopes" }
        override fun reconnectFcm() { calls += "reconnect" }
        override fun startExport() { calls += "export" }
        override fun refreshStatus() { calls += "refresh" }
    }

    private fun show(state: AppUiState, tab: Tab = Tab.STATUS, settings: Boolean = false, actions: AppActions = AppActions.None) {
        compose.setContent {
            Samples.Provide {
                FcmFixTheme(darkTheme = false) {
                    FcmFixScreen(state, actions, startTab = tab, startInSettings = settings)
                }
            }
        }
    }

    /** Lazy lists only compose what is on screen (exclude COUI SnackbarHost's reverse-scrolling stack). */
    private fun scrollTo(text: String) {
        val mainList = hasScrollToIndexAction() and SemanticsMatcher("forward vertical list") { node ->
            node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.reverseScrolling == false
        }
        compose.onNode(mainList).performScrollToNode(hasText(text))
        val listBounds = compose.onNode(mainList).fetchSemanticsNode().boundsInRoot
        val targetBounds = compose.onAllNodesWithText(text).onFirst().fetchSemanticsNode().boundsInRoot
        val clearBottom = listBounds.bottom - listBounds.height * 0.16f
        if (targetBounds.bottom > clearBottom) {
            compose.onNode(mainList).performTouchInput {
                swipeUp(startY = centerY, endY = centerY - (targetBounds.bottom - clearBottom) - 48f)
            }
        }
    }

    @Test
    fun healthyStatus() {
        show(Samples.healthy())
        compose.onNodeWithText("一切正常").assertIsDisplayed()
        compose.onNodeWithText("LSPosed 1.10.2 · API 101 · 系统框架 14 项 · 电池 4 项").assertExists()
        compose.onNodeWithText("模块").assertExists()
        compose.onNodeWithText("Google 服务").assertExists()
        compose.onAllNodesWithText("FCM 连接（系统框架检测）").assertCountEquals(0)
        compose.onNodeWithText("Google 服务").performClick()
        scrollTo("FCM 连接（系统框架检测）")
        compose.onNodeWithText("FCM 连接（系统框架检测）").assertIsDisplayed()
    }

    @Test
    fun problemsLeadWithTheFirstOneAndScopeRowAsksLsposed() {
        val actions = Recorder()
        show(Samples.problems(), actions = actions)
        compose.onNodeWithText("有 5 项需要处理").assertIsDisplayed()
        compose.onNodeWithText("作用域").performClick()
        assertEquals(listOf("scope [com.oplus.battery]"), actions.calls)
    }

    @Test
    fun loading() {
        show(Samples.loading())
        compose.onNodeWithText("正在检查…").assertIsDisplayed()
    }

    @Test
    fun inactiveModuleDisablesSwitches() {
        show(Samples.inactive(), tab = Tab.APPS)
        compose.onNode(isToggleable() and hasAnyAncestor(hasText("Telegram", substring = true))).assertIsNotEnabled()
    }

    @Test
    fun appListTogglesAndSearches() {
        val actions = Recorder()
        show(Samples.healthy(), tab = Tab.APPS, actions = actions)
        scrollTo("WhatsApp")
        compose.onNode(isToggleable() and hasAnyAncestor(hasText("WhatsApp", substring = true))).performClick()
        scrollTo("自动放行包含 FCM 的应用")
        compose.onNodeWithText("自动放行包含 FCM 的应用").performClick()
        assertEquals(listOf("allow com.whatsapp true", "auto true"), actions.calls)
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("calc")
        compose.onNodeWithText("计算器").assertExists()
        compose.onAllNodesWithText("Telegram").assertCountEquals(0)
    }

    @Test
    fun attentionFilterAndDetailSheet() {
        show(Samples.problems(), tab = Tab.APPS)
        compose.onNodeWithText("需要注意 2").performClick()
        compose.onAllNodesWithText("Telegram").assertCountEquals(0)
        compose.onNodeWithText("Discord").performClick()
        compose.onNodeWithText("放行").assertExists()
        compose.onNodeWithText("开机以来").assertExists()
        compose.onAllNodesWithText("通知已关闭").onFirst().assertExists()
    }

    @Test
    fun tabsAndTimeline() {
        show(Samples.healthy())
        compose.onAllNodesWithText("时间线").onFirst().performClick()
        compose.onNodeWithText("推送 → org.telegram.messenger").assertExists()
        compose.onNodeWithText("推送").performClick()
        compose.onAllNodesWithText("推送 → org.telegram.messenger").assertCountEquals(0)
        compose.onAllNodesWithText("应用").onFirst().performClick()
        compose.onNodeWithText("Telegram").assertExists()
    }

    @Test
    fun settingsConfirmsAllowAll() {
        val actions = Recorder()
        show(Samples.healthy(), settings = true, actions = actions)
        scrollTo("放行所有包含 FCM 的应用")
        compose.onNodeWithText("放行所有包含 FCM 的应用").performClick()
        compose.onNodeWithText("放行").performClick()
        assertEquals(listOf("allowAll"), actions.calls)
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
    fun englishStatusAndTimelineKeepTheSameActions() {
        val actions = Recorder()
        show(Samples.problems(), actions = actions)
        compose.onNodeWithText("5 issues need attention").assertIsDisplayed()
        scrollTo("Scope")
        compose.onNodeWithText("Scope").performClick()
        assertEquals(listOf("scope [com.oplus.battery]"), actions.calls)
        compose.onAllNodesWithText("Timeline").onFirst().performClick()
        scrollTo("Push → org.telegram.messenger")
        compose.onNodeWithText("Push → org.telegram.messenger").assertIsDisplayed()
        scrollTo("Push")
        compose.onNodeWithText("Push").performClick()
        compose.onAllNodesWithText("Push → org.telegram.messenger").assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
    fun englishAppSearchAndLanguagePicker() {
        show(Samples.healthy(), tab = Tab.APPS)
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("telegram")
        compose.onNodeWithText("Telegram").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close search").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Language").performClick()
        compose.onNodeWithText("English").assertIsDisplayed()
        compose.onNodeWithText("简体中文").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
    }

    @Test
    fun couiSettingsSwitchesUseTheExistingConfigActions() {
        val actions = Recorder()
        show(Samples.healthy(), settings = true, actions = actions)
        compose.onNode(isToggleable() and hasAnyAncestor(hasText("保留已有通知"))).performClick()
        compose.onNodeWithText("唤醒冰箱冻结的应用").performClick()
        scrollTo("Wi‑Fi 自适应心跳")
        compose.onNodeWithText("Wi‑Fi 自适应心跳").performClick()
        assertEquals(listOf("notifications true", "icebox true", "wifiHeartbeat true"), actions.calls)
    }

    @Test
    fun settingsWithoutModuleKeepConfigActionsDisabled() {
        show(Samples.inactive(), settings = true)
        compose.onNodeWithText("保留已有通知").assertHasNoClickAction()
        compose.onNodeWithText("唤醒冰箱冻结的应用").assertHasNoClickAction()
        compose.onNodeWithText("Wi‑Fi 自适应心跳").assertHasNoClickAction()
        val switches = compose.onAllNodes(isToggleable()).assertCountEquals(3)
        switches[0].assertIsNotEnabled()
        switches[1].assertIsNotEnabled()
        switches[2].assertIsNotEnabled()
        scrollTo("放行所有包含 FCM 的应用")
        compose.onNodeWithText("放行所有包含 FCM 的应用").assertHasNoClickAction()
    }

    @Test
    fun systemDetailsExpandWithoutChangingTheReport() {
        val state = Samples.healthy()
        show(state)
        scrollTo("展开")
        compose.onAllNodesWithText("版本与系统设置").assertCountEquals(0)
        compose.onNodeWithText("展开").performClick()
        scrollTo("版本与系统设置")
        compose.onNodeWithText("版本与系统设置").assertIsDisplayed()
        org.junit.Assert.assertTrue(state.report!!.toText().contains("display=PLK110"))
    }

    @Test
    fun statusMetricsOpenAllowedAppsFilter() {
        show(Samples.healthy())
        compose.onNodeWithText("放行应用").performClick()
        compose.onNodeWithText("Telegram").assertIsDisplayed()
        compose.onAllNodesWithText("WhatsApp").assertCountEquals(0)
    }

    @Test
    fun diagnosticsSelectsAnAllowedAppAndObservesATrial() {
        val actions = Recorder()
        show(Samples.healthy(), actions = actions)
        compose.onNodeWithText("诊断").performClick()
        compose.onNodeWithText("选择应用或分身").performClick()
        compose.onNodeWithText("Telegram").performClick()
        compose.onNodeWithText("开始测试").performClick()
        compose.onNodeWithText("GMS 广播匹配放行配置").assertIsDisplayed()
        compose.onAllNodesWithText("时间线").onFirst().performClick()
        compose.onNodeWithText("诊断").performClick()
        compose.onNodeWithText("结束测试").performClick()
        compose.onNodeWithText("测试结果").assertIsDisplayed()
        assertEquals(listOf("refresh"), actions.calls)
    }

    @Test
    fun stalledFcmRowTriggersReconnectAction() {
        val actions = Recorder()
        show(Samples.problems(), actions = actions)
        scrollTo("FCM 连接（系统框架检测）")
        compose.onNodeWithText("FCM 连接（系统框架检测）").performClick()
        assertEquals(listOf("reconnect"), actions.calls)
    }
}
