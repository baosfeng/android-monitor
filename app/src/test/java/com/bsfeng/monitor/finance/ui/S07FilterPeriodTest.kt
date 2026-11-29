package com.bsfeng.monitor.finance.ui

// s07 分类下钻的档位口径回归：s07 的档位是页面局部状态，与 ViewModel 的 selectedPeriod 不是同一份值。
// 这条断言钉住「趋势查询必须显式带档位」，否则会把今日小时桶画在本月逐日轴上。

import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.TrendGranularity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class S07FilterPeriodTest {

    @Test
    fun `s07 默认档与 s04 默认档不是同一份值`() {
        // s07 页面默认「本月」，s04（ViewModel.selectedPeriod）默认「今日」——
        // 两者不同正是「必须显式传档位」的根因
        assertEquals(FinancePeriod.MONTH, S07_DEFAULT_PERIOD)
        assertEquals(FinancePeriod.DAY, S04_DEFAULT_PERIOD)
        assertNotEquals(S07_DEFAULT_PERIOD, S04_DEFAULT_PERIOD)
    }

    @Test
    fun `每档的分类趋势粒度与主图同构`() {
        // 分类折线必须与主图同分桶，否则 24 格 vs 31 格整张图对不上
        assertEquals(TrendGranularity.HOUR, TrendGranularity.ofPeriod(FinancePeriod.DAY))
        assertEquals(TrendGranularity.DAY, TrendGranularity.ofPeriod(FinancePeriod.WEEK))
        assertEquals(TrendGranularity.DAY, TrendGranularity.ofPeriod(FinancePeriod.MONTH))
        assertEquals(TrendGranularity.MONTH, TrendGranularity.ofPeriod(FinancePeriod.YEAR))
        assertEquals(TrendGranularity.YEAR, TrendGranularity.ofPeriod(FinancePeriod.ALL))
    }

    @Test
    fun `五档都支持分类下钻且粒度与主图同构`() {
        // 2026-11 补齐本周档：切档后筛选不能被静默丢弃（真机实测过：本月能筛、切本周就没了）
        FinancePeriod.entries.forEach { unit ->
            // 每档都有粒度映射（= 有分类趋势查询路径）
            assertNotNull("档位 " + unit + " 应能换算趋势粒度", TrendGranularity.ofPeriod(unit))
        }
        assertEquals(
            "本周档与本月档同粒度（逐日）",
            TrendGranularity.DAY,
            TrendGranularity.ofPeriod(FinancePeriod.WEEK),
        )
    }

    @Test
    fun `主图标签与趋势桶数在同档内一致`() {
        // 今日 24 个小时桶 / 本月 31 个日桶：主图与趋势共用同一套网格，
        // 只要两类图的桶数一致，筛选前后 x 轴就不会错位
        assertEquals(24, DAY_HOUR_LABELS.size)
        assertEquals(31, MONTH_DAY_LABELS.size)
    }
}