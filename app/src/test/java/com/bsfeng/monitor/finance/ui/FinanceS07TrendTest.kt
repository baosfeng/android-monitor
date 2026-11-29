package com.bsfeng.monitor.finance.ui

// s07 第四轮「Top5 点分类 → 内联趋势小图」的纯派生回归：
// 逐月补 12 点、逐年取年份标签、峰值口径、读屏 / 空态 / 加载 / 失败文案。全是纯函数，JVM 直跑。

import com.bsfeng.monitor.finance.FinancePeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinanceS07TrendTest {

    @Test
    fun `逐月金额补齐到十二个点`() {
        val points = s07TrendPointsOfMonthly(mapOf("购物" to listOf(120.0, 0.0, 86.5)), "购物")
        assertEquals(12, points.size)
        // 横轴固定 1..12：数据层给多短都补齐，轴不随区间长度变
        assertEquals((1..12).map { it.toString() }, points.map { it.label })
        assertEquals(120.0, points[0].value, 0.001)
        assertEquals(0.0, points[1].value, 0.001)
        assertEquals(86.5, points[2].value, 0.001)
        assertEquals(0.0, points[11].value, 0.001)
    }

    @Test
    fun `逐月缺分类给全零而不是空列表`() {
        val points = s07TrendPointsOfMonthly(emptyMap(), "餐饮")
        assertEquals(12, points.size)
        assertTrue(points.all { it.value == 0.0 })
        assertNull("全零没有峰值可标", s07TrendPeak(points))
    }

    @Test
    fun `逐年以年份作横轴标签`() {
        val yearly = mapOf("购物" to listOf(2018 to 0.0, 2024 to 1200.0, 2025 to 300.0))
        val points = s07TrendPointsOfYearly(yearly, "购物")
        assertEquals(listOf("2018", "2024", "2025"), points.map { it.label })
        assertEquals(1200.0, points[1].value, 0.001)
        assertTrue(s07TrendPointsOfYearly(emptyMap(), "购物").isEmpty())
    }

    @Test
    fun `峰值取第一个最大值`() {
        val points = listOf(S07TrendPoint("1", 10.0), S07TrendPoint("3", 120.0), S07TrendPoint("5", 120.0))
        assertEquals("3", s07TrendPeak(points)?.label)
    }

    @Test
    fun `峰值文案按档带月或年`() {
        val monthly = s07TrendPointsOfMonthly(mapOf("购物" to listOf(0.0, 0.0, 1860.0)), "购物")
        assertEquals("峰值 3 月 ¥1,860", s07TrendPeakText(FinancePeriod.YEAR, monthly))
        val yearly = s07TrendPointsOfYearly(mapOf("购物" to listOf(2024 to 12345.0, 2025 to 300.0)), "购物")
        assertEquals("峰值 2024 年 ¥12,345", s07TrendPeakText(FinancePeriod.ALL, yearly))
        assertNull(s07TrendPeakText(FinancePeriod.YEAR, listOf(S07TrendPoint("1", 0.0))))
    }

    @Test
    fun `标题与读屏文案只讲本档口径`() {
        val monthly = s07TrendPointsOfMonthly(mapOf("购物" to listOf(0.0, 0.0, 1860.0)), "购物")
        assertEquals("购物 · 本年逐月支出", s07TrendTitle(FinancePeriod.YEAR, "购物"))
        assertEquals("购物 · 历年逐年支出", s07TrendTitle(FinancePeriod.ALL, "购物"))
        assertEquals("购物本年逐月支出，峰值 3 月 ¥1,860", s07TrendA11y(FinancePeriod.YEAR, "购物", monthly))
        // 全零时读屏说「暂无支出」，不念一个不存在的峰值
        assertEquals(
            "购物本年逐月支出，暂无支出",
            s07TrendA11y(FinancePeriod.YEAR, "购物", s07TrendPointsOfMonthly(emptyMap(), "购物")),
        )
    }

    @Test
    fun `空态文案按档区分`() {
        assertEquals("该分类本年还没有支出", s07TrendEmptyText(FinancePeriod.YEAR))
        assertEquals("该分类还没有逐年支出", s07TrendEmptyText(FinancePeriod.ALL))
    }

    @Test
    fun `趋势只在本年与全部两档展开`() {
        assertTrue(s07TrendSupported(FinancePeriod.YEAR))
        assertTrue(s07TrendSupported(FinancePeriod.ALL))
        assertFalse(s07TrendSupported(FinancePeriod.DAY))
        assertFalse(s07TrendSupported(FinancePeriod.WEEK))
        assertFalse(s07TrendSupported(FinancePeriod.MONTH))
    }

    @Test
    fun `加载与失败文案与验收口径逐字一致`() {
        assertEquals("读取中", S07_TREND_LOADING)
        assertEquals("趋势读取失败", S07_TREND_ERROR)
    }
}
