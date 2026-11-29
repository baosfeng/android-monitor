package com.bsfeng.monitor.parity

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.finance.ui.FinanceStatsKpiRow
import com.bsfeng.monitor.finance.ui.FinanceStatsMonthBlock
import com.bsfeng.monitor.finance.ui.FinanceStatsPeriodBar
import com.bsfeng.monitor.finance.ui.FinanceStatsPeriodPane
import com.bsfeng.monitor.finance.ui.FinanceStatsRangeHint
import com.bsfeng.monitor.finance.ui.S07Metric
import com.bsfeng.monitor.finance.ui.monthLabelOf
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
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
import java.io.File
import java.time.LocalDate

/**
 * s07 统计分析「实现真值」导出（屏级，**逐档**，第二轮：每档 3 张图 + 概况）。
 *
 * 五档各组合一次（档位条 + 时间行 + KPI + pane），导出 build/parity/impl-s07-{day|week|month|year|all}.json，
 * 与 .open-design/parity/proto-screens.json 的 s07 对照（原生栈按语义树取数）。
 *
 * 判据分两层：结构（每档只出现本档的锚点）+ 几何（卡片 361、.pad 容器 393、档位条 361×54）。
 * 页头（返回 + 「统计分析」）不参与组合：原型把标题放在外壳 appbar 里。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h6000dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class S07StatsParityTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val chain: TestRule = RuleChain.outerRule(RegisterComponentActivityRule()).around(compose)

    private val month = "2026-10"
    private val today: LocalDate = LocalDate.of(2026, 10, 18)

    /** 原型 s07 的 6 个分类（686/214/862/328/268/110，合计 2468）。 */
    private val breakdown = listOf(
        CategoryAmount("购物", 862.0),
        CategoryAmount("餐饮", 686.0),
        CategoryAmount("娱乐", 328.0),
        CategoryAmount("居住", 268.0),
        CategoryAmount("交通", 214.0),
        CategoryAmount("医疗", 110.0),
    )

    private val todayTxs = listOf(
        Transaction(type = 0, amount = 38.0, categoryName = "交通", date = "2026-10-18", dateTime = "2026-10-18 08:12:00"),
        Transaction(type = 0, amount = 86.0, categoryName = "餐饮", date = "2026-10-18", dateTime = "2026-10-18 12:30:00"),
    )

    private fun dayStats(): PeriodStats = PeriodStats(
        unitKey = "day",
        fromDate = "2026-10-18",
        toDate = "2026-10-18",
        totalExpense = 268.0,
        totalIncome = 1200.0,
        transactionCount = 4,
        buckets = (0 until 24).map { PeriodBucket(label = it.toString()) }
            .toMutableList()
            .also {
                it[12] = PeriodBucket(label = "12", expense = 86.0, count = 1)
                it[19] = PeriodBucket(label = "19", expense = 58.0, count = 1)
            },
    )

    private fun weekStats(): PeriodStats = PeriodStats(
        unitKey = "week",
        fromDate = "2026-10-12",
        toDate = "2026-10-18",
        totalExpense = 832.0,
        totalIncome = 5000.0,
        transactionCount = 12,
        buckets = (0 until 7).map { PeriodBucket(label = it.toString()) }
            .toMutableList()
            .also {
                it[0] = PeriodBucket(label = "一", expense = 66.0, income = 900.0, count = 1)
                it[6] = PeriodBucket(label = "日", expense = 268.0, income = 1200.0, count = 3)
            },
    )

    private fun monthStats(): PeriodStats = PeriodStats(
        unitKey = "month",
        fromDate = "2026-10-01",
        toDate = "2026-10-31",
        totalExpense = 2468.0,
        totalIncome = 5000.0,
        transactionCount = 38,
        buckets = (1..31).map { day ->
            PeriodBucket(label = day.toString(), expense = if (day == 11) 274.0 else 0.0, count = if (day == 11) 3 else 0)
        },
    )

    private fun yearStats(): PeriodStats = PeriodStats(
        unitKey = "year",
        fromDate = "2026-01-01",
        toDate = "2026-10-18",
        totalExpense = 18420.0,
        totalIncome = 32000.0,
        transactionCount = 268,
        buckets = (1..12).map {
            PeriodBucket(
                label = it.toString(),
                expense = if (it == 7) 2856.0 else 1200.0,
                income = 3000.0,
                count = 34,
            )
        },
    )

    private fun allStats(): PeriodStats = PeriodStats(
        unitKey = "all",
        fromDate = "2018-03-01",
        toDate = "2026-10-18",
        totalExpense = 42180.0,
        totalIncome = 76000.0,
        transactionCount = 612,
        buckets = (2018..2026).map { PeriodBucket(label = it.toString(), expense = 4000.0, income = 7000.0, count = 70) },
    )

    private fun statsOf(unit: FinancePeriod): PeriodStats = when (unit) {
        FinancePeriod.DAY -> dayStats()
        FinancePeriod.WEEK -> weekStats()
        FinancePeriod.MONTH -> monthStats()
        FinancePeriod.YEAR -> yearStats()
        FinancePeriod.ALL -> allStats()
    }

    /** 按 FinanceStatsScreen 的真实排布组合一档（档位条 → 时间行 → KPI → pane）。 */
    private fun composeUnit(unit: FinancePeriod) {
        val stats = statsOf(unit)
        compose.setContent {
            MonitorTheme(themeId = "apple") {
                val t = LocalDesignTokens.current
                Box(Modifier.fillMaxSize().background(Color.White).testTag("screen-s07")) {
                    androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.fillMaxSize().testTag("s07-content"),
                        contentPadding = PaddingValues(top = t.space2, bottom = t.space6),
                    ) {
                        item(key = "bar") {
                            FinanceStatsPeriodBar(selected = unit, onSelect = {}, modifier = Modifier.testTag("s07-periodbar"))
                        }
                        item(key = "timerow") {
                            if (unit == FinancePeriod.MONTH) {
                                FinanceStatsMonthBlock(
                                    monthText = monthLabelOf(month),
                                    categoryCount = breakdown.size,
                                    onPrevious = {},
                                    onNext = {},
                                    previousModifier = Modifier.testTag("s07-prev"),
                                    nextModifier = Modifier.testTag("s07-next"),
                                )
                            } else {
                                FinanceStatsRangeHint(unit, stats, today, Modifier.testTag("s07-rangehint"))
                            }
                        }
                        item(key = "kpis") {
                            Spacer(Modifier.height(t.space3))
                            FinanceStatsKpiRow(stats, Modifier.testTag("s07-kpis"))
                        }
                        item(key = "pane") {
                            // 与屏内一致：分类 / 桶 / 指标都是页面级状态（这里在测试壳里复刻）
                            var category by remember { mutableStateOf<String?>(null) }
                            var bucket by remember { mutableIntStateOf(-1) }
                            var metric by remember { mutableStateOf(S07Metric.EXPENSE) }
                            FinanceStatsPeriodPane(
                                unit = unit,
                                stats = stats,
                                breakdown = breakdown,
                                today = today,
                                yearMonth = month,
                                transactions = if (unit == FinancePeriod.DAY) todayTxs else emptyList(),
                                selectedCategory = category,
                                onSelectCategory = { category = it },
                                selectedBucket = bucket,
                                onSelectBucket = { bucket = it },
                                metric = metric,
                                onMetricChange = { metric = it },
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun exportAndCheck(unit: FinancePeriod, mustHave: List<String>, mustNot: List<String>) {
        val items = withMergedTexts(
            collectTaggedNodes(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode(), compose.density),
            collectMergedTexts(compose),
        )
        val key = unit.key
        writeScreens(mapOf("s07-" + key to items), File("build/parity/impl-s07-" + key + ".json"))
        val ids = items.map { it.id }.toSet()
        mustHave.forEach { assertTrue("s07-" + key + " 缺锚点 " + it, ids.contains(it)) }
        mustNot.forEach { assertFalse("s07-" + key + " 不该出现 " + it, ids.contains(it)) }
        println("PARITY(s07-" + key + ") tags=" + items.size + " " + items.joinToString { it.id })
    }

    private fun node(id: String): TaggedNode {
        val items = collectTaggedNodes(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode(), compose.density)
        return items.firstOrNull { it.id == id } ?: error("缺锚点 " + id)
    }

    @Test
    fun `今日档三图加概况`() {
        composeUnit(FinancePeriod.DAY)
        exportAndCheck(
            FinancePeriod.DAY,
            listOf(
                "s07-periodbar", "s07-period-day", "s07-rangehint", "s07-kpis", "s07-pane-day",
                "s07-chart-day", "s07-metric-day", "s07-rank-day", "s07-ring-day", "s07-legend-day", "s07-stats-day",
            ),
            listOf("s07-monthbar", "s07-chart-week-extra", "s07-legend-year", "s07-metric-week", "s07-rank-month"),
        )
    }

    @Test
    fun `本周档三图无指标分段`() {
        composeUnit(FinancePeriod.WEEK)
        exportAndCheck(
            FinancePeriod.WEEK,
            listOf(
                "s07-rangehint", "s07-kpis", "s07-pane-week",
                "s07-chart-week", "s07-chart-week-extra", "s07-ring-week", "s07-legend-week", "s07-stats-week",
            ),
            // 本周固定双柱：没有指标分段，也没有排行卡
            listOf("s07-metric-week", "s07-rank-week", "s07-monthbar", "s07-chart-month-extra"),
        )
    }

    @Test
    fun `本月档四图与几何对齐原型`() {
        composeUnit(FinancePeriod.MONTH)
        exportAndCheck(
            FinancePeriod.MONTH,
            listOf(
                "s07-periodbar", "s07-period-month", "s07-monthbar", "s07-prev", "s07-next", "s07-kpis", "s07-pane-month",
                "s07-chart-month", "s07-metric-month", "s07-chart-month-extra",
                "s07-ring-month", "s07-legend-month", "s07-rank-month", "s07-stats-month",
            ),
            listOf("s07-rangehint", "s07-chart-year-extra", "s07-top-month", "s07-legend-day"),
        )
        // 原型：档位条 361×54（x 16）、KPI 361、卡片 361、.pad 容器 393
        assertEquals("档位条宽 = 393 - 2×16", 361f, node("s07-periodbar").w, 0.5f)
        assertEquals("档位条高 = 44 + 2×4 + 2×1", 54f, node("s07-periodbar").h, 1f)
        assertEquals("KPI 三格宽 = 361", 361f, node("s07-kpis").w, 0.5f)
        assertEquals("主图卡宽 = 361", 361f, node("s07-chart-month").w, 0.5f)
        assertEquals("累计折线卡宽 = 361", 361f, node("s07-chart-month-extra").w, 0.5f)
        assertEquals("分类构成卡宽 = 361", 361f, node("s07-ring-month").w, 0.5f)
        assertEquals("排行卡宽 = 361", 361f, node("s07-rank-month").w, 0.5f)
        assertEquals("概况卡锚点 = .pad 容器（393）", 393f, node("s07-stats-month").w, 0.5f)
        assertEquals("概况卡高 = 34 + 22 + 8 + 3×25 + 2×8", 155f, node("s07-stats-month").h, 3f)
        assertEquals("pane 容器宽 393", 393f, node("s07-pane-month").w, 0.5f)
        println(
            "PARITY(s07-month) geometry chart=" + node("s07-chart-month").w + "x" + node("s07-chart-month").h +
                " extra=" + node("s07-chart-month-extra").w + "x" + node("s07-chart-month-extra").h +
                " ring=" + node("s07-ring-month").w + "x" + node("s07-ring-month").h +
                " rank=" + node("s07-rank-month").w + "x" + node("s07-rank-month").h +
                " stats=" + node("s07-stats-month").w + "x" + node("s07-stats-month").h,
        )
    }

    @Test
    fun `本年档三图带指标与 Top 5`() {
        composeUnit(FinancePeriod.YEAR)
        exportAndCheck(
            FinancePeriod.YEAR,
            listOf(
                "s07-rangehint", "s07-kpis", "s07-pane-year",
                "s07-chart-year", "s07-metric-year", "s07-chart-year-extra", "s07-top-year", "s07-legend-year", "s07-stats-year",
            ),
            listOf("s07-monthbar", "s07-ring-year", "s07-rank-year", "s07-chart-month"),
        )
    }

    @Test
    fun `全部档三图带净值折线与 Top 5`() {
        composeUnit(FinancePeriod.ALL)
        exportAndCheck(
            FinancePeriod.ALL,
            listOf(
                "s07-rangehint", "s07-kpis", "s07-pane-all",
                "s07-chart-all", "s07-metric-all", "s07-chart-all-extra", "s07-top-all", "s07-legend-all", "s07-stats-all",
            ),
            listOf("s07-monthbar", "s07-ring-all", "s07-rank-all", "s07-chart-day"),
        )
    }

    /**
     * 交互实测：点主图柱区 → 卡底出现读数行（原型第二轮「点柱读数」）。
     *
     * 读数行只在选中桶时出现，所以「有没有这个文本」就是「点击有没有真的接上」的判据；
     * 具体数值属于纯派生（见 FinanceStatsInteractionCopyTest），这里不重复断言。
     */
    @Test
    fun `点主图出读数`() {
        composeUnit(FinancePeriod.MONTH)
        compose.onNodeWithTag("s07-chart-month").performTouchInput {
            click(Offset(width * 0.35f, height * 0.45f))
        }
        compose.waitForIdle()
        val readouts = compose.onAllNodesWithText(" · 支出 ", substring = true).fetchSemanticsNodes()
        assertTrue("点柱后应出现读数行", readouts.isNotEmpty())
    }

    /** 交互实测：点图例行 → 环卡出现「已高亮 …」读数（第二轮图例高亮）。 */
    @Test
    fun `点图例出高亮`() {
        composeUnit(FinancePeriod.MONTH)
        compose.onAllNodesWithTag("row.legend")[0].performClick()
        compose.waitForIdle()
        val readouts = compose.onAllNodesWithContentDescription("已高亮 购物", substring = true).fetchSemanticsNodes()
        assertTrue("点图例后应有高亮读数", readouts.isNotEmpty())
        // 再点同一行恢复：高亮读数消失
        compose.onAllNodesWithTag("row.legend")[0].performClick()
        compose.waitForIdle()
        assertTrue(
            "再点应恢复",
            compose.onAllNodesWithContentDescription("已高亮 购物", substring = true).fetchSemanticsNodes().isEmpty(),
        )
    }

    /** 第三轮联动：点排行行 → 环图例 / 分片同步高亮（同一 selectedCategory）。 */
    @Test
    fun `点排行行环同步高亮`() {
        composeUnit(FinancePeriod.MONTH)
        compose.onAllNodesWithTag("rank.row")[0].performClick()
        compose.waitForIdle()
        val highlighted = compose.onAllNodesWithContentDescription("已高亮 购物", substring = true).fetchSemanticsNodes()
        assertTrue("点排行行后环上应出现同一分类的高亮读数", highlighted.isNotEmpty())
        // 再点同一行取消：环上的高亮读数一起消失
        compose.onAllNodesWithTag("rank.row")[0].performClick()
        compose.waitForIdle()
        assertTrue(
            "再点应恢复",
            compose.onAllNodesWithContentDescription("已高亮 购物", substring = true).fetchSemanticsNodes().isEmpty(),
        )
    }

    /** 第三轮联动：点环分片（环带上的点）→ 环出现该分片的高亮读数。 */
    @Test
    fun `点环分片出高亮`() {
        composeUnit(FinancePeriod.MONTH)
        // 卡内坐标：17dp 内边距 + 22dp 标题 + 8dp 间距 + 环心 75dp = 122dp；环带半径 57dp
        // → 12 点方向环带上的点 = (宽/2 + 10dp, 65dp)，落在第一片（购物）里
        compose.onNodeWithTag("s07-ring-month").performTouchInput {
            click(Offset(width / 2f + 10.dp.toPx(), 65.dp.toPx()))
        }
        compose.waitForIdle()
        val highlighted = compose.onAllNodesWithContentDescription("已高亮", substring = true).fetchSemanticsNodes()
        assertTrue("点环分片后应有高亮读数", highlighted.isNotEmpty())
    }
}
