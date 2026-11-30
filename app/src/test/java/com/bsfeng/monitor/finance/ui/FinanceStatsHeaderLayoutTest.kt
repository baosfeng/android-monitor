package com.bsfeng.monitor.finance.ui

// s07 主图卡头布局回归（真机实测：标题 + 指标分段 + 全屏按钮挤一行时，五档标题全被截成「今日逐时…」）。
// 判据：393dp 屏宽下标题节点宽度 ≥ 240dp，且指标分段必须在标题**下方**（两级卡头）。

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.parity.RegisterComponentActivityRule
import com.bsfeng.monitor.ui.theme.MonitorTheme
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
class FinanceStatsHeaderLayoutTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val chain: TestRule = RuleChain.outerRule(RegisterComponentActivityRule()).around(compose)

    /** 当前渲染的那一档（单次 setContent，切档靠状态，而不是重复 setContent）。 */
    private val case = mutableStateOf(HeaderCase(FinancePeriod.MONTH, "本月每日支出", withMetricBar = true))

    private data class HeaderCase(
        val unit: FinancePeriod,
        val title: String,
        val withMetricBar: Boolean,
    )

    private fun renderHost() {
        compose.setContent {
            MonitorTheme(themeId = "apple") {
                val current = case.value
                Box(Modifier.width(393.dp)) {
                    FinanceStatsMainCard(
                        title = current.title,
                        note = "口径行",
                        caption = if (current.unit == FinancePeriod.WEEK) "" else "逐日 · 未到期按 0 计",
                        meta = if (current.unit == FinancePeriod.WEEK) "周一 – 周日 · 单位 ¥" else "",
                        headerAction = {
                            S07FullscreenButton(
                                onClick = {},
                                contentDescription = current.title + "全屏",
                                modifier = Modifier.s07FullscreenTagOf(current.unit),
                            )
                        },
                        headerSecondary = if (current.withMetricBar) {
                            {
                                FinanceStatsMetricBar(
                                    metric = S07Metric.EXPENSE,
                                    onSelect = {},
                                    // 与真实调用点一致：指标分段锚点由调用方挂（s07-metric-{unit}）
                                    modifier = Modifier.testTag("s07-metric-" + current.unit.key),
                                )
                            }
                        } else {
                            null
                        },
                    ) {
                        Box(Modifier.height(80.dp))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun switchTo(next: HeaderCase) {
        case.value = next
        compose.waitForIdle()
    }

    private fun titleWidthDp(): Float {
        val bounds = compose.onNodeWithTag(S07_CARD_TITLE_TAG).getBoundsInRoot()
        return (bounds.right - bounds.left).value
    }

    @Test
    fun `五档主图标题在 393dp 屏宽下都有足够宽度`() {
        renderHost()
        val cases = listOf(
            HeaderCase(FinancePeriod.DAY, "今日逐时支出", withMetricBar = true),
            HeaderCase(FinancePeriod.WEEK, "本周每日收支", withMetricBar = false),
            HeaderCase(FinancePeriod.MONTH, "本月每日支出", withMetricBar = true),
            HeaderCase(FinancePeriod.YEAR, "本年收支走势", withMetricBar = true),
            HeaderCase(FinancePeriod.ALL, "历年支出", withMetricBar = true),
        )
        cases.forEach { current ->
            switchTo(current)
            assertEqualsNodeExists(S07_CARD_TITLE_TAG)
            val widthDp = titleWidthDp()
            assertTrue(
                current.unit.toString() + " 档标题「" + current.title + "」可用宽度 " + widthDp +
                    "dp 应 ≥ " + MIN_TITLE_WIDTH_DP + "dp（低于它就会被省略号截断）",
                widthDp >= MIN_TITLE_WIDTH_DP,
            )
        }
    }

    @Test
    fun `指标分段落在标题下方而不是同一行`() {
        renderHost()
        switchTo(HeaderCase(FinancePeriod.MONTH, "本月每日支出", withMetricBar = true))
        val titleBottom = compose.onNodeWithTag(S07_CARD_TITLE_TAG).getBoundsInRoot().bottom
        val metricTop = compose.onNodeWithTag("s07-metric-month").getBoundsInRoot().top
        assertTrue(
            "指标分段 top（" + metricTop + "）应在标题 bottom（" + titleBottom + "）之下；同级就是把标题挤窄的旧布局",
            metricTop >= titleBottom,
        )
    }

    /** 节点不存在时给出可读断言，而不是让 getBoundsInRoot 抛「Failed to retrieve bounds」。 */
    private fun assertEqualsNodeExists(tag: String) {
        val count = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size
        assertTrue("节点 " + tag + " 应存在（实际 " + count + " 个）", count >= 1)
    }

    private companion object {
        /**
         * 标题可用宽度下限（dp）。原型五档标题最长 6 个汉字、21sp 约 130dp，留约一倍余量取 240dp：
         * 低于它说明卡头又被挤成一行（指标分段 168dp + 全屏 44dp 已占 212dp）。
         */
        const val MIN_TITLE_WIDTH_DP: Float = 240f
    }
}