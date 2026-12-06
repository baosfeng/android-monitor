package com.bsfeng.monitor.device

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 时长切片（小时 / 时段 / 自然日）。
 *
 * 反向验证（改坏实现时应看到的红）：
 * - 小时归属改成整段摊到两个小时 → 跨小时的「同一小时相加」那条会小于期望值；
 * - 时段边界写成「上午 6–12 含 12 点」→ 下午合计会少一小时；
 * - dailyTotals 用「最近 N×24 小时」代替日历回推 → 23:59 / 00:01 的边界那条会串天；
 * - dailyTotals 不补零直接只返回有数据的天 → 缺失天那条的 size 会小于 days；
 * - peakIndex 改成「最后一个最大值」→ 并列那条会取到后面的下标。
 */
class UsageAggregationTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun `空输入按二十四格补零`() {
        val buckets = UsageAggregation.hourlyBuckets(emptyList(), zone)

        assertEquals(UsageAggregation.HOURS_PER_DAY, buckets.size)
        assertTrue(buckets.all { it == 0L })
    }

    @Test
    fun `同一小时的记录相加到同一格`() {
        val records = listOf(
            usage(at(2026, 12, 6, 9, 5), 10 * MINUTE),
            usage(at(2026, 12, 6, 9, 50), 5 * MINUTE),
            usage(at(2026, 12, 6, 21, 0), 3 * MINUTE),
        )

        val buckets = UsageAggregation.hourlyBuckets(records, zone)

        assertEquals(15 * MINUTE, buckets[9])
        assertEquals(3 * MINUTE, buckets[21])
        assertEquals(0L, buckets[10])
    }

    @Test
    fun `非使用类型与零时长记录不计入小时桶`() {
        val records = listOf(
            usage(at(2026, 12, 6, 9, 0), 10 * MINUTE),
            Record(
                id = "screen",
                type = RecordType.SCREEN,
                action = "UNLOCKED",
                timestamp = at(2026, 12, 6, 9, 0),
                duration = 99 * MINUTE,
                label = "亮屏",
            ),
            usage(at(2026, 12, 6, 9, 0), 0L),
        )

        val buckets = UsageAggregation.hourlyBuckets(records, zone)

        assertEquals(10 * MINUTE, buckets[9])
        assertEquals(0L, buckets.sumOf { it } - 10 * MINUTE)
    }

    @Test
    fun `时段按上午六到十一 下午十二到十七 晚上十八到二十三分段`() {
        val hourly = LongArray(UsageAggregation.HOURS_PER_DAY) { 1_000L }.toList()

        val parts = UsageAggregation.partTotals(hourly)

        // 6 格 / 6 格 / 6 格，凌晨 0–5 的 6 格只进合计
        assertEquals(6_000L, parts.morningMs)
        assertEquals(6_000L, parts.afternoonMs)
        assertEquals(6_000L, parts.eveningMs)
        assertEquals(24_000L, hourly.sum())
    }

    @Test
    fun `时段边界按六点 十二点 十八点切换`() {
        val hourly = LongArray(UsageAggregation.HOURS_PER_DAY)
        hourly[5] = 100L
        hourly[6] = 200L
        hourly[11] = 300L
        hourly[12] = 400L
        hourly[17] = 500L
        hourly[18] = 600L
        hourly[23] = 700L

        val parts = UsageAggregation.partTotals(hourly.toList())

        assertEquals(500L, parts.morningMs)
        assertEquals(900L, parts.afternoonMs)
        assertEquals(1_300L, parts.eveningMs)
    }

    @Test
    fun `dailyTotals 按自然日归属且缺失天补零`() {
        val now = at(2026, 12, 6, 23, 0)
        val records = listOf(
            usage(at(2026, 11, 30, 12, 0), 60 * MINUTE),
            usage(at(2026, 12, 6, 23, 30), 30 * MINUTE),
            // 窗口外的一天：不占位、也不影响补零结果
            usage(at(2026, 11, 29, 12, 0), 90 * MINUTE),
        )

        val days = UsageAggregation.dailyTotals(records, 7, now, zone)

        assertEquals(7, days.size)
        assertEquals(60 * MINUTE, days.first().durationMs)
        assertEquals(30 * MINUTE, days.last().durationMs)
        assertEquals(0L, days[3].durationMs)
        assertEquals(at(2026, 11, 30, 0, 0), days.first().startMs)
        assertEquals(at(2026, 12, 6, 0, 0), days.last().startMs)
    }

    @Test
    fun `dailyTotals 把跨零点的两条记录分到两天`() {
        val now = at(2026, 12, 2, 12, 0)
        val records = listOf(
            usage(at(2026, 12, 1, 23, 59), 10 * MINUTE),
            usage(at(2026, 12, 2, 0, 1), 20 * MINUTE),
        )

        val days = UsageAggregation.dailyTotals(records, 2, now, zone)

        assertEquals(10 * MINUTE, days[0].durationMs)
        assertEquals(20 * MINUTE, days[1].durationMs)
    }

    @Test
    fun `dailyTotals 三十日的起点是今天往前二十九天`() {
        val now = at(2026, 12, 6, 23, 0)

        val days = UsageAggregation.dailyTotals(emptyList(), 30, now, zone)

        assertEquals(30, days.size)
        assertEquals(at(2026, 11, 7, 0, 0), days.first().startMs)
        assertEquals(at(2026, 12, 6, 0, 0), days.last().startMs)
    }

    @Test
    fun `dailyTotals 天数非正返回空`() {
        assertTrue(UsageAggregation.dailyTotals(emptyList(), 0, at(2026, 12, 6, 12, 0), zone).isEmpty())
        assertTrue(UsageAggregation.dailyTotals(emptyList(), -1, at(2026, 12, 6, 12, 0), zone).isEmpty())
    }

    @Test
    fun `peakIndex 取最大值 并列取最早`() {
        assertEquals(2, UsageAggregation.peakIndex(listOf(1L, 3L, 5L, 5L, 2L)))
        assertEquals(0, UsageAggregation.peakIndex(listOf(9L, 1L)))
    }

    @Test
    fun `peakIndex 全零或空返回 null`() {
        assertNull(UsageAggregation.peakIndex(emptyList()))
        assertNull(UsageAggregation.peakIndex(listOf(0L, 0L)))
    }

    private fun usage(ts: Long, durationMs: Long): Record = Record(
        id = "usage-$ts-$durationMs",
        type = RecordType.APP_USAGE,
        action = "USAGE",
        timestamp = ts,
        duration = durationMs,
        label = "应用",
        detail = mapOf("package_name" to "com.demo.app"),
    )

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private companion object {
        const val MINUTE = 60_000L
    }
}
