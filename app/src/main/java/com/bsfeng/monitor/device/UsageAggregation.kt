package com.bsfeng.monitor.device

// s29 设备使用：时长的三种切片（小时 / 时段 / 自然日）。
//
// 为什么单开一个文件而不是塞进 DeviceUsageStats：那边只回答「谁用得最多」，
// 这边回答「时间落在一天里的哪一段、哪几天」。两张图（24 格热条 / 7·30 根趋势柱）
// 的输入都出自这里，口径只写一遍。
//
// 归属规则：一条 APP_USAGE 的 duration 整段记到**记录时间戳所在的小时 / 自然日**，
// 不按跨小时切分——采集侧一段前台停留通常只有几分钟（UsageTracker.GAP_THRESHOLD_MS
// 已经把长断层切开），按比例摊到两个小时既不可见也不可验证。

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 一个自然日的时长合计；[startMs] 是该日本地 0 点，缺失天补 0 后仍在列表里占位。 */
data class DailyTotal(val startMs: Long, val durationMs: Long)

/**
 * 一天里三个展示时段（上午 6–11 / 下午 12–17 / 晚上 18–23）。
 *
 * 凌晨 0–5 不单列：这段几乎全是睡前滑手机，单独成段会让「上午」永远只有两三个小时的数据，
 * 三段之和也不必等于全天合计（差额就是凌晨，界面用「共 X」兜住）。
 */
data class PartTotals(val morningMs: Long, val afternoonMs: Long, val eveningMs: Long)

/** 时长切片（纯函数，无 Android 依赖，可直接 JVM 单测）。 */
object UsageAggregation {

    /** 一天 24 格。 */
    const val HOURS_PER_DAY = 24

    /** 上午 / 下午 / 晚上的首末小时（左闭右开）。 */
    private const val MORNING_FROM = 6
    private const val AFTERNOON_FROM = 12
    private const val EVENING_FROM = 18
    private const val EVENING_TO = 24

    /**
     * 按**本地小时**聚合成 24 个毫秒值（index = 0..23）。
     *
     * 空输入返回 24 个 0，调用方不必自己补位；非 APP_USAGE 与 0 / 负时长记录跳过
     * （负时长来自采集侧时钟回拨，计进去会把某小时拉成负数）。
     */
    fun hourlyBuckets(records: List<Record>, zone: ZoneId): List<Long> {
        val buckets = LongArray(HOURS_PER_DAY)
        for (record in records) {
            if (record.type != RecordType.APP_USAGE) continue
            val duration = record.duration ?: 0L
            if (duration <= 0L) continue
            val hour = Instant.ofEpochMilli(record.timestamp).atZone(zone).hour
            buckets[hour] += duration
        }
        return buckets.asList()
    }

    /** 三段汇总；输入必须是 [hourlyBuckets] 的 24 格结果（不足 24 格按缺省 0 处理）。 */
    fun partTotals(hourly: List<Long>): PartTotals = PartTotals(
        morningMs = sumRange(hourly, MORNING_FROM, AFTERNOON_FROM),
        afternoonMs = sumRange(hourly, AFTERNOON_FROM, EVENING_FROM),
        eveningMs = sumRange(hourly, EVENING_FROM, EVENING_TO),
    )

    /**
     * 按自然日聚合 [days] 天（含今天），从最早一天排到今天；缺失天补 0。
     *
     * 窗口按**日历**回推（今天往前 days-1 天的 0 点），不是「最近 days×24 小时」：
     * 用户看到的「近 7 日」要与日历一致，跨零点后最左一天整天移出。
     * [days] <= 0 返回空列表。
     */
    fun dailyTotals(records: List<Record>, days: Int, nowMs: Long, zone: ZoneId): List<DailyTotal> {
        if (days <= 0) return emptyList()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val first = today.minusDays(days - 1L)
        val sums = LongArray(days)
        val indexOfDay = HashMap<LocalDate, Int>(days)
        for (i in 0 until days) indexOfDay[first.plusDays(i.toLong())] = i
        for (record in records) {
            if (record.type != RecordType.APP_USAGE) continue
            val duration = record.duration ?: 0L
            if (duration <= 0L) continue
            val day = Instant.ofEpochMilli(record.timestamp).atZone(zone).toLocalDate()
            val index = indexOfDay[day] ?: continue
            sums[index] += duration
        }
        return List(days) { i ->
            DailyTotal(
                startMs = first.plusDays(i.toLong()).atStartOfDay(zone).toInstant().toEpochMilli(),
                durationMs = sums[i],
            )
        }
    }

    /**
     * 峰值下标：取最大值所在位；并列取**最早**那个（同一份数据每次输出一致）。
     *
     * 全 0 / 空列表返回 null——此时没有「峰值」可言，界面不该写「峰值 00:00 · 0 分」。
     */
    fun peakIndex(values: List<Long>): Int? {
        var best: Int? = null
        var bestValue = 0L
        values.forEachIndexed { index, value ->
            if (value > bestValue) {
                bestValue = value
                best = index
            }
        }
        return best
    }

    private fun sumRange(hourly: List<Long>, from: Int, to: Int): Long {
        var sum = 0L
        for (hour in from until to) {
            sum += hourly.getOrNull(hour) ?: 0L
        }
        return sum
    }
}
