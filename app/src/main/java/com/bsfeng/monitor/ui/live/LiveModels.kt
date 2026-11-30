package com.bsfeng.monitor.ui.live

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * s02 实时事件流 / s01 概览 共用的纯数据辅助：筛选、按小时分组、逐时强度、时间格式化。
 * 全部是纯函数（无 IO、无 Compose 依赖），便于单测。
 * 数据源与 token 均来自 W0 冻结接口，本文件不含任何色值 / 字号 / 间距字面量。
 */

/** 类型筛选：与原型 s02 的 chip 一一对应。 */
enum class LiveFilter(val label: String, val types: Set<RecordType>) {
    ALL("全部", emptySet()),
    SCREEN("屏幕", setOf(RecordType.SCREEN)),
    APP_USAGE("应用", setOf(RecordType.APP_USAGE)),
    CHARGING("充电", setOf(RecordType.CHARGING, RecordType.BATTERY)),
    WIFI("网络", setOf(RecordType.WIFI, RecordType.PHONE_STATE, RecordType.AIRPLANE)),
    AUDIO("音频", setOf(RecordType.AUDIO));

    fun matches(record: Record): Boolean = this == ALL || types.contains(record.type)
}

/** 按筛选条件过滤（保留原顺序）。 */
fun List<Record>.matching(f: LiveFilter): List<Record> = this.filter { f.matches(it) }

/** 「今日事件构成」的一行（锚点 s02-compose）：标签 + 条数。 */
data class EventComposeRow(val label: String, val count: Int)

/** 构成卡的行序：与原型 s02-实时事件流.html:204-212 一致（应用 / 屏幕 / 网络 / 充电 / 音频 / 其他）。 */
private val COMPOSE_FILTERS = listOf(
    LiveFilter.APP_USAGE,
    LiveFilter.SCREEN,
    LiveFilter.WIFI,
    LiveFilter.CHARGING,
    LiveFilter.AUDIO,
)

/**
 * s02「今日事件构成」6 行：五类按 [LiveFilter] 的口径合计（与筛选 chip 的计数同源），
 * 末行「其他」= 总数减去五类之和（不为负）。
 *
 * 不按条数重排：行序与条色是原型固定的，重排会让同一类型在两次刷新之间换行换色，
 * 读者要重新找位置；条长本身已经表达了大小关系。
 */
fun eventComposeRows(typeCounts: Map<RecordType, Int>, total: Int): List<EventComposeRow> {
    val rows = COMPOSE_FILTERS.map { f ->
        EventComposeRow(f.label, f.types.sumOf { typeCounts[it] ?: 0 })
    }
    val rest = (total - rows.sumOf { it.count }).coerceAtLeast(0)
    return rows + EventComposeRow("其他", rest)
}

/** 小时分组：组按小时倒序，组内按时间倒序。 */
data class HourGroup(val hour: Int, val label: String, val events: List<Record>)

fun hourOfTimestamp(timestamp: Long): Int = zonedOf(timestamp).hour

fun hourLabel(hour: Int): String = String.format(Locale.US, "%02d:00", hour)

/**
 * 小时分组：组按小时（[zone] 口径）倒序，组内按时间倒序。
 *
 * [zone] 必须与调用方算档位窗口时用的时区一致：日粒度按调用方传的 zone 分桶，
 * 小时粒度若另用系统时区，同一份数据在「今日」与「近 7 天」两档会按不同时区归组。
 */
fun groupByHourDesc(events: List<Record>, zone: ZoneId = ZoneId.systemDefault()): List<HourGroup> =
    events.groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).hour }
        .entries
        .sortedByDescending { it.key }
        .map { entry ->
            HourGroup(
                hour = entry.key,
                label = hourLabel(entry.key),
                events = entry.value.sortedByDescending { it.timestamp },
            )
        }

/** 24 格逐时强度（下标 = 0..23 时），按事件条数。 */
fun hourlyIntensityOf(events: List<Record>): List<Float> {
    val buckets = FloatArray(HOURS_PER_DAY)
    events.forEach { buckets[hourOfTimestamp(it.timestamp)] += 1f }
    return buckets.toList()
}

/**
 * 滚动 24 小时逐时强度：把 [nowMs - 24h, nowMs] 切成 24 个 1 小时桶，下标 0 最早、23 最新。
 *
 * 为什么不复用 [hourlyIntensityOf]：那个按**自然日小时**分桶（0..23 时），画出来是「今天到现在」，
 * 而这张卡的标题写的是「最近 24 小时」。两者在凌晨相差整整一天 —— 标题说滚动窗口、
 * 图上却是当天，会让人误判「昨晚到底活跃不活跃」。
 */
fun rollingHourIntensityOf(events: List<Record>, nowMs: Long): List<Float> {
    val buckets = FloatArray(HOURS_PER_DAY)
    val windowStart = nowMs - DAY_MS
    events.forEach { record ->
        val offset = record.timestamp - windowStart
        if (offset < 0L || offset > DAY_MS) return@forEach
        val index = (offset / HOUR_MS).toInt().coerceIn(0, HOURS_PER_DAY - 1)
        buckets[index] += 1f
    }
    return buckets.toList()
}

