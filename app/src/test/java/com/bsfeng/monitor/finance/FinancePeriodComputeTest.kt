package com.bsfeng.monitor.finance

import com.bsfeng.monitor.finance.model.PeriodBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * s07 第二批新增的三块纯 JVM 计算（[FinancePreviousPeriod] / [FinanceCategoryTrend] / [FinanceTrendGrid]）。
 *
 * 为什么单独成文件：这三块只有「口径」没有 IO，边界（31 日 vs 2 月、跨月 / 跨年、脏日期、上限钳位）
 * 用真库测既慢又难定位；Robolectric 的覆盖不计入 JaCoCo，只有纯 JVM 用例能把这几处锁进报告。
 */
class FinancePeriodComputeTest {

    // ---------------- FinancePreviousPeriod ----------------

    @Test
    fun `上月同期：浏览本月取今天日号，上月天数不足时截到上月末`() {
        // 3 月 31 日浏览 3 月 → 同期 31 天，但 2 月只有 28 天
        val range = FinancePreviousPeriod.rangeOf("2026-03", LocalDate.of(2026, 3, 31))
        assertEquals("2026-02-01" to "2026-02-28", range)
        assertEquals(31, FinancePreviousPeriod.elapsedDays("2026-03", LocalDate.of(2026, 3, 31)))
    }

    @Test
    fun `上月同期：浏览已过去的月份按整月天数，不受今天几号影响`() {
        val today = LocalDate.of(2026, 11, 5)
        assertEquals(30, FinancePreviousPeriod.elapsedDays("2026-09", today))
        assertEquals("2026-08-01" to "2026-08-30", FinancePreviousPeriod.rangeOf("2026-09", today))
    }

    @Test
    fun `上月同期：1 月往上跨年、未来月与脏月份没有可比区间`() {
        val today = LocalDate.of(2026, 1, 15)
        assertEquals("2025-12-01" to "2025-12-15", FinancePreviousPeriod.rangeOf("2026-01", today))
        assertNull(FinancePreviousPeriod.rangeOf("2026-03", today))
        assertNull(FinancePreviousPeriod.rangeOf("2026-13", today))
        assertEquals(0, FinancePreviousPeriod.elapsedDays("2026-13", today))
    }

    @Test
    fun `上月同期：桶数跟浏览月天数走，缺的日号补 0 桶且标签是日号`() {
        assertEquals(31, FinancePreviousPeriod.bucketDays("2026-03"))
        assertEquals(0, FinancePreviousPeriod.bucketDays("脏月份"))

        val rows = mapOf(
            "2026-02-01" to PeriodBucket(label = "1", expense = 10.0),
            "不是日期" to PeriodBucket(label = "x", expense = 99.0),
        )
        val byDay = FinancePreviousPeriod.byDay(rows)
        assertEquals(setOf(1), byDay.keys)

        val filled = FinancePreviousPeriod.fill(31, byDay)
        assertEquals(31, filled.size)
        assertEquals(10.0, filled[0].expense, 0.0)
        assertEquals("2", filled[1].label)
        assertEquals(0.0, filled[1].expense, 0.0)
        // 上月只有 28 天：29..31 是补出来的 0 桶，不是截断
        assertEquals("31", filled[30].label)
        assertEquals(0.0, filled[30].expense, 0.0)
    }

    // ---------------- FinanceCategoryTrend ----------------

    @Test
    fun `分类趋势：明细上限钳到 1 到 200，0 与负数不退化成不限条数`() {
        assertEquals(1, FinanceCategoryTrend.clampLimit(0))
        assertEquals(1, FinanceCategoryTrend.clampLimit(-5))
        assertEquals(50, FinanceCategoryTrend.clampLimit(50))
        assertEquals(FinanceCategoryTrend.MAX_RANGE_TRANSACTIONS, FinanceCategoryTrend.clampLimit(9999))
    }

    @Test
    fun `分类趋势：月份网格含两端、跨年连续，脏日期与反区间给空`() {
        assertEquals(listOf("2025-11", "2025-12", "2026-01"), FinanceCategoryTrend.monthsOf("2025-11-20", "2026-01-03"))
        assertEquals(listOf("2026-02"), FinanceCategoryTrend.monthsOf("2026-02-01", "2026-02-28"))
        assertTrue(FinanceCategoryTrend.monthsOf("2026-03-01", "2026-02-01").isEmpty())
        assertTrue(FinanceCategoryTrend.monthsOf("2026-13-01", "2026-02-01").isEmpty())
    }

    @Test
    fun `分类趋势：请求二级名归到一级、去重保序，逐月缺项补 0`() {
        val tree = treeOf("餐饮" to "早餐", "交通" to "地铁")
        val tops = FinanceCategoryTrend.topLevelKeys(listOf("早餐", " 餐饮 ", "早餐", "", "地铁"), tree)
        assertEquals(listOf("餐饮", "交通"), tops)

        val monthly = FinanceCategoryTrend.monthlyTotals(
            months = listOf("2026-01", "2026-02"),
            categories = listOf("早餐", "交通"),
            tree = tree,
            sums = mapOf(
                "2026-01" to mapOf("早餐" to 12.0, "午餐" to 8.0),
                "2026-09" to mapOf("地铁" to 5.0),
            ),
        )
        // 「午餐」不在树里：按原名自成一级，不会漏进餐饮
        assertEquals(listOf(12.0, 0.0), monthly["餐饮"])
        assertEquals(listOf(0.0, 0.0), monthly["交通"])
        // 没有月份：每个分类给空序列（不编出 0 点）；没有分类：整体给空
        assertTrue(FinanceCategoryTrend.monthlyTotals(emptyList(), listOf("餐饮"), tree, emptyMap())["餐饮"].orEmpty().isEmpty())
        assertTrue(FinanceCategoryTrend.monthlyTotals(listOf("2026-01"), emptyList(), tree, emptyMap()).isEmpty())
    }

