package com.bsfeng.monitor.ui

import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * s03 三档：跳过次数序列 + 方式构成（规则 / 坐标 / 无障碍）。
 *
 * 判据两条：① 三档都从同一批记录分桶，切档不改变构成；② 无法归类的记录（selector 为空）
 * 仍计入跳过次数，只是不进构成 —— 否则总数与构成之和对不上。
 */
class AdPeriodStatsTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val now: Long = LocalDate.of(2026, 3, 2).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun record(selector: String, day: Int, hour: Int, month: Int = 3): SkipRecord {
        val ts = LocalDate.of(2026, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        return SkipRecord(
            appName = "测试应用",
            packageName = "com.example.test",
            timestampMs = ts,
            selector = selector,
            summary = "开屏广告",
        )
    }

    @Test
    fun 三档各自的跳过次数与方式构成一致() {
        val records = listOf(
            record("#tv_splash_skip", 2, 9),
            record("#tv_splash_skip", 2, 10),
            record("坐标 540,1200", 1, 20),
            record("无障碍 事件流", 1, 21),
            record("#btn", 25, 8, month = 2),
        )

        val stats = AdPeriodStats.of(records, now)

        assertEquals(2.0, stats.today.skips.total, 0.0001)
        // 2/25 那条落在近 7 天窗口（2/24..3/2）里，所以 week 也是 5 条
        assertEquals(5.0, stats.week.skips.total, 0.0001)
        assertEquals(5.0, stats.month.skips.total, 0.0001)
        // 今日档的构成只看今天那两条：都是规则命中
        assertEquals(listOf(SkipMethod.RULE to 2), stats.today.composition.map { it.category to it.count })
        // 近 7 天档：规则 3（含 2/25 那条）/ 坐标 1 / 无障碍 1
        assertEquals(5, stats.week.composition.sumOf { it.count })
        assertEquals(SkipMethod.RULE, stats.week.composition.first().category)
        assertEquals(listOf(3, 1, 1), stats.week.composition.map { it.count })
    }

    @Test
    fun selector为空的记录归入规则命中而不是丢失() {
        // classifySkipMethod 的兜底就是 RULE：无法归类的记录仍要有归属，
        // 否则「跳过总数」与「三档构成之和」对不上（空 selector 直接丢掉就是这种偏差）
        val records = listOf(record("", 2, 9), record("#a", 2, 10))

        val stats = AdPeriodStats.of(records, now)

        assertEquals(2.0, stats.today.skips.total, 0.0001)
        assertEquals(1, stats.today.composition.size)
        assertEquals(SkipMethod.RULE, stats.today.composition.first().category)
        assertEquals(2, stats.today.composition.first().count)
        // 筛选 chip 的伪成员不会出现在构成里
        assertFalse(stats.today.composition.any { it.category == SkipMethod.ALL })
    }

    @Test
    fun 空数据时三档都是零桶且没有构成() {
        val stats = AdPeriodStats.of(emptyList(), now)

        assertEquals(24, stats.today.skips.buckets.size)
        assertEquals(7, stats.week.skips.buckets.size)
        assertEquals(30, stats.month.skips.buckets.size)
        assertEquals(0.0, stats.month.skips.total, 0.0001)
        assertNull(stats.month.skips.peak)
        assertEquals(emptyList<Any>(), stats.month.composition)
        assertEquals(OverviewPeriod.MONTH, stats.month.period)
    }

    @Test
    fun `adRecordsIn 只留当前档窗口内的记录且按时间倒序`() {
        val today = record("#a", 2, 9)
        val week = record("#b", 25, 10, month = 2)
        val monthOnly = record("#c", 5, 8, month = 2)
        val tooOld = record("#d", 20, 8, month = 1)
        val all = listOf(today, week, monthOnly, tooOld)

        assertEquals(listOf(today), adRecordsIn(all, OverviewPeriod.TODAY, now))
        assertEquals(listOf(today, week), adRecordsIn(all, OverviewPeriod.WEEK, now))
        // 近 30 天档：2/20、2/25、3/2 都在窗口内，1/20 不在
        assertEquals(listOf(today, week, monthOnly), adRecordsIn(all, OverviewPeriod.MONTH, now))
    }
}
