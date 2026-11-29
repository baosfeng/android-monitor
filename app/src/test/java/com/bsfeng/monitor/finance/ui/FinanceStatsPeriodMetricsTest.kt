package com.bsfeng.monitor.finance.ui

// s07 概况卡三行的回归（红线：每档只出现本档口径的数）。
// 纯函数：无 Android 依赖、today 由用例传入，JVM 直跑。

import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class FinanceStatsPeriodMetricsTest {

    private val today: LocalDate = LocalDate.of(2026, 10, 18)

    private fun stats(
        from: String,
        to: String,
        expense: Double,
        count: Int,
        buckets: List<PeriodBucket> = emptyList(),
    ): PeriodStats = PeriodStats(
        unitKey = "month",
        fromDate = from,
        toDate = to,
        totalExpense = expense,
        transactionCount = count,
        buckets = buckets,
    )

    private fun labels(vararg values: Pair<String, Double>): List<PeriodBucket> =
        values.map { PeriodBucket(label = it.first, expense = it.second) }

    private fun tx(millis: String, amount: Double): Transaction =
        Transaction(type = 0, amount = amount, date = "2026-10-18", dateTime = "2026-10-18 " + millis)

    @Test
    fun `今日概况三行`() {
        val rows = s07StatsRows(
            FinancePeriod.DAY,
            stats("2026-10-18", "2026-10-18", 268.0, 4),
            today,
            "2026-10",
            listOf(tx("08:00:00", 38.0), tx("12:00:00", 86.0)),
        )
        assertEquals(listOf("笔数", "单笔均值", "最大一笔"), rows.map { it.label })
        assertEquals(listOf("4 笔", "¥67", "¥86"), rows.map { it.value })
        // 笔数与单笔均值同源（268 / 4 = 67）
        assertEquals(false, rows[0].expense)
        assertEquals(true, rows[1].expense)
    }

    @Test
    fun `今日没有交易列表时最大一笔给占位符`() {
        // 浏览月不是当前月：今天的账不在屏内数据源，不能拿别的数冒充「最大一笔」
        val rows = s07StatsRows(FinancePeriod.DAY, stats("2026-10-18", "2026-10-18", 268.0, 4), today, "2026-10", emptyList())
        assertEquals("—", rows[2].value)
        assertEquals("最大一笔", rows[2].label)
    }

    @Test
    fun `本周概况三行给最高一天`() {
        val buckets = (1..7).map { PeriodBucket(label = it.toString()) }.toMutableList()
        buckets[6] = PeriodBucket(label = "日", expense = 268.0)
        val rows = s07StatsRows(
            FinancePeriod.WEEK,
            stats("2026-10-12", "2026-10-18", 832.0, 12, buckets),
            today,
            "2026-10",
            emptyList(),
        )
        assertEquals("最高一天（10/18）", rows[2].label)
        assertEquals("¥268", rows[2].value)
        assertEquals("¥69", rows[1].value)
    }

    @Test
    fun `本月概况三行给最高一天`() {
        // 原型 s07:256-258：38 笔 / ¥65 / 最高一天（10/11）¥274
        val rows = s07StatsRows(
            FinancePeriod.MONTH,
            stats("2026-10-01", "2026-10-31", 2468.0, 38, labels("1" to 138.0, "11" to 274.0, "28" to 96.0)),
            today,
            "2026-10",
            emptyList(),
        )
        assertEquals(listOf("笔数", "单笔均值", "最高一天（10/11）"), rows.map { it.label })
        assertEquals(listOf("38 笔", "¥65", "¥274"), rows.map { it.value })
    }

    @Test
    fun `本年概况三行给最高月不给周均`() {
        // 原型 s07:289-291：268 笔 / ¥69 / 最高月（7 月）¥2,856
        val rows = s07StatsRows(
            FinancePeriod.YEAR,
            stats("2026-01-01", "2026-10-18", 18420.0, 268, labels("3" to 1200.0, "7" to 2856.0)),
            today,
            "2026-10",
            emptyList(),
        )
        assertEquals(listOf("笔数", "单笔均值", "最高月（7 月）"), rows.map { it.label })
        assertEquals(listOf("268 笔", "¥69", "¥2,856"), rows.map { it.value })
    }

    @Test
    fun `全部概况三行给覆盖跨度不给年均`() {
        // 原型 s07:322-324：612 笔 / ¥69 / 8 年 7 个月
        val rows = s07StatsRows(
            FinancePeriod.ALL,
            stats("2018-03-01", "2026-10-18", 42180.0, 612),
            today,
            "2026-10",
            emptyList(),
        )
        assertEquals(listOf("笔数", "单笔均值", "覆盖跨度"), rows.map { it.label })
        assertEquals(listOf("612 笔", "¥69", "8 年 7 个月"), rows.map { it.value })
    }

    @Test
    fun `单笔均值按元四舍五入`() {
        val rows = s07StatsRows(FinancePeriod.MONTH, stats("2026-10-01", "2026-10-31", 100.0, 3), today, "2026-10", emptyList())
        // 100 / 3 = 33.33 → ¥33
        assertEquals("¥33", rows[1].value)
        // 没有笔数时不做除法
        val emptyRows = s07StatsRows(FinancePeriod.MONTH, stats("2026-10-01", "2026-10-31", 0.0, 0), today, "2026-10", emptyList())
        assertEquals("—", emptyRows[1].value)
    }

    @Test
    fun `覆盖跨度按整月折算`() {
        assertEquals("8 年 7 个月", s07SpanText("2018-03-01", "2026-10-18"))
        assertEquals("1 年", s07SpanText("2025-01-05", "2026-01-31"))
        assertEquals("3 个月", s07SpanText("2026-01-01", "2026-04-30"))
        // 只有一个月的数据不该显示「0 个月」
        assertEquals("1 个月", s07SpanText("2026-10-01", "2026-10-18"))
        assertEquals("—", s07SpanText("", "2026-10-18"))
    }

    @Test
    fun `Top 5 之外给余量合计`() {
        val all = (1..17).map { CategoryAmount("分类" + it, 100.0) }
        assertEquals("其余 12 类合计 ¥1,200", s07TopRestText(all))
        // 分类数不足 5 个时不出这一行
        assertNull(s07TopRestText(all.take(5)))
        // 余量按展示顺序之外的金额求和（与 Top 5 不重复计数）
        val skewed = all.take(5) + listOf(CategoryAmount("小1", 30.0), CategoryAmount("小2", 12.0))
        assertEquals("其余 2 类合计 ¥42", s07TopRestText(skewed))
    }

    @Test
    fun `周桶日期从周一推七天`() {
        assertEquals(
            listOf("2026-10-12", "2026-10-13", "2026-10-14", "2026-10-15", "2026-10-16", "2026-10-17", "2026-10-18"),
            s07WeekDates("2026-10-12"),
        )
        assertEquals(emptyList<String>(), s07WeekDates(""))
    }

    @Test
    fun `今日最大一笔取支出绝对值`() {
        val txs = listOf(
            Transaction(type = 1, amount = 5000.0, date = "2026-10-18", dateTime = "2026-10-18 09:00:00"),
            Transaction(type = 0, amount = -20.0, date = "2026-10-18", dateTime = "2026-10-18 10:00:00"),
            Transaction(type = 0, amount = 86.0, date = "2026-10-18", dateTime = "2026-10-18 12:00:00"),
        )
        assertEquals(86.0, s07DayMaxExpense(txs, today)!!, 0.001)
        assertNull(s07DayMaxExpense(txs, LocalDate.of(2026, 10, 19)))
    }

    @Test
    fun `累计序列逐点累加`() {
        assertEquals(listOf(138f, 230f, 410f), s07Cumulative(listOf(138f, 92f, 180f)))
        assertEquals(emptyList<Float>(), s07Cumulative(emptyList()))
        // 退款（负额）照样累计：累计线可以往下走，不能把负值当 0
        assertEquals(listOf(100f, 70f), s07Cumulative(listOf(100f, -30f)))
    }

    @Test
    fun `累计净值是收入减支出`() {
        // 原型全部档：2018 年 2600 起，逐年累加
        assertEquals(
            listOf(2600f, 5000f, 9000f),
            s07CumulativeNet(income = listOf(3000f, 2400f, 4000f), expense = listOf(400f, 0f, 0f)),
        )
        // 长度不等时短的一侧按 0 补，不越界
        assertEquals(listOf(10f, 5f), s07CumulativeNet(listOf(10f), listOf(0f, 5f)))
    }

    @Test
    fun `排行条按本组最大值归一`() {
        val rows = s07RankRows(
            listOf(CategoryAmount("购物", 862.0), CategoryAmount("餐饮", 431.0), CategoryAmount("交通", 0.0)),
        )
        assertEquals(listOf("购物", "餐饮", "交通"), rows.map { it.name })
        assertEquals(1f, rows[0].fraction, 0.001f)
        assertEquals(0.5f, rows[1].fraction, 0.001f)
        assertEquals(0f, rows[2].fraction, 0.001f)
        // 只取前 limit 个
        assertEquals(2, s07RankRows((1..8).map { CategoryAmount("c" + it, 10.0) }, limit = 2).size)
    }

    @Test
    fun `占比百分数四舍五入且分母为零给零`() {
        assertEquals(35, s07SharePercent(862.0, 2468.0))
        assertEquals(32, s07SharePercent(86.0, 268.0))
        assertEquals(0, s07SharePercent(10.0, 0.0))
        assertEquals(100, s07SharePercent(50.0, 50.0))
    }
}
