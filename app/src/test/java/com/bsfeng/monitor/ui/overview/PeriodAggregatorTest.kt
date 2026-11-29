package com.bsfeng.monitor.ui.overview

import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.ui.overview.period.BucketGranularity
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodAggregator
import com.bsfeng.monitor.ui.overview.period.PeriodAggregator.EventPoint
import com.bsfeng.monitor.ui.overview.period.coarsen
import com.bsfeng.monitor.ui.overview.period.windowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 三档聚合的纯函数口径（今日 24 小时 / 近 7 天 7 天 / 近 30 天 30 天）。
 *
 * 时区固定 Asia/Shanghai：跨月、跨日断言都在这个时区下写死，避免机器时区不同时用例自己漂。
 */
class PeriodAggregatorTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 2026-03-02 12:00（本地）：近 30 天窗口正好跨 2 月（2 月 1 日 → 3 月 2 日）。 */
    private val now: Long = LocalDate.of(2026, 3, 2).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun at(month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDate.of(2026, month, day).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun point(
        timestamp: Long,
        category: RecordType? = RecordType.SCREEN,
        durationMs: Long = 0L,
        isSkip: Boolean = false,
        isUsage: Boolean = false,
    ) = EventPoint(timestamp, category, durationMs, isSkip, isUsage)

    // ── 空桶 ──────────────────────────────────────────────────────────────

    @Test
    fun 空数据也铺满零桶不让横轴塌陷() {
        val stats = PeriodAggregator.statsSet(now, emptyList<EventPoint<RecordType>>(), zone = zone)

        assertEquals(24, stats.today.events.buckets.size)
        assertEquals(7, stats.week.events.buckets.size)
        assertEquals(30, stats.month.events.buckets.size)
        assertEquals("00", stats.today.events.buckets.first().label)
        assertEquals("23", stats.today.events.buckets.last().label)
        assertEquals(30, stats.month.events.buckets.map { it.label }.distinct().size)
        // 全 0 时没有峰值、没有覆盖天数，但不编一个出来
        assertNull(stats.month.events.peak)
        assertEquals(0, stats.month.events.coveredDays)
        assertEquals(0.0, stats.month.events.total, 0.0001)
    }

    // ── 跨月（30 天档） ────────────────────────────────────────────────────

    @Test
    fun 近三十天档跨月时首桶是二月一号且二十七号落在第二十六桶() {
        val stats = PeriodAggregator.stats(OverviewPeriod.MONTH, now, listOf(point(at(2, 27, 9))), zone = zone)

        assertEquals(30, stats.events.buckets.size)
        // 3 月 2 日往前 29 天 = 2 月 1 日（2026 非闰年，2 月 28 天）
        assertEquals("02-01", stats.events.buckets.first().label)
        assertEquals("03-02", stats.events.buckets.last().label)
        assertEquals(1f, stats.events.buckets[26].value)
        assertEquals(1, stats.events.coveredDays)
        assertEquals(26, stats.events.peak?.index)
    }

    @Test
    fun 三十天窗口外的点被丢弃而不是落进首桶() {
        val stats = PeriodAggregator.stats(
            OverviewPeriod.MONTH,
            now,
            // 1 月 31 日早于窗口首桶（2 月 1 日 00:00）；3 月 2 日 13:00 晚于 now
            listOf(point(at(1, 31, 23)), point(at(3, 2, 13)), point(at(3, 2, 11))),
            zone = zone,
        )

        // 两条在窗口外（1/31 太早、3/2 13:00 晚于 now），只有 11:00 那条进来
        assertEquals(1.0, stats.events.total, 0.0001)
        assertEquals(0f, stats.events.buckets.first().value)
        assertEquals(1f, stats.events.buckets[29].value)
    }

    // ── 今日 24 小时桶 ─────────────────────────────────────────────────────

    @Test
    fun 今日档按小时分桶且跳过次数单独成序列() {
        val stats = PeriodAggregator.stats(
            OverviewPeriod.TODAY,
            now,
            listOf(
                point(at(3, 2, 9, 10), isSkip = true),
                point(at(3, 2, 9, 50), isSkip = true),
                point(at(3, 2, 11, 5)),
                point(at(3, 1, 23, 59)), // 昨天：不属于今日档
            ),
            zone = zone,
        )

        assertEquals(BucketGranularity.HOUR, stats.events.granularity)
        assertEquals(2f, stats.events.buckets[9].value)
        assertEquals(1f, stats.events.buckets[11].value)
        assertEquals(2f, stats.skips.buckets[9].value)
        assertEquals(0f, stats.skips.buckets[11].value)
        assertEquals(3.0, stats.events.total, 0.0001)
        // 小时桶的「覆盖天数」整天算 1 天，不降格成「覆盖小时数」
        assertEquals(1, stats.events.coveredDays)
    }

    // ── 活跃分钟 ───────────────────────────────────────────────────────────

    @Test
    fun 活跃分钟逐条截断所以两条三十秒合计不算一分钟() {
        val stats = PeriodAggregator.stats(
            OverviewPeriod.WEEK,
            now,
            listOf(
                point(at(3, 2, 9), isUsage = true, durationMs = 30_000L),
                point(at(3, 2, 10), isUsage = true, durationMs = 30_000L),
                point(at(3, 2, 11), isUsage = true, durationMs = 150_000L),
            ),
            zone = zone,
        )

        // 0 + 0 + 2 = 2 分钟（最后一条 150s 截断成 2 分钟）
        assertEquals(2f, stats.activeMinutes.buckets.last().value)
        assertEquals(2.0, stats.activeMinutes.total, 0.0001)
    }

    // ── 构成 ───────────────────────────────────────────────────────────────

    @Test
    fun 构成按条数降序并列时按首次出现序() {
        val stats = PeriodAggregator.stats(
            OverviewPeriod.WEEK,
            now,
            listOf(
                point(at(3, 2, 6), category = RecordType.WIFI),
                point(at(3, 2, 7), category = RecordType.SCREEN),
                point(at(3, 2, 8), category = RecordType.SCREEN),
                point(at(3, 2, 9), category = RecordType.SCREEN),
                point(at(3, 2, 10), category = RecordType.WIFI),
                point(at(3, 2, 11), category = RecordType.AUDIO),
            ),
            zone = zone,
        )

        assertEquals(
            listOf(RecordType.SCREEN, RecordType.WIFI, RecordType.AUDIO),
            stats.composition.map { it.category },
        )
        assertEquals(listOf(3, 2, 1), stats.composition.map { it.count })
    }

    @Test
    fun 分类为空的记录仍计入总量但不进构成() {
        val stats = PeriodAggregator.stats(
            OverviewPeriod.WEEK,
            now,
            listOf(
                EventPoint(at(3, 2, 9), null as RecordType?, isSkip = true),
                EventPoint(at(3, 2, 10), RecordType.SCREEN, isSkip = true),
            ),
            zone = zone,
        )

        assertEquals(2.0, stats.events.total, 0.0001)
        assertEquals(2.0, stats.skips.total, 0.0001)
        assertEquals(1, stats.composition.size)
    }

    // ── 抽稀 ───────────────────────────────────────────────────────────────

    @Test
    fun 近三十天可按五天抽稀成六段且合计不变() {
        val points = (1..30).map { day ->
            LocalDate.of(2026, 2, 1).plusDays((day - 1).toLong())
                .atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
                .let { point(it) }
        }
        val stats = PeriodAggregator.stats(OverviewPeriod.MONTH, now, points, zone = zone)
        val coarse = coarsen(stats.events, 5)

        assertEquals(6, coarse.buckets.size)
        assertEquals(stats.events.total, coarse.total, 0.0001)
        assertEquals("02-01~02-05", coarse.buckets.first().label)
    }

    // ── 窗口 ───────────────────────────────────────────────────────────────

    @Test
    fun 近七天窗口首桶是六天前的本地零点() {
        val window = windowOf(OverviewPeriod.WEEK, now, zone)

        assertEquals(7, window.size)
        // 3/2 往前 6 天 = 2/24
        assertEquals(LocalDate.of(2026, 2, 24).atStartOfDay(zone).toInstant().toEpochMilli(), window.startAt(0))
        assertEquals(now, window.end)
        assertEquals(6, window.indexOf(at(3, 2, 0, 1)))
        assertEquals(-1, window.indexOf(at(2, 23, 23, 59)))
        assertTrue(window.labelAt(0).startsWith("02-"))
    }
}
