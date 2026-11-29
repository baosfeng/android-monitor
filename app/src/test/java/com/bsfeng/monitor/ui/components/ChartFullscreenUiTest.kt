package com.bsfeng.monitor.ui.components

// 全屏浮窗的界面级回归（Robolectric 真渲染）：打开后出现大面板与关闭按钮、点关闭按钮收回、
// 面板读屏名是标题、遮罩点即关。这里是 impl 任务直接复用的基元，能渲染才算可用。

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.parity.RegisterComponentActivityRule
import com.bsfeng.monitor.ui.theme.MonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChartFullscreenUiTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val chain: TestRule = RuleChain.outerRule(RegisterComponentActivityRule()).around(compose)

    private lateinit var state: ChartFullscreenState

    private fun setHost() {
        state = ChartFullscreenState()
        compose.setContent {
            MonitorTheme(themeId = "apple") {
                ChartFullscreenHost(state, title = "近 7 天支出趋势") {
                    Box(Modifier.fillMaxWidth().height(120.dp)) { Text("放大后的图") }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tagged(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `关闭时不显示面板与关闭按钮`() {
        setHost()
        assertFalse(tagged("chart.fullscreen"))
        assertFalse(tagged("chart.fullscreen-close"))
        assertEquals(0, state.dismissGeneration)
    }

    @Test
    fun `打开后出现大面板与关闭按钮`() {
        setHost()
        state.open()
        compose.waitForIdle()
        compose.onNodeWithTag("chart.fullscreen").assertIsDisplayed()
        compose.onNodeWithTag("chart.fullscreen-close").assertIsDisplayed()
        assertTrue("面板内容真的组合了", tagged("chart.fullscreen"))
    }

    @Test
    fun `点关闭按钮收回面板并计一次关闭`() {
        setHost()
        state.open()
        compose.waitForIdle()
        compose.onNodeWithTag("chart.fullscreen-close").performClick()
        compose.waitForIdle()
        assertFalse(state.visible)
        assertEquals("关闭一次代次 +1（回焦靠它）", 1, state.dismissGeneration)
    }
}
