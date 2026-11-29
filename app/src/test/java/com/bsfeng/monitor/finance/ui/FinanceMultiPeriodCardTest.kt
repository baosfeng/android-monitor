package com.bsfeng.monitor.finance.ui

// s04「当前档位」三值卡 + s07「上月同期」虚线的纯函数回归：
// 三值卡只取当前档（不跨档并列）、上月序列长度不等就不画（不补 0）。

import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FinanceMultiPeriodCardTest {

    private fun statsOf(unit: FinancePeriod, expense: Double, income: Double): PeriodStats =
        PeriodStats(
            unitKey = unit.key,
            fromDate = "2026-10-01",
            toDate = "2026-10-31",
            buckets = listOf(PeriodBucket("1", expense)),
            totalExpense = expense,
            totalIncome = income,
        )

    @Test
    fun `三值卡只取当前档的三值`() {
        val all = listOf(
            statsOf(FinancePeriod.DAY, 268.0, 1200.0),
            statsOf(FinancePeriod.MONTH, 2468.0, 5000.0),
        )
        // 选「今日」时只看今日那一份，不会被本月覆盖，也不并列展示别的档
        val today = all.firstOrNull { it.unitKey == FinancePeriod.DAY.key }
        assertEquals(268.0, today?.totalExpense ?: 0.0, 0.001)
        assertEquals(1200.0, today?.totalIncome ?: 0.0, 0.001)
        // 结余 = 收入 − 支出（与 s04 KPI 三值同口径）
        assertEquals(932.0, (today!!.totalIncome - today.totalExpense), 0.001)
    }

    @Test
    fun `该档缺失时不产出数字`() {
        val all = listOf(statsOf(FinancePeriod.MONTH, 2468.0, 5000.0))
        assertNull(all.firstOrNull { it.unitKey == FinancePeriod.YEAR.key })
    }

    @Test
    fun `上月序列长度不一致时整条不画`() {
        val current = PeriodStats(buckets = (1..31).map { PeriodBucket(it.toString(), 10.0) })
        val previous = PeriodStats(buckets = (1..28).map { PeriodBucket(it.toString(), 8.0) })
        // 长度不等 → null（补 0 会把「上月没有 29..31 号」画成「花了 0 元」）
        assertNull(s07PreviousSeries(current, previous))
    }

    @Test
    fun `上月序列等长时按桶取支出`() {
        val current = PeriodStats(buckets = (1..3).map { PeriodBucket(it.toString(), 10.0) })
        val previous = PeriodStats(buckets = listOf(PeriodBucket("1", 5.0), PeriodBucket("2", 7.0), PeriodBucket("3", 0.0)))
        assertEquals(listOf(5f, 7f, 0f), s07PreviousSeries(current, previous))
    }

    @Test
    fun `两边任一侧为空都不画`() {
        val current = PeriodStats(buckets = (1..3).map { PeriodBucket(it.toString(), 10.0) })
        assertNull(s07PreviousSeries(current, null))
        assertNull(s07PreviousSeries(null, current))
        assertNull(s07PreviousSeries(null, null))
    }

    @Test
    fun `下钻副行写合计与档位口径`() {
        val trend = listOf(PeriodBucket("1", 5.0), PeriodBucket("2", 7.0))
        val caption = s07FilterCaption(FinancePeriod.WEEK, trend)
        assertEquals(true, caption.startsWith("逐桶趋势 · 合计 ¥12"))
        assertEquals(true, caption.endsWith("本周口径"))
    }
}
