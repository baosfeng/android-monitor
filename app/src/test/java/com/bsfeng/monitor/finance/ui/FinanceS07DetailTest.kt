package com.bsfeng.monitor.finance.ui

// s07 第四轮「点柱 / 点节点展开该桶明细」的纯派生回归：
// 桶 → 日期区间（五档各自口径 + 越界兜底）与明细行文案（时间 · 分类 · 金额，退款负号）。
// today / yearMonth 都由用例传入、无系统时钟，JVM 直跑。

import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FinanceS07DetailTest {

    private val today: LocalDate = LocalDate.of(2026, 10, 18)

    private fun stats(unit: FinancePeriod, fromDate: String, labels: List<String>): PeriodStats =
        PeriodStats(
            unitKey = unit.key,
            fromDate = fromDate,
            toDate = today.toString(),
            buckets = labels.map { PeriodBucket(label = it, count = 0) },
        )

    private fun dayLabels(): List<String> = (1..31).map { it.toString() }

    private fun tx(
        amount: Double = 38.0,
        type: Int = 0,
        category: String = "餐饮",
        dateTime: String = "2026-10-18 18:32:21",
    ): Transaction = Transaction(type = type, categoryName = category, amount = amount, date = "2026-10-18", dateTime = dateTime)

    @Test
    fun `今日本周本月按单日取区间`() {
        val day = stats(FinancePeriod.DAY, today.toString(), (0 until 24).map { it.toString() })
        assertEquals("2026-10-18" to "2026-10-18", s07BucketDateRange(FinancePeriod.DAY, 12, day, "2026-10", today))

        // 周桶按周一（2026-10-12）逐日推：下标 3 → 周四
        val week = stats(FinancePeriod.WEEK, "2026-10-12", listOf("一", "二", "三", "四", "五", "六", "日"))
        assertEquals("2026-10-15" to "2026-10-15", s07BucketDateRange(FinancePeriod.WEEK, 3, week, "2026-10", today))

        val month = stats(FinancePeriod.MONTH, "2026-10-01", dayLabels())
        assertEquals("2026-10-18" to "2026-10-18", s07BucketDateRange(FinancePeriod.MONTH, 17, month, "2026-10", today))
    }

    @Test
    fun `本周没有统计时按今天回退到周一`() {
        assertEquals(
            "2026-10-12" to "2026-10-12",
            s07BucketDateRange(FinancePeriod.WEEK, 0, null, "2026-10", today),
        )
        assertEquals(
            "2026-10-18" to "2026-10-18",
            s07BucketDateRange(FinancePeriod.WEEK, 6, null, "2026-10", today),
        )
    }

    @Test
    fun `本年按所选月整月取区间`() {
        val year = stats(FinancePeriod.YEAR, "2026-01-01", (1..12).map { it.toString() })
        assertEquals("2026-07-01" to "2026-07-31", s07BucketDateRange(FinancePeriod.YEAR, 6, year, "2026-10", today))
        // 2 月按真实月末，不写死 30/31
        assertEquals("2026-02-01" to "2026-02-28", s07BucketDateRange(FinancePeriod.YEAR, 1, year, "2026-10", today))
    }

    @Test
    fun `全部按所选年全年取区间`() {
        val all = stats(FinancePeriod.ALL, "2018-03-05", listOf("2018", "2019", "2020"))
        assertEquals("2018-01-01" to "2018-12-31", s07BucketDateRange(FinancePeriod.ALL, 0, all, "2026-10", today))
        assertEquals("2020-01-01" to "2020-12-31", s07BucketDateRange(FinancePeriod.ALL, 2, all, "2026-10", today))
    }

    @Test
    fun `没有选中或越界下标给 null`() {
        val month = stats(FinancePeriod.MONTH, "2026-10-01", dayLabels())
        assertNull("未选中不查库", s07BucketDateRange(FinancePeriod.MONTH, -1, month, "2026-10", today))
        // 2 月没有 31 日：这个桶不存在，不编造一个日期去查库
        val feb = stats(FinancePeriod.MONTH, "2026-02-01", dayLabels())
        assertNull(s07BucketDateRange(FinancePeriod.MONTH, 30, feb, "2026-02", today))
        // 全部档没有年份标签时不猜年份
        assertNull(s07BucketDateRange(FinancePeriod.ALL, 0, stats(FinancePeriod.ALL, "2018-03-05", listOf("")), "2026-10", today))
    }

    @Test
    fun `明细行按时间分类金额拼装`() {
        assertEquals("18:32 · 餐饮 · ¥38.00", s07DetailRowText(tx()))
        assertEquals("18:32 · 购物 · ¥1,200.00", s07DetailRowText(tx(amount = 1200.0, category = "购物")))
        // 收入不带负号，只有退款（负数支出）照显示负号
        assertEquals("18:32 · 工资 · ¥3,000.00", s07DetailRowText(tx(amount = 3000.0, type = 1, category = "工资")))
        assertEquals("18:32 · 餐饮 · -¥30.00", s07DetailRowText(tx(amount = -30.0)))
    }

    @Test
    fun `分类与时刻缺失时不留空列`() {
        assertEquals("18:32 · 未分类 · ¥38.00", s07DetailRowText(tx(category = "")))
        assertEquals("餐饮 · ¥38.00", s07DetailRowText(tx(dateTime = "")))
        assertEquals("", s07DetailTimeText("2026-10-18"))
        assertEquals("", s07DetailTimeText(""))
    }

    @Test
    fun `读取中不占块失败才占一行`() {
        assertFalse("读取中没有行也不失败 → 不组合", S07BucketDetail(FinancePeriod.DAY).visible)
        assertTrue("有行就展开", S07BucketDetail(FinancePeriod.DAY, listOf(tx())).visible)
        assertTrue("失败也给一行", S07BucketDetail(FinancePeriod.DAY, failed = true).visible)
        assertEquals(5, S07_DETAIL_LIMIT)
        assertEquals("明细读取失败", S07_DETAIL_FAILED_TEXT)
    }
}
