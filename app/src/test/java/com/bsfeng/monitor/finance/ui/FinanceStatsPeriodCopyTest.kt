package com.bsfeng.monitor.finance.ui

// s07 五档文案的回归（.open-design/src/screens/s07-统计分析.html 逐字）。
// 都是纯函数：无 Android 依赖、无系统时钟（today 由用例传入），JVM 直跑。

import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FinanceStatsPeriodCopyTest {

    private val today: LocalDate = LocalDate.of(2026, 10, 18)

    private fun stats(
        from: String,
        to: String,
        expense: Double = 0.0,
        income: Double = 0.0,
        count: Int = 0,
        buckets: List<PeriodBucket> = emptyList(),
    ): PeriodStats = PeriodStats(
        unitKey = "week",
        fromDate = from,
        toDate = to,
        totalExpense = expense,
        totalIncome = income,
        transactionCount = count,
        buckets = buckets,
    )

    private fun tx(day: String, time: String, amount: Double, category: String): Transaction =
        Transaction(type = 0, amount = amount, categoryName = category, date = day, dateTime = day + " " + time)

    @Test
    fun `区间行五档逐字`() {
        // 原型 s07:115-120
        assertEquals("今天 · 10 月 18 日（周日）", s07RangeHint(FinancePeriod.DAY, null, today))
        assertEquals(
            "本周 · 10 月 12 日 – 10 月 18 日 · 7 天",
            s07RangeHint(FinancePeriod.WEEK, stats("2026-10-12", "2026-10-18"), today),
        )
        assertEquals(
            "今年 · 1 月 1 日 – 10 月 18 日 · 291 天",
            s07RangeHint(FinancePeriod.YEAR, stats("2026-01-01", "2026-10-18"), today),
        )
        assertEquals(
            "全部 · 2018 年 3 月 – 2026 年 10 月 · 8 年 7 个月",
            s07RangeHint(FinancePeriod.ALL, stats("2018-03-01", "2026-10-18"), today),
        )
        // 本月档的位置由月份条占着，区间行为空（两者互斥）
        assertEquals("", s07RangeHint(FinancePeriod.MONTH, null, today))
        // 该档统计还没取到时只给首词，不用占位符拼假区间
        assertEquals("本周", s07RangeHint(FinancePeriod.WEEK, null, today))
    }

    @Test
    fun `空态标题按档`() {
        // 原型 s07:349-355
        assertEquals("本月还没有可统计的支出", s07PeriodEmptyTitle(FinancePeriod.MONTH))
        assertEquals("今天还没有可统计的支出", s07PeriodEmptyTitle(FinancePeriod.DAY))
        assertEquals("本周还没有可统计的支出", s07PeriodEmptyTitle(FinancePeriod.WEEK))
        assertEquals("今年还没有可统计的支出", s07PeriodEmptyTitle(FinancePeriod.YEAR))
        assertEquals("还没有可统计的支出", s07PeriodEmptyTitle(FinancePeriod.ALL))
    }

    @Test
    fun `主图标题与右上口径逐字`() {
        assertEquals("今日逐时支出", s07MainTitle(FinancePeriod.DAY))
        assertEquals("本周每日收支", s07MainTitle(FinancePeriod.WEEK))
        assertEquals("本月每日支出", s07MainTitle(FinancePeriod.MONTH))
        assertEquals("本年收支走势", s07MainTitle(FinancePeriod.YEAR))
        assertEquals("历年支出", s07MainTitle(FinancePeriod.ALL))
        // 指标切换后标题要跟着换，不然「本月每日支出」下面画的是笔数
        assertEquals("本月每日笔数", s07MainTitle(FinancePeriod.MONTH, S07Metric.COUNT))
        assertEquals("今日逐时收入", s07MainTitle(FinancePeriod.DAY, S07Metric.INCOME))
        assertEquals("历年笔数", s07MainTitle(FinancePeriod.ALL, S07Metric.COUNT))
        assertEquals("本年逐月笔数", s07MainTitle(FinancePeriod.YEAR, S07Metric.COUNT))
        assertEquals("本年收支走势", s07MainTitle(FinancePeriod.YEAR, S07Metric.INCOME))

        assertEquals("0–23 时 · 单位 ¥", s07MainMeta(FinancePeriod.DAY, null, today))
        assertEquals("周一 – 周日 · 单位 ¥", s07MainMeta(FinancePeriod.WEEK, null, today))
        assertEquals("逐日 · 单位 ¥", s07MainMeta(FinancePeriod.MONTH, null, today))
        // 本年档只到当前月，不谎报 1–12 月
        assertEquals("1–10 月 · 单位 ¥", s07MainMeta(FinancePeriod.YEAR, stats("2026-01-01", "2026-10-18"), today))
        assertEquals("逐年 · 单位 ¥", s07MainMeta(FinancePeriod.ALL, null, today))
    }

    @Test
    fun `卡标题按档`() {
        assertEquals("今日分类构成", s07RingTitle(FinancePeriod.DAY))
        assertEquals("本月分类构成", s07RingTitle(FinancePeriod.MONTH))
        assertEquals("今日概况", s07StatsTitle(FinancePeriod.DAY))
        assertEquals("本年概况", s07StatsTitle(FinancePeriod.YEAR))
        assertEquals("本年 Top 5 分类", s07TopTitle(FinancePeriod.YEAR))
        assertEquals("全部 Top 5 分类", s07TopTitle(FinancePeriod.ALL))
    }

    @Test
    fun `本周图注给支出最高与收入单日最高`() {
        val buckets = (1..7).map { PeriodBucket(label = it.toString()) }.toMutableList()
        buckets[6] = PeriodBucket(label = "日", expense = 268.0, income = 1200.0)
        val note = s07WeekNote(stats("2026-10-12", "2026-10-18", 832.0, 5000.0, 12, buckets))
        // 原型 s07:195：支出最高 10/18 ¥268 · 收入单日最高 10/18 ¥1,200
        assertEquals("支出最高 10/18 ¥268 · 收入单日最高 10/18 ¥1,200", note)
        // 没有数据时给占位符，不编日期
        assertEquals("支出最高 — · 收入单日最高 —", s07WeekNote(null))
    }

    @Test
    fun `本月图注说明未到期日期按零计`() {
        assertEquals(
            "逐日桶 · 未到期日期按 0 计，不参与最高一天",
            s07MainNote(FinancePeriod.MONTH, null, today, emptyList()),
        )
    }

    @Test
    fun `本年图注给出未开始月份与截至日`() {
        // 原型 s07:269
        assertEquals("11–12 月尚未开始；10 月为截至 10/18 的累计", s07YearNote(today))
        // 11 月时只剩 12 一个月，区间不能写成「12–12 月」
        assertEquals("12 月尚未开始；11 月为截至 11/29 的累计", s07YearNote(LocalDate.of(2026, 11, 29)))
        assertEquals("12 月为截至 12/31 的累计", s07YearNote(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun `全部图注给最早一笔与末年口径`() {
        assertEquals(
            "最早一笔在 2018 年 3 月 · 2026 年为年内累计",
            s07AllNote(stats("2018-03-01", "2026-10-18"), today),
        )
        // 末年在往年 → 说全年，不说「年内累计」
        assertEquals(
            "最早一笔在 2018 年 3 月 · 2025 年为全年",
            s07AllNote(stats("2018-03-01", "2025-12-31"), today),
        )
        assertEquals("还没有可统计的支出", s07AllNote(null, today))
    }

    @Test
    fun `今日图注列当天逐笔`() {
        val txs = listOf(
            tx("2026-10-18", "08:12:00", 38.0, "交通"),
            tx("2026-10-18", "12:30:00", 86.0, "餐饮"),
            tx("2026-10-18", "16:05:00", 86.0, "购物"),
            tx("2026-10-18", "19:40:00", 58.0, "娱乐"),
            tx("2026-10-17", "10:00:00", 99.0, "其他日"),
        )
        // 原型 s07:160
        assertEquals(
            "08:00 交通 ¥38 · 12:00 餐饮 ¥86 · 16:00 购物 ¥86 · 19:00 娱乐 ¥58",
            s07DayHourListing(txs, today),
        )
        // 超过 4 笔截断并补「等 N 笔」
        val more = txs + tx("2026-10-18", "21:00:00", 12.0, "零食") + tx("2026-10-18", "22:00:00", 8.0, "饮水")
        assertTrue(s07DayHourListing(more, today)!!.endsWith(" · 等 2 笔"))
        // 当天没有账 → null（由图注退回分桶口径，不伪造「今天没花钱」）
        assertEquals(null, s07DayHourListing(txs, LocalDate.of(2026, 10, 20)))
    }

    @Test
    fun `今日图注兜底只讲分桶合计`() {
        val note = s07MainNote(FinancePeriod.DAY, stats("2026-10-18", "2026-10-18", 268.0), today, emptyList())
        assertEquals("逐时桶 · 合计 ¥268", note)
        assertFalse(note.contains("交通"))
    }

    @Test
    fun `主图读屏名带合计金额`() {
        val day = s07MainA11y(FinancePeriod.DAY, stats("2026-10-18", "2026-10-18", 268.0), today)
        assertEquals("今日 0 到 23 时逐时支出柱，合计 ¥268", day)
        val year = s07MainA11y(FinancePeriod.YEAR, stats("2026-01-01", "2026-10-18", 18420.0), today)
        assertEquals("本年 1 到 10 月支出与收入双线，支出累计 ¥18,420", year)
    }

    @Test
    fun `退款抵扣不画柱时图注写明`() {
        // 本月：263 = 268 + 25 + (-30 退款抵扣)，柱面只见 293 —— 图注必须把差额说出来
        val buckets = listOf(
            PeriodBucket(label = "10", expense = 268.0),
            PeriodBucket(label = "22", expense = 25.0),
            PeriodBucket(label = "29", expense = -30.0),
        )
        val month = stats("2026-11-01", "2026-11-30", expense = 263.0, buckets = buckets)
        assertEquals(-30.0, s07RefundDeduction(month)!!, 0.001)
        assertEquals(
            "逐日桶 · 未到期日期按 0 计，不参与最高一天 · 含退款抵扣 ¥-30（不画柱）",
            s07MainNote(FinancePeriod.MONTH, month, today, emptyList()),
        )
        // 没有负值桶 → 不追加这句话（不制造无关信息）
        val plain = stats("2026-11-01", "2026-11-30", expense = 293.0, buckets = buckets.take(2))
        assertEquals(null, s07RefundDeduction(plain))
        assertEquals("逐日桶 · 未到期日期按 0 计，不参与最高一天", s07MainNote(FinancePeriod.MONTH, plain, today, emptyList()))
    }

    @Test
    fun `全负支出时主图给退款说明而不是空图`() {
        // 今天只有一笔退款：柱全负 → 不画网格，换成一句说明
        assertEquals(
            "本档支出为退款抵扣 ¥-30，无正向支出可绘制",
            s07EmptyChartNote(stats("2026-11-29", "2026-11-29", expense = -30.0)),
        )
        assertEquals("本档没有支出，暂无可绘制的柱", s07EmptyChartNote(stats("2026-11-29", "2026-11-29", expense = 0.0)))
        assertEquals("本档没有支出，暂无可绘制的柱", s07EmptyChartNote(null))
        // 全负时图注不再重复同一句退款（主图卡已用说明行讲过）
        val onlyRefund = stats("2026-11-29", "2026-11-29", expense = -30.0, buckets = listOf(PeriodBucket(label = "15", expense = -30.0)))
        assertEquals("逐时桶 · 合计 ¥-30", s07MainNote(FinancePeriod.DAY, onlyRefund, today, emptyList()))
        // 非今日档全负：图注留空（说明行已经讲清，不再叠「支出最高 —」）
        assertEquals("", s07MainNote(FinancePeriod.WEEK, onlyRefund, today, emptyList()))
    }

    @Test
    fun `今日逐笔里的退款行写负数`() {
        val txs = listOf(
            tx("2026-10-18", "12:30:00", 86.0, "餐饮"),
            tx("2026-10-18", "15:00:00", -30.0, "餐饮"),
        )
        // 退款写成「15:00 餐饮 ¥30」会被读成花了 30，必须带负号（支出合计 56 才对得上）
        assertEquals("12:00 餐饮 ¥86 · 15:00 餐饮 -¥30", s07DayHourListing(txs, today))
    }
}