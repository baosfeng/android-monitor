package com.bsfeng.monitor.finance.ui

// s07 图注与图形的一致性回归：筛选态主图是「该分类逐桶折线」，**没有**上月同期虚线，
// 图注就不能再提虚线（真机实测：本月点餐饮后卡底仍写「虚线 = 上月同期」，图上却只有一条线）。

import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class S07FilterNoteTest {

    private fun trend(vararg pairs: Pair<String, Double>): List<PeriodBucket> =
        pairs.map { PeriodBucket(it.first, it.second) }

    @Test
    fun `筛选态图注写合计与峰值`() {
        val note = s07FilterNote(
            FinancePeriod.MONTH,
            "餐饮",
            trend("10" to 100.0, "11" to 268.0, "12" to 30.0),
        )
        assertTrue(note.startsWith("只看 餐饮 · 合计 ¥398"))
        assertTrue("峰值要带日号", note.endsWith("峰值 11 日 ¥268"))
    }

    @Test
    fun `筛选态图注绝不提虚线`() {
        val note = s07FilterNote(FinancePeriod.MONTH, "餐饮", trend("11" to 268.0))
        assertFalse("筛选态图上没有虚线，文案也不能提", note.contains("虚线"))
        assertFalse(note.contains("上月"))
    }

    @Test
    fun `趋势未到或全 0 时只写合计不写峰值`() {
        val empty = s07FilterNote(FinancePeriod.MONTH, "餐饮", null)
        assertTrue(empty.startsWith("只看 餐饮 · 合计 ¥0"))
        assertFalse(empty.contains("峰值"))

        val zero = s07FilterNote(FinancePeriod.MONTH, "餐饮", trend("1" to 0.0, "2" to 0.0))
        assertFalse(zero.contains("峰值"))
    }

    @Test
    fun `各档的峰值单位跟横轴走`() {
        assertTrue(s07FilterNote(FinancePeriod.DAY, "餐饮", trend("12" to 86.0)).endsWith("峰值 12 时 ¥86"))
        assertTrue(s07FilterNote(FinancePeriod.WEEK, "餐饮", trend("六" to 58.0)).endsWith("峰值 六 日 ¥58"))
        assertTrue(s07FilterNote(FinancePeriod.YEAR, "餐饮", trend("10" to 950.0)).endsWith("峰值 10 月 ¥950"))
        assertTrue(s07FilterNote(FinancePeriod.ALL, "餐饮", trend("2025" to 2216.0)).endsWith("峰值 2025 年 ¥2,216"))
    }
}