/** 滚动窗口里第 [index] 个桶的起点时刻：峰值文案要对上真实时间，不能写自然日的小时。 */
fun rollingHourStartAt(nowMs: Long, index: Int): Long =
    nowMs - DAY_MS + index.coerceIn(0, HOURS_PER_DAY - 1) * HOUR_MS

/**
 * 滚动窗口的轴刻度：窗口起点 / 中点 / 终点三个**真实时刻**。
 *
 * 不写 0:00 / 12:00 / 24:00：窗口是滚动的，起点不是当天 0 点（与采集覆盖卡刻度同一口径）。
 */
fun rollingHourAxisLabels(nowMs: Long): List<String> =
    listOf(nowMs - DAY_MS, nowMs - DAY_MS / 2, nowMs).map { formatClock(it) }

/** 峰值：返回 (小时, 峰值计数)；全 0 时返回 (0, 0f)。 */
fun peakOf(values: List<Float>): Pair<Int, Float> {
    var idx = 0
    var max = 0f
    values.forEachIndexed { i, v ->
        if (v > max) {
            max = v
            idx = i
        }
    }
    return idx to max
}

/**
 * 当天本地 00:00 的毫秒时间戳。
 *
 * 每次调用都取 [ZoneId.systemDefault]：用户改系统时区后，日界要立刻跟上，不能像旧的
 * `static val ZONE` 那样固化到进程重启。[zone] 供单测钉住 DST 边界。
 */
fun startOfDay(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

/**
 * N 天前那一天的本地 00:00（按日历回推）。
 *
 * 不要用 `todayStart - N * DAY_MS`：DST 切换日只有 23 / 25 小时，定长回推会落在
 * 前一天 23 点或当天 1 点，周 / 月窗口的起点与轴标签一起偏一小时。
 */
fun startOfDaysAgo(
    days: Int,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): Long = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    .minusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()

/** 从 [days]-1 天前到今天的每个本地 00:00（升序），供按自然日切桶的 SQL 聚合用。 */
fun dayStarts(
    days: Int,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): LongArray {
    require(days > 0) { "天数必须为正" }
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return LongArray(days) { index ->
        today.minusDays((days - 1 - index).toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    }
}

/** 时间戳在本地时区下的日期（财务的 date 字符串口径与它同源）。 */
fun localDateOf(timestamp: Long, zone: ZoneId = ZoneId.systemDefault()): java.time.LocalDate =
    Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()

const val DAY_MS: Long = 86_400_000L
const val HOUR_MS: Long = 3_600_000L
const val HOURS_PER_DAY: Int = 24

// J8：DateTimeFormatter 不可变且线程安全（SimpleDateFormat 非线程安全）。
// 时区不缓存：DateTimeFormatter 的 format 入参自带时区，改系统时区后下一次调用即生效。
// 固定 Locale.CHINA：这些格式只含数字与中文字面量，跟随系统语言没有意义；
// 用常量还避免「用户切系统语言后静态 formatter 不更新」的 ConstantLocale 问题
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
private val clockSecFormat = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.CHINA)
private val dayLabelFormat = DateTimeFormatter.ofPattern("MM-dd", Locale.CHINA)
private val fullDateFormat = DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日", Locale.CHINA)

private fun zonedOf(timestamp: Long): ZonedDateTime =
    Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())

fun formatClock(timestamp: Long): String = clockFormat.format(zonedOf(timestamp).toLocalTime())
fun formatClockSec(timestamp: Long): String = clockSecFormat.format(zonedOf(timestamp).toLocalTime())
fun formatDayLabel(timestamp: Long): String = dayLabelFormat.format(zonedOf(timestamp).toLocalDate())
fun formatFullDate(timestamp: Long): String = fullDateFormat.format(zonedOf(timestamp).toLocalDate())

private val WEEKDAYS = arrayOf("星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六")

fun weekdayLabel(timestamp: Long): String =
    // java.time 的 DayOfWeek：周一=1 … 周日=7 → %7 映射到 WEEKDAYS（0=星期日）
    WEEKDAYS[zonedOf(timestamp).dayOfWeek.value % 7]

/** 毫秒 → "12 分 04 秒"；不足 1 分钟只显示秒。null → "—"。 */
fun formatDurationMs(ms: Long?): String {
    if (ms == null) return PLACEHOLDER
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return if (min > 0) {
        String.format(Locale.US, "%d 分 %02d 秒", min, sec)
    } else {
        String.format(Locale.US, "%d 秒", sec)
    }
}

/** 缺失字段统一占位（与原型「缺失字段以 — 占位」一致）。 */
const val PLACEHOLDER: String = "—"

/** 取 detail 字段，缺失或空白一律回落到占位符。 */
fun Record.detailOr(tag: String): String {
    val v = detail?.get(tag)
    return if (v.isNullOrBlank()) PLACEHOLDER else v
}
