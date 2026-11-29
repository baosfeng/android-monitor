package com.bsfeng.monitor.finance.ui

// s07 第二轮交互文案的回归（读数行 / 卡头副行 / 图 2 标题 / 排行标题 / 提示行）。
// 全部是纯函数：today 由用例传入、无系统时钟，JVM 直跑。

import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FinanceStatsInteractionCopyTest {

    private val today: LocalDate = LocalDate.of(2026, 10, 18)

    private fun bucket(
        label: String,
        expense: Double = 0.0,
        income: Double = 0.0,
        count: Int = 0,
    ): PeriodBucket = PeriodBucket(label = label, expense = expense, income = income, count = count)

    @Test
    fun `柱图读数按档写横轴单位`() {
        // 原型 s07:185「12 时 · 支出 ¥86 · 1 笔」
        assertEquals(
            "12 时 · 支出 ¥86 · 1 笔",
            s07BarReadout(FinancePeriod.DAY, bucket("12", 86.0, 0.0, 1), S07Metric.EXPENSE),
        )
        // 原型 s07:215「11 日 · 支出 ¥274 · 3 笔」
        assertEquals(
            "11 日 · 支出 ¥274 · 3 笔",
            s07BarReadout(FinancePeriod.MONTH, bucket("11", 274.0, 0.0, 3), S07Metric.EXPENSE),
        )
        // 原型 s07:248「2026 年 · 支出 ¥18,420 · 170 笔」
        assertEquals(
            "2026 年 · 支出 ¥18,420 · 170 笔",
            s07BarReadout(FinancePeriod.ALL, bucket("2026", 18420.0, 0.0, 170), S07Metric.EXPENSE),
        )
        // 切到收入用收入分桶；切到笔数不重复写笔数
        assertEquals(
            "12 时 · 收入 ¥1,200 · 3 笔",
            s07BarReadout(FinancePeriod.DAY, bucket("12", 86.0, 1200.0, 3), S07Metric.INCOME),
        )
        assertEquals("12 时 · 3 笔", s07BarReadout(FinancePeriod.DAY, bucket("12", 86.0, 0.0, 3), S07Metric.COUNT))
    }

    @Test
    fun `本周与本年读数带支出收入笔数`() {
        // 原型 s07:200 / s07:233
        assertEquals("18 日 · 支出 ¥268 · 收入 ¥1,200 · 3 笔", s07WeekReadout("18", bucket("日", 268.0, 1200.0, 3)))
        assertEquals("7 月 · 支出 ¥2,856 · 收入 ¥3,000 · 34 笔", s07YearReadout("7", bucket("7", 2856.0, 3000.0, 34)))
    }

    @Test
    fun `累计读数按档写至哪个单位`() {
        assertEquals("至 18 日 · 累计支出 ¥2,468", s07CumulativeReadout(FinancePeriod.MONTH, "18", 2468f, net = false))
        assertEquals("至 10 月 · 累计支出 ¥18,420", s07CumulativeReadout(FinancePeriod.YEAR, "10", 18420f, net = false))
        // 全部档是累计净值
        assertEquals("至 2026 年 · 累计净值 ¥33,820", s07CumulativeReadout(FinancePeriod.ALL, "2026", 33820f, net = true))
    }

    @Test
    fun `图例排行与 Top 读数逐字`() {
        // 原型 s07:191 / 224 / 239
        assertEquals(
            "已高亮 购物 ¥862（35%）· 其余分片 40% 不透明",
            s07RingReadout("购物", 862.0, 2468.0),
        )
        assertEquals("购物 · 支出 ¥862 · 占比 35%", s07RankReadout("购物", 862.0, 2468.0))
        assertEquals("已选 购物 ¥4,862（26%）", s07TopSelectReadout("购物", 4862.0, 18420.0))
        // 分母为 0 时给 0%，不出 NaN
        assertEquals("已选 餐饮 ¥0（0%）", s07TopSelectReadout("餐饮", 0.0, 0.0))
    }

    @Test
    fun `卡头副行跟指标换单位`() {
        assertEquals("0–23 时 · 单位 ¥", s07MainCaption(FinancePeriod.DAY, null, today, S07Metric.EXPENSE))
        assertEquals("0–23 时 · 单位 笔", s07MainCaption(FinancePeriod.DAY, null, today, S07Metric.COUNT))
        assertEquals("逐日 · 未到期按 0 计", s07MainCaption(FinancePeriod.MONTH, null, today, S07Metric.EXPENSE))
        assertEquals("1–10 月 · 单位 ¥", s07MainCaption(FinancePeriod.YEAR, null, today, S07Metric.EXPENSE))
        // 本周档没有副行（口径在右上 meta），指标分段也不存在
        assertEquals("", s07MainCaption(FinancePeriod.WEEK, null, today, S07Metric.EXPENSE))
    }

    @Test
    fun `图 2 标题与口径`() {
        assertEquals("本周累计支出", s07ExtraTitle(FinancePeriod.WEEK))
        assertEquals("本月累计支出", s07ExtraTitle(FinancePeriod.MONTH))
        assertEquals("本年累计支出", s07ExtraTitle(FinancePeriod.YEAR))
        assertEquals("历年累计净值", s07ExtraTitle(FinancePeriod.ALL))
        assertEquals("累计 · 单位 ¥", s07ExtraMeta(FinancePeriod.MONTH))
        assertEquals("累计收入 − 支出 · 单位 ¥", s07ExtraMeta(FinancePeriod.ALL))
    }

    @Test
    fun `排行标题与口径`() {
        assertEquals("今日分类排行", s07RankTitle(FinancePeriod.DAY))
        assertEquals("本月分类排行", s07RankTitle(FinancePeriod.MONTH))
        assertEquals("Top 5 · 本日 4 类", s07RankMeta(FinancePeriod.DAY, 4))
        assertEquals("按金额降序", s07RankMeta(FinancePeriod.MONTH, 6))
    }

    @Test
    fun `Top 提示行与默认提示`() {
        assertEquals("点分类看月度趋势 · 其余 12 类合计 ¥4,696", s07TopHint(FinancePeriod.YEAR, "其余 12 类合计 ¥4,696"))
        assertEquals("点分类看该类逐年支出 · 其余 12 类合计 ¥2,866", s07TopHint(FinancePeriod.ALL, "其余 12 类合计 ¥2,866"))
        assertEquals("点分类看月度趋势", s07TopHint(FinancePeriod.YEAR, null))
        assertTrue(s07RingHint().startsWith("点图例"))
        assertEquals("点折线看累计净值", s07CumulativeHint(net = true))
        assertEquals("点折线看累计支出", s07CumulativeHint(net = false))
    }

    @Test
    fun `本周日号去前导零`() {
        assertEquals("18", s07DayNumberOf("2026-10-18"))
        assertEquals("8", s07DayNumberOf("2026-10-08"))
        assertEquals("", s07DayNumberOf(""))
    }

    @Test
    fun `非支出指标不再说退款不画柱`() {
        val note = "逐日桶 · 未到期日期按 0 计 · 含退款抵扣 ¥-30（不画柱）"
        assertEquals(note, s07NoteForMetric(note, S07Metric.EXPENSE))
        assertEquals("逐日桶 · 未到期日期按 0 计", s07NoteForMetric(note, S07Metric.INCOME))
        assertEquals("逐日桶 · 未到期日期按 0 计", s07NoteForMetric(note, S07Metric.COUNT))
    }
}