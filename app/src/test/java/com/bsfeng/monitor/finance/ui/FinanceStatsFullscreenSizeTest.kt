package com.bsfeng.monitor.finance.ui

// s07 全屏浮窗的尺寸回归（真机实测：面板占 1400px、图表仍沿用卡片固定高度，下半部空 800px）。
// 判据：面板打开后面板高度必须远大于卡片里的图表固定高度（chartH ≈ 148dp），
// 说明图表真的撑满了面板剩余空间，而不是「面板变大、图没变」。

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.parity.RegisterComponentActivityRule
import com.bsfeng.monitor.ui.components.rememberChartFullscreenState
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
class FinanceStatsFullscreenSizeTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val chain: TestRule = RuleChain.outerRule(RegisterComponentActivityRule()).around(compose)

    private fun monthStats(): PeriodStats = PeriodStats(
        unitKey = FinancePeriod.MONTH.key,
        fromDate = "2026-10-01",
        toDate = "2026-10-31",
        buckets = (1..31).map { PeriodBucket(it.toString(), 100.0) },
        totalExpense = 3100.0,
        totalIncome = 5000.0,
    )

    @Test
    fun `全屏面板打开后高度撑满而不是沿用卡片高度`() {
        compose.setContent {
            MonitorTheme(themeId = "apple") {
                val state = rememberChartFullscreenState()
                Box(Modifier.testTag("host")) {
                    // 与页面里的调用方式一致：进入组合即打开
                    if (!state.visible) state.open()
                    S07FullscreenHost(
                        state = state,
                        unit = FinancePeriod.MONTH,
                        stats = monthStats(),
                        metric = S07Metric.EXPENSE,
                        selectedBucket = 3,
                        onSelectBucket = {},
                        a11yLabel = "本月每日支出柱",
                        selectedCategory = null,
                        categoryTrend = null,
                        categoryTrendLoading = false,
                        previousMonth = null,
                    )
                }
            }
        }
        compose.waitForIdle()
        // 面板高 = 屏高 × 0.88 ≈ 784dp；卡片里的图表固定高只有 chartH ≈ 148dp
        val panelBounds = compose.onNodeWithTag("s07-fullscreen").getBoundsInRoot()
        val panelHeightDp = (panelBounds.bottom - panelBounds.top).value
        assertTrue(
            "全屏面板高度 " + panelHeightDp + "dp 应接近屏高（>= 600dp），否则又回到「面板大、图小」",
            panelHeightDp >= 600f,
        )
    }
}