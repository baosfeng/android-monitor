package com.bsfeng.monitor.ui.overview.period

import com.bsfeng.monitor.ui.live.HOURS_PER_DAY
import com.bsfeng.monitor.ui.live.StreamGranularity
import com.bsfeng.monitor.ui.live.dayStarts
import com.bsfeng.monitor.ui.live.startOfDay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 概览(s01) / 实时(s02) / 广告(s03) 共用的「今日 / 近 7 天 / 近 30 天」三档。
 *
 * 与记账 tab 的五档（com.bsfeng.monitor.finance.FinancePeriod）不是同一口径、也不互相换算：
 * 这里只有三个窗口，桶数 = 窗口天数（今日例外，按 24 小时桶）。
 *
 * @param key 稳定标识（缓存键 / 日志用），不随文案改动
 * @param label 档位标签（unitbar 文案）
 */
enum class OverviewPeriod(val key: String, val label: String) {
    TODAY("today", "今日"),
    WEEK("week", "近 7 天"),
    MONTH("month", "近 30 天"),
    ;

    /** 窗口覆盖的日历天数。 */
    val days: Int
        get() = when (this) {
            TODAY -> 1
            WEEK -> 7
            MONTH -> 30
        }

    /** 分桶粒度：今日逐小时，近 7 / 30 天逐日。 */
    val granularity: BucketGranularity
        get() = if (this == TODAY) BucketGranularity.HOUR else BucketGranularity.DAY

    /** 分桶数（= x 轴格数）：今日 24、近 7 天 7、近 30 天 30；空桶补 0，不让 x 轴塌陷。 */
    val bucketCount: Int
        get() = if (this == TODAY) HOURS_PER_DAY else days

    /** s02 事件流的分组粒度：与图同构（今日按小时、7 / 30 天按日）。 */
    val streamGranularity: StreamGranularity
        get() = if (this == TODAY) StreamGranularity.HOUR else StreamGranularity.DAY

    companion object {
        /** 按 key 反查（持久化恢复 / 日志回放用）；未知回落到 [TODAY]。 */
        fun ofKey(key: String): OverviewPeriod = entries.firstOrNull { it.key == key } ?: TODAY
    }
}

/** 分桶粒度。 */
enum class BucketGranularity { HOUR, DAY }

/**
 * 一档的取数窗口：桶起点升序 + 终点（含）。
 *
 * 日桶按日历回推（[dayStarts]；DST 日 23 / 25 小时）、小时桶按本地整点推进 ——
 * 都不用「终点 − N × 24h」定长回推，否则夏令时或跨月边界会偏一小时 / 一天。
 */
class PeriodWindow(
    val period: OverviewPeriod,
    val starts: List<Long>,
    val end: Long,
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    val granularity: BucketGranularity get() = period.granularity

    /** 桶数（含空桶）。 */
    val size: Int get() = starts.size

    /** 时间戳落在第几个桶；窗口外（早于首桶或晚于 [end]）返回 -1。 */
    fun indexOf(timestamp: Long): Int {
        if (starts.isEmpty() || timestamp < starts[0] || timestamp > end) return -1
        var index = starts.lastIndex
        while (index >= 0 && starts[index] > timestamp) index--
        return index
    }

    /** 第 [index] 个桶的 x 轴标签：小时桶「00」..「23」，日桶「MM-dd」。 */
    fun labelAt(index: Int): String = when (granularity) {
        BucketGranularity.HOUR -> String.format(Locale.US, "%02d", zonedOf(starts[index]).hour)
        BucketGranularity.DAY -> DAY_LABEL.format(zonedOf(starts[index]))
    }

    fun startAt(index: Int): Long = starts[index]

    private fun zonedOf(timestamp: Long) = Instant.ofEpochMilli(timestamp).atZone(zone)
}

/**
 * 建一档的窗口：今日 = 本地零点到 [now] 的 24 个小时桶，7 / 30 天 = 前 N−1 天零点到 [now]。
 *
 * [now] 是唯一时钟入口，单测直接传固定时刻即可（不读 System.currentTimeMillis）。
 */
fun windowOf(period: OverviewPeriod, now: Long, zone: ZoneId = ZoneId.systemDefault()): PeriodWindow {
    val starts: List<Long> = when (period.granularity) {
        BucketGranularity.HOUR -> {
            val midnight = Instant.ofEpochMilli(startOfDay(now, zone)).atZone(zone)
            (0 until HOURS_PER_DAY).map { midnight.plusHours(it.toLong()).toInstant().toEpochMilli() }
        }
        BucketGranularity.DAY -> dayStarts(period.days, now, zone).toList()
    }
    return PeriodWindow(period, starts, now, zone)
}

private val DAY_LABEL: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd", Locale.CHINA)
