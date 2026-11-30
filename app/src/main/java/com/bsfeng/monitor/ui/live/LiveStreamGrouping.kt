package com.bsfeng.monitor.ui.live

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.windowOf
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 事件流分组粒度：今日按小时、近 7 天 / 近 30 天按日。
 *
 * 单独一个枚举（而不是直接复用图的 BucketGranularity）是因为语义不同：前者描述列表怎么分组、
 * 后者描述图怎么分桶；档位到两者的映射各自只有一处（[OverviewPeriod.streamGranularity] /
 * [OverviewPeriod.granularity]）。
 */
enum class StreamGranularity(val key: String) {
    HOUR("hour"),
    DAY("day"),
    ;

    companion object {
        /** 按 key 反查（偏好持久化 / 日志回放用）；未知回落到 [HOUR]（默认档是「今日」）。 */
        fun ofKey(key: String): StreamGranularity = entries.firstOrNull { it.key == key } ?: HOUR
    }
}

/** 相对 [windowStart] 所在那一日，[timestamp] 是第几天（0 = 窗口首日）。越界为负。 */
fun dayBucketOf(timestamp: Long, windowStart: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
    val startDay = Instant.ofEpochMilli(windowStart).atZone(zone).toLocalDate()
    val day = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
    return ChronoUnit.DAYS.between(startDay, day).toInt()
}

/** 组头标签：小时粒度「09:00」，日粒度「MM-dd 周四」。 */
private fun streamLabel(timestamp: Long, granularity: StreamGranularity): String = when (granularity) {
    StreamGranularity.HOUR -> hourLabel(hourOfTimestamp(timestamp))
    StreamGranularity.DAY -> formatDayLabel(timestamp) + " " + weekdayLabel(timestamp)
}

/**
 * 事件流分组：组按时间**倒序**、组内也按时间倒序（最新在上）。
 *
 * 与 [groupByHourDesc] 同一排序契约，只是组头粒度可切（今日 = 小时，7 / 30 天 = 日）。
 * 分页 / 加载更多不受影响：输入仍是「当前已加载的那一批」，分组只重排、不新增也不丢弃行。
 * 日粒度的桶号按本档首日零点起算，与图的 x 轴同源（见 [windowOf]）。
 */
fun groupStreamDesc(
    events: List<Record>,
    period: OverviewPeriod,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): List<HourGroup> {
    if (period.streamGranularity == StreamGranularity.HOUR) return groupByHourDesc(events, zone)
    val windowStart = windowOf(period, now, zone).startAt(0)
    return events
        .groupBy { dayBucketOf(it.timestamp, windowStart, zone) }
        .entries
        .sortedByDescending { it.key }
        .map { entry ->
            val newest = entry.value.maxBy { it.timestamp }
            HourGroup(
                hour = entry.key,
                label = streamLabel(newest.timestamp, StreamGranularity.DAY),
                events = entry.value.sortedByDescending { it.timestamp },
            )
        }
}
