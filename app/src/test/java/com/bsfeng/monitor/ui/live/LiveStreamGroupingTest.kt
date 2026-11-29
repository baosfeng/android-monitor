package com.bsfeng.monitor.ui.live

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 事件流分组粒度切换：今日按小时、近 7 / 30 天按日。
 *
 * 关键判据不是「能分组」，而是**分页语义没被破坏**：输入多少行、输出还是多少行，
 * 只是组头换了粒度、组按时间倒序。
 */
class LiveStreamGroupingTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private val now: Long = LocalDate.of(2026, 3, 2).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun record(month: Int, day: Int, hour: Int, minute: Int = 0): Record {
        val ts = LocalDate.of(2026, month, day).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        return Record(
            id = "r-$month-$day-$hour-$minute",
            type = RecordType.SCREEN,
            action = "UNLOCKED",
            timestamp = ts,
            label = "测试",
        )
    }

    @Test
    fun 今日档按小时分组且组与组内都倒序() {
        val events = listOf(record(3, 2, 9, 5), record(3, 2, 11, 30), record(3, 2, 11, 10))

        val groups = groupStreamDesc(events, OverviewPeriod.TODAY, now, zone)

        assertEquals(listOf("11:00", "09:00"), groups.map { it.label })
        // 组内同样倒序：11:30 在 11:10 之前
        assertEquals(listOf(30, 10), groups.first().events.map { java.time.Instant.ofEpochMilli(it.timestamp).atZone(zone).minute })
    }

    @Test
    fun 近七天档按日分组且同一天合并成一组() {
        val events = listOf(
            record(3, 2, 9),
            record(3, 2, 11),
            record(3, 1, 20),
            record(2, 25, 8),
        )

        val groups = groupStreamDesc(events, OverviewPeriod.WEEK, now, zone)

        assertEquals(3, groups.size)
        assertEquals(2, groups.first().events.size)
        // 组头带日期与星期，日期最近的在最前
        assertTrue(groups.first().label.startsWith("03-02"))
        assertTrue(groups.last().label.startsWith("02-25"))
    }

    @Test
    fun 分页不受分组影响行数既不增也不减() {
        val events = (1..37).map { index -> record(3, 1 + index % 2, index % 24, index % 60) }

        val hourly = groupStreamDesc(events, OverviewPeriod.TODAY, now, zone)
        val daily = groupStreamDesc(events, OverviewPeriod.MONTH, now, zone)

        assertEquals(events.size, hourly.sumOf { it.events.size })
        assertEquals(events.size, daily.sumOf { it.events.size })
        // 同一批行，只是组数不同（按日必然不多于按小时）
        assertTrue(daily.size <= hourly.size)
    }

    @Test
    fun 日桶号以入选档位的首日为第零天() {
        val windowStart = LocalDate.of(2026, 2, 1).atStartOfDay(zone).toInstant().toEpochMilli()

        assertEquals(0, dayBucketOf(windowStart, windowStart, zone))
        assertEquals(26, dayBucketOf(record(2, 27, 9).timestamp, windowStart, zone))
        assertEquals(-1, dayBucketOf(windowStart - 1, windowStart, zone))
    }

    @Test
    fun 空列表分组为空不抛异常() {
        assertEquals(emptyList<HourGroup>(), groupStreamDesc(emptyList(), OverviewPeriod.WEEK, now, zone))
    }
}
