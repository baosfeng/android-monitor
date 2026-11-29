package com.bsfeng.monitor.ui

// s01 峰值文案的形态回归（真机验收发现「峰值 01 7 条」读不通）：
// 小时桶必须补成「01:00」，值与标签之间必须有分隔符，三档同一形态。

import com.bsfeng.monitor.ui.overview.period.BucketGranularity
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodAggregator
import com.bsfeng.monitor.ui.overview.period.PeriodSeries
import org.junit.Assert.assertEquals
import org.junit.Test

class S01PeakLabelTest {

    private fun seriesOf(period: OverviewPeriod, values: List<Float>): PeriodSeries =
        PeriodAggregator.fromBuckets<com.bsfeng.monitor.domain.model.RecordType>(
            period = period,
            now = 1_760_000_000_000L,
            events = values,
            activeMinutes = emptyList(),
            skips = emptyList(),
            composition = emptyList(),
        ).events

    @Test
    fun `小时桶峰值标签补成两位冒号零分`() {
        val series = seriesOf(OverviewPeriod.TODAY, List(24) { if (it == 7) 9f else 0f })
        assertEquals(BucketGranularity.HOUR, series.granularity)
        assertEquals("峰值 07:00 · 9 条", peakWithLabelText(series))
    }

    @Test
    fun `日桶峰值标签保持日期形态`() {
        val series = seriesOf(OverviewPeriod.WEEK, List(7) { if (it == 3) 61f else 0f })
        assertEquals(BucketGranularity.DAY, series.granularity)
        // 日桶标签本身带 "-"，不再补 :00，且值前有「 · 」分隔
        assertEquals("峰值 " + series.peak!!.label + " · 61 条", peakWithLabelText(series))
    }

    @Test
    fun `无数据时给说明而不是假峰值`() {
        val series = seriesOf(OverviewPeriod.WEEK, List(7) { 0f })
        assertEquals("本档无数据", peakWithLabelText(series))
    }

    @Test
    fun `主图卡底口径行同样补小时`() {
        val series = seriesOf(OverviewPeriod.TODAY, List(24) { if (it == 9) 54f else 0f })
        assertEquals("峰值 09:00 · 54m", peakMetaOf(series))
    }
}