    @Test
    fun `分类趋势：逐年轴取数据里出现过的年份升序，缺年补 0，空库给空列表`() {
        val tree = treeOf("餐饮" to "早餐")
        val yearly = FinanceCategoryTrend.yearlyTotals(
            categories = listOf("早餐"),
            tree = tree,
            sums = mapOf(2026 to mapOf("早餐" to 3.0), 2024 to mapOf("早餐" to 7.0)),
        )
        assertEquals(listOf(2024 to 7.0, 2026 to 3.0), yearly["餐饮"])
        // 空库：年份轴为空，每个分类得到空列表（界面上不画点，而不是画一根 0）
        assertTrue(FinanceCategoryTrend.yearlyTotals(listOf("早餐"), tree, emptyMap())["餐饮"].orEmpty().isEmpty())
        assertTrue(FinanceCategoryTrend.yearlyTotals(emptyList(), tree, emptyMap()).isEmpty())
    }

    // ---------------- FinanceTrendGrid ----------------

    @Test
    fun `趋势网格：五档到粒度一一对应，反查未知粒度返回 null`() {
        assertEquals(TrendGranularity.HOUR, TrendGranularity.ofPeriod(FinancePeriod.DAY))
        assertEquals(TrendGranularity.DAY, TrendGranularity.ofPeriod(FinancePeriod.WEEK))
        assertEquals(TrendGranularity.DAY, TrendGranularity.ofPeriod(FinancePeriod.MONTH))
        assertEquals(TrendGranularity.MONTH, TrendGranularity.ofPeriod(FinancePeriod.YEAR))
        assertEquals(TrendGranularity.YEAR, TrendGranularity.ofPeriod(FinancePeriod.ALL))
        assertEquals(TrendGranularity.DAY, TrendGranularity.ofKey("day"))
        assertNull(TrendGranularity.ofKey("week2"))
    }

    @Test
    fun `趋势网格：小时固定 24 格、同月写日号、跨月写 MM-dd`() {
        val hours = FinanceTrendGrid.of(TrendGranularity.HOUR, "2026-03-01", "2026-03-01")
        assertEquals(24, hours.size)
        assertEquals("00" to "00", hours.first().key to hours.first().label)
        assertEquals("23", hours.last().label)

        val sameMonth = FinanceTrendGrid.of(TrendGranularity.DAY, "2026-03-01", "2026-03-03")
        assertEquals(listOf("1", "2", "3"), sameMonth.map { it.label })
        assertEquals(listOf("2026-03-01", "2026-03-02", "2026-03-03"), sameMonth.map { it.key })

        val crossMonth = FinanceTrendGrid.of(TrendGranularity.DAY, "2026-01-31", "2026-02-01")
        assertEquals(listOf("01-31", "02-01"), crossMonth.map { it.label })
    }

    @Test
    fun `趋势网格：月与年逐格铺满，脏区间给空`() {
        assertEquals(
            listOf("2025-12", "2026-01"),
            FinanceTrendGrid.of(TrendGranularity.MONTH, "2025-12-20", "2026-01-03").map { it.key },
        )
        assertEquals(
            listOf("2024", "2025", "2026"),
            FinanceTrendGrid.of(TrendGranularity.YEAR, "2024-06-01", "2026-01-01").map { it.label },
        )
        assertTrue(FinanceTrendGrid.of(TrendGranularity.DAY, "2026-03-05", "2026-03-01").isEmpty())
        assertTrue(FinanceTrendGrid.of(TrendGranularity.MONTH, "脏日期", "2026-03-01").isEmpty())
    }

    @Test
    fun `趋势网格：铺满时缺格给 0 桶，标签一律用网格的`() {
        val cells = FinanceTrendGrid.of(TrendGranularity.DAY, "2026-03-01", "2026-03-03")
        val filled = FinanceTrendGrid.fill(
            cells,
            mapOf("2026-03-02" to PeriodBucket(label = "SQL 侧文案", expense = 6.0)),
        )
        assertEquals(3, filled.size)
        assertEquals(0.0, filled[0].expense, 0.0)
        assertEquals(6.0, filled[1].expense, 0.0)
        assertEquals("2", filled[1].label)
    }

    private fun treeOf(vararg pairs: Pair<String, String>): CategoryTree {
        var id = 1L
        val categories = mutableListOf<com.bsfeng.monitor.finance.model.Category>()
        pairs.forEachIndexed { topIndex, (top, child) ->
            val topId = id++
            categories += com.bsfeng.monitor.finance.model.Category(
                id = topId, name = top, type = 0, parentId = -1, sortOrder = topIndex,
            )
            categories += com.bsfeng.monitor.finance.model.Category(
                id = id++, name = child, type = 0, parentId = topId, sortOrder = 0,
            )
        }
        return CategoryTree(categories)
    }
}
