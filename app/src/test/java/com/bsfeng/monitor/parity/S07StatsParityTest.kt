package com.bsfeng.monitor.parity

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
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
 * s07 统计分析「实现真值」导出（屏级，**逐档**）。
 *
 * 五档各组合一次（档位条 + 时间行 + KPI + pane），导出 build/parity/impl-s07-{day|week|month|year|all}.json，
 * 与 .open-design/parity/proto-screens.json 的 s07 对照（原生栈不比 URL，按语义树取数，见 open-design/references/impl-fidelity.md）。
 *
 * 判据分两层：
 * 1. 结构：每档只出现本档的锚点（非本年档不出现 s07-chart-year、非本月档不出现月份条）；
 * 2. 几何：宽度以原型为准（卡片 361、.pad 容器 393、档位条 361×54）。
 *
 * 页头（返回 + 「统计分析」）不参与组合：原型把标题放在外壳 appbar 里，锚点 y 从内容区顶端起算。
 * 假数据照原型 s07 定稿分片：支出 2468 / 收入 5000 / 6 类；本周 7 桶、本年 12 桶、全部 9 年。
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

    /** 今日交易（原型图注的逐笔清单：08:00 交通 / 12:00 餐饮 / 16:00 购物 / 19:00 娱乐）。 */
    private val todayTxs = listOf(
        Transaction(type = 0, amount = 38.0, categoryName = "交通", date = "2026-10-18", dateTime = "2026-10-18 08:12:00"),
        Transaction(type = 0, amount = 86.0, categoryName = "餐饮", date = "2026-10-18", dateTime = "2026-10-18 12:30:00"),
        Transaction(type = 0, amount = 86.0, categoryName = "购物", date = "2026-10-18", dateTime = "2026-10-18 16:05:00"),
        Transaction(type = 0, amount = 58.0, categoryName = "娱乐", date = "2026-10-18", dateTime = "2026-10-18 19:40:00"),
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
                it[8] = PeriodBucket(label = "8", expense = 38.0)
                it[12] = PeriodBucket(label = "12", expense = 86.0)
                it[16] = PeriodBucket(label = "16", expense = 86.0)
                it[19] = PeriodBucket(label = "19", expense = 58.0)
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
                it[0] = PeriodBucket(label = "一", expense = 66.0, income = 900.0)
                it[6] = PeriodBucket(label = "日", expense = 268.0, income = 1200.0)
            },
    )

    /** 本月档：浏览月整月区间 + 逐日桶（原型 31 天，18 日起为 0）。 */
    private fun monthStats(): PeriodStats = PeriodStats(
        unitKey = "month",
        fromDate = "2026-10-01",
        toDate = "2026-10-31",
        totalExpense = 2468.0,
        totalIncome = 5000.0,
        transactionCount = 38,
        buckets = (1..31).map { day ->
            PeriodBucket(label = day.toString(), expense = if (day == 11) 274.0 else 0.0)
        },
    )

    private fun yearStats(): PeriodStats = PeriodStats(
        unitKey = "year",
        fromDate = "2026-01-01",
        toDate = "2026-10-18",
        totalExpense = 18420.0,
        totalIncome = 32000.0,
        transactionCount = 268,
        buckets = (1..12).map { PeriodBucket(label = it.toString(), expense = if (it == 7) 2856.0 else 1200.0) },
    )

    private fun allStats(): PeriodStats = PeriodStats(
        unitKey = "all",
        fromDate = "2018-03-01",
        toDate = "2026-10-18",
        totalExpense = 42180.0,
        totalIncome = 76000.0,
        transactionCount = 612,
        buckets = (2018..2026).map { PeriodBucket(label = it.toString(), expense = 4000.0 + it % 100) },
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
                    // 原型 .content：padding 8 0 24 0（20-base.html:162-166）
                    androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.fillMaxSize().testTag("s07-content"),
                        contentPadding = PaddingValues(top = t.space2, bottom = t.space6),
                    ) {
                        item(key = "bar") {
                            FinanceStatsPeriodBar(
                                selected = unit,
                                onSelect = {},
                                modifier = Modifier.testTag("s07-periodbar"),
                            )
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
                            FinanceStatsPeriodPane(
                                unit = unit,
                                stats = stats,
                                breakdown = breakdown,
                                today = today,
                                yearMonth = month,
                                transactions = if (unit == FinancePeriod.DAY) todayTxs else emptyList(),
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /**
     * 导出该档真值并核对结构。
     *
     * @param mustHave 本档必须出现的锚点
     * @param mustNot 本档不该出现的锚点（跨档残留 = 档位没有驱动整页）
     */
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
        return items.firstOrNull { it.id == id } ?: error("缺锚点 $id")
    }

    @Test
    fun `今日档只出本档三块`() {
        composeUnit(FinancePeriod.DAY)
        exportAndCheck(
            FinancePeriod.DAY,
            listOf("s07-periodbar", "s07-period-day", "s07-rangehint", "s07-kpis", "s07-pane-day", "s07-chart-day", "s07-ring-day", "s07-stats-day"),
            listOf("s07-monthbar", "s07-chart-year", "s07-top-year", "s07-ring-month"),
        )
    }

    @Test
    fun `本周档只出本档三块`() {
        composeUnit(FinancePeriod.WEEK)
        exportAndCheck(
            FinancePeriod.WEEK,
            listOf("s07-rangehint", "s07-kpis", "s07-pane-week", "s07-chart-week", "s07-ring-week", "s07-stats-week"),
            listOf("s07-monthbar", "s07-chart-month", "s07-chart-year", "s07-top-all"),
        )
    }

    @Test
    fun `本月档保留月份条且几何对齐原型`() {
        composeUnit(FinancePeriod.MONTH)
        exportAndCheck(
            FinancePeriod.MONTH,
            listOf("s07-periodbar", "s07-period-month", "s07-monthbar", "s07-prev", "s07-next", "s07-kpis", "s07-pane-month", "s07-chart-month", "s07-ring-month", "s07-stats-month"),
            listOf("s07-rangehint", "s07-chart-year", "s07-top-year", "s07-ring-day"),
        )
        // 原型：档位条 361×54（x 16）、KPI 361、卡片 361、.pad 容器 393
        assertEquals("档位条宽 = 393 - 2×16", 361f, node("s07-periodbar").w, 0.5f)
        assertEquals("档位条高 = 44 + 2×4 + 2×1", 54f, node("s07-periodbar").h, 1f)
        assertEquals("KPI 三格宽 = 361", 361f, node("s07-kpis").w, 0.5f)
        assertEquals("主图卡宽 = 361", 361f, node("s07-chart-month").w, 0.5f)
        assertEquals("分类构成卡宽 = 361", 361f, node("s07-ring-month").w, 0.5f)
        assertEquals("分类构成卡高对照原型 369.5", 369.5f, node("s07-ring-month").h, 3f)
        assertEquals("概况卡锚点 = .pad 容器（393）", 393f, node("s07-stats-month").w, 0.5f)
        assertEquals("概况卡高对照原型 155", 155f, node("s07-stats-month").h, 3f)
        assertEquals("pane 容器宽 393", 393f, node("s07-pane-month").w, 0.5f)
        println(
            "PARITY(s07-month) geometry chart=" + node("s07-chart-month").w + "x" + node("s07-chart-month").h +
                " ring=" + node("s07-ring-month").w + "x" + node("s07-ring-month").h +
                " stats=" + node("s07-stats-month").w + "x" + node("s07-stats-month").h +
                " pane=" + node("s07-pane-month").w + "x" + node("s07-pane-month").h,
        )
    }

    @Test
    fun `本年档出双线与 Top 5`() {
        composeUnit(FinancePeriod.YEAR)
        exportAndCheck(
            FinancePeriod.YEAR,
            listOf("s07-rangehint", "s07-kpis", "s07-pane-year", "s07-chart-year", "s07-top-year", "s07-stats-year"),
            listOf("s07-monthbar", "s07-ring-year", "s07-ring-month", "s07-chart-month"),
        )
    }

    @Test
    fun `全部档出逐年柱与 Top 5`() {
        composeUnit(FinancePeriod.ALL)
        exportAndCheck(
            FinancePeriod.ALL,
            listOf("s07-rangehint", "s07-kpis", "s07-pane-all", "s07-chart-all", "s07-top-all", "s07-stats-all"),
            listOf("s07-monthbar", "s07-ring-all", "s07-chart-day", "s07-chart-year"),
        )
    }
}
