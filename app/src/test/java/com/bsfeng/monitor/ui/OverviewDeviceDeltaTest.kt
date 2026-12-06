package com.bsfeng.monitor.ui

// 概览设备卡「较昨日」文案的边界（deltaLabel）：分钟级不显示秒、跨小时折成「N 时 M 分」、
// 持平时不写 +0 分。渲染本身不做单测（展示层靠真机截图验收）。

import org.junit.Assert.assertEquals
import org.junit.Test

class OverviewDeviceDeltaTest {

    @Test
    fun sameAsYesterdaySaysPing() {
        assertEquals("较昨日持平", deltaLabel(DeviceCardState(todayScreenMs = 3_600_000L, yesterdayScreenMs = 3_600_000L)))
    }

    @Test
    fun underAnHourStaysInMinutes() {
        assertEquals("较昨日 +18 分", deltaLabel(DeviceCardState(todayScreenMs = 4_680_000L, yesterdayScreenMs = 3_600_000L)))
    }

    @Test
    fun overAnHourFoldsToHoursAndMinutes() {
        assertEquals("较昨日 −1 时 15 分", deltaLabel(DeviceCardState(todayScreenMs = 3_600_000L, yesterdayScreenMs = 8_100_000L)))
    }

    @Test
    fun exactHourHasZeroMinutesLeft() {
        assertEquals("较昨日 +2 时 0 分", deltaLabel(DeviceCardState(todayScreenMs = 10_800_000L, yesterdayScreenMs = 3_600_000L)))
    }
}
