package com.bsfeng.monitor.finance.ui

// s07 第四轮「Top5 点分类 → 内联趋势小图」的界面级回归（Robolectric 渲染真实卡片）：
// 选中展开 / 再点收起 / 点另一行切换 / 全部档年份标签 / 读取中与失败不阻塞卡片。

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.parity.RegisterComponentActivityRule
import com.bsfeng.monitor.ui.theme.MonitorTheme
import kotlinx.coroutines.CompletableDeferred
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
class FinanceS07TrendUiTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val chain: TestRule = RuleChain.outerRule(RegisterComponentActivityRule()).around(compose)

    private val categories = listOf(
        CategoryAmount("购物", 862.0),
        CategoryAmount("餐饮", 686.0),
        CategoryAmount("娱乐", 328.0),
    )

    /** 本年金额：3 月 1,860 是峰值，其余月 0（横轴 1..12）。 */
    private val monthValues: List<Double> = (1..12).map { if (it == 3) 1860.0 else 0.0 }

    private fun setCard(unit: FinancePeriod, source: S07TrendSource?, topTag: String) {
        compose.setContent {
            MonitorTheme(themeId = "apple") {
                var selected by remember { mutableStateOf<String?>(null) }
                Column(Modifier.fillMaxWidth()) {
                    FinanceStatsTopCategoriesCard(
                        categories = categories,
                        unit = unit,
                        totalExpense = 2468.0,
                        selectedCategory = selected,
                        onSelectCategory = { selected = it },
                        trendSource = source,
                        modifier = Modifier.testTag(topTag),
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tagged(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun described(fragment: String): Boolean =
        compose.onAllNodesWithContentDescription(fragment, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun printed(fragment: String): Boolean =
        compose.onAllNodesWithText(fragment, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `点分类展开本年折线再点收起`() {
        setCard(FinancePeriod.YEAR, { _, cat -> s07TrendPointsOfMonthly(mapOf(cat to monthValues), cat) }, "s07-top-year")
        assertFalse("未选中时不展开", tagged("s07-trend-year"))

        compose.onAllNodesWithTag("row.legend")[0].performClick()
        compose.waitForIdle()
        assertTrue("选中后应展开趋势小图", tagged("s07-trend-year"))
        assertTrue("读屏文案带分类与峰值", described("购物本年逐月支出，峰值 3 月 ¥1,860"))
        // 几何：标题行 + 80dp 绘图区 + X 轴行 ≈ 118dp；低于 100dp 说明只出了一行字、没真的画图
        val box = compose.onAllNodesWithTag("s07-trend-year")[0].getUnclippedBoundsInRoot()
        val trendW = box.right.value - box.left.value
        val trendH = box.bottom.value - box.top.value
        println("S07_TREND geometry w=" + trendW + " h=" + trendH + " (标题行 14 + 80dp 绘图区 + X 轴行)")
        assertTrue("展开块应含 80dp 绘图区，实测 " + trendH, trendH >= 100f)
        // 卡片其余部分仍在（提示行）
        assertTrue("提示行不因展开消失", printed("点分类看月度趋势"))

        compose.onAllNodesWithTag("row.legend")[0].performClick()
        compose.waitForIdle()
        assertFalse("再点同一行应收起", tagged("s07-trend-year"))
    }

    @Test
    fun `点另一行切换趋势分类`() {
        setCard(FinancePeriod.YEAR, { _, cat -> s07TrendPointsOfMonthly(mapOf(cat to monthValues), cat) }, "s07-top-year")
        compose.onAllNodesWithTag("row.legend")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag("row.legend")[1].performClick()
        compose.waitForIdle()
        assertTrue("应切到餐饮", described("餐饮本年逐月支出"))
        assertFalse("购物的小图应消失", described("购物本年逐月支出"))
    }

    @Test
    fun `全部档用年份标签`() {
        setCard(
            FinancePeriod.ALL,
            { _, cat -> s07TrendPointsOfYearly(mapOf(cat to listOf(2024 to 12345.0, 2025 to 300.0)), cat) },
            "s07-top-all",
        )
        compose.onAllNodesWithTag("row.legend")[0].performClick()
        compose.waitForIdle()
        assertTrue("全部档锚点", tagged("s07-trend-all"))
        assertTrue("读屏文案用年份", described("购物历年逐年支出，峰值 2024 年 ¥12,345"))
    }

    @Test
    fun `读取中与失败只占一行不阻塞卡片`() {
        val gate = CompletableDeferred<List<S07TrendPoint>>()
        setCard(FinancePeriod.YEAR, { _, _ -> gate.await() }, "s07-top-year")
        compose.onAllNodesWithTag("row.legend")[0].performClick()
        compose.waitForIdle()
        assertTrue("加载中应给一行读取中", printed("读取中"))
        // 卡片照常可读：标题 / 提示行都在
        assertTrue("标题照常", printed("本年 Top 5 分类"))
        gate.complete(s07TrendPointsOfMonthly(mapOf("购物" to monthValues), "购物"))
        compose.waitForIdle()
        assertTrue("取到数据后出折线", tagged("s07-trend-year"))
        assertTrue("峰值文案", described("购物本年逐月支出，峰值 3 月 ¥1,860"))
    }

    @Test
    fun `取数失败落一行趋势读取失败`() {
        setCard(FinancePeriod.YEAR, { _, _ -> throw IllegalStateException("boom") }, "s07-top-year")
        compose.onAllNodesWithTag("row.legend")[0].performClick()
        compose.waitForIdle()
        assertTrue("失败应落一行文案", printed("趋势读取失败"))
        assertTrue("卡片其余部分照常", printed("点分类看月度趋势"))
    }
}
