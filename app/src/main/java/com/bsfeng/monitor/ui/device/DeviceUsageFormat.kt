package com.bsfeng.monitor.ui.device

// s29 设备使用：数值文案与条宽换算（纯函数，无 Composable）。
//
// 为什么文案分两套：KPI 与卡头用带空格的完整写法（「6 时 12 分」），排行行右侧是固定宽度的
// 数值列，多两个空格会把条形挤窄 2~3dp，因此排行行用紧凑写法（「6时12分」）。
// 口径来自实施计划 docs/superpowers/plans/2026-12-06-设备使用与事件钻取.md：时长毫秒、
// 流量 rx+tx、充电速率 = 电量差 / 小时（边充边用按 0，这里显示「—」而不是编一个数）。

import com.bsfeng.monitor.device.AppTraffic
import com.bsfeng.monitor.device.AppUsage
import com.bsfeng.monitor.device.ChargeSession
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** 超长应用名阈值：超过它排行条的可用宽度会被名字挤掉，页面给出边界态提示。 */
internal const val LONG_APP_NAME_CHARS = 18

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

/** 周一 = 1 … 周日 = 7；取模后 0 落周日。 */
private val WEEKDAYS = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

/** 时长（KPI / 卡头）：「6 时 12 分」/「58 分」/「不足 1 分」。 */
internal fun formatUsageClock(ms: Long): String {
    // 0 与「不足 1 分钟」不是一回事：KPI 里的 0 就是没充过电 / 没用过，写成「不足 1 分」会像有数据
    if (ms <= 0L) return "0 分"
    val totalMinutes = ms.coerceAtLeast(0L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L -> hours.toString() + " 时 " + minutes + " 分"
        totalMinutes > 0L -> totalMinutes.toString() + " 分"
        else -> "不足 1 分"
    }
}

/**
 * 时长（KPI 值与说明）：≥24 小时折成「天 + 时」。
 *
 * 为什么不是一律小时：30 日档的充电时长会到「136 时 30 分」，而 KPI 格内可用宽约 97dp，
 * 真机上被 ellipsis 截成「136 时 30…」；折成「5 天 16 时」既装得下，也比三位数小时好读。
 */
internal fun formatDurationShort(ms: Long): String {
    if (ms <= 0L) return "0 分"
    val totalMinutes = ms / 60_000L
    val totalHours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        totalHours >= 24L -> (totalHours / 24L).toString() + " 天 " + (totalHours % 24L) + " 时"
        totalHours > 0L -> totalHours.toString() + " 时 " + minutes + " 分"
        totalMinutes > 0L -> totalMinutes.toString() + " 分"
        else -> "不足 1 分"
    }
}

/** 时长（排行行）：紧凑写法，省掉两个空格给条宽。 */
internal fun formatUsageCompact(ms: Long): String {
    if (ms <= 0L) return "0分"
    val totalMinutes = ms.coerceAtLeast(0L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> hours.toString() + "时" + minutes + "分"
        hours > 0L -> hours.toString() + "时"
        totalMinutes > 0L -> minutes.toString() + "分"
        else -> "不足1分"
    }
}

/**
 * 流量（排行行）：440M / 3.6G / 820K。
 *
 * 三位数以上不带小数位（440M），两位数以下保留一位（3.6G）——
 * 与原型 s29 的数值列同写法，且不会出现「1023.7M」这种读不出量级的数。
 */
internal fun formatTrafficCompact(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "K", "M", "G", "T")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    if (index == 0) return bytes.toString() + " B"
    val pattern = if (value >= 100.0) "%.0f%s" else "%.1f%s"
    return String.format(Locale.US, pattern, value, units[index])
}

/** 每小时放电百分点：掉电为负值（口径不取绝对值），采样不足时「—」。 */
internal fun formatRatePerHour(rate: Double?): String {
    if (rate == null) return "—"
    // 领域层按「末-首」给带符号值（掉电为负）；上屏只给掉电速率，负号会被读成笔误
    return String.format(Locale.US, "%.1f%%/h", abs(rate))
}

/** 充电速率：边充边用 / 时长为 0 时 ratePerHour 为 0，显示「—」而不是「0%/h」。 */
internal fun formatChargeRate(session: ChargeSession): String {
    if (session.ratePerHour <= 0.0) return "—"
    return String.format(Locale.US, "%.0f%%/h", session.ratePerHour)
}

/** 充电区间起止：「07:12 → 07:58」；开放区间（窗口末端截断）终点写「现在」。 */
internal fun formatChargeWhen(session: ChargeSession): String {
    val end = if (session.isOpen) "现在" else formatClock(session.endMs)
    return formatClock(session.startMs) + " → " + end
}

/** 充电区间副标题：「今天 · 24% → 86% · 46分」。 */
internal fun formatChargeSub(session: ChargeSession, now: Long): String {
    val day = dayLabel(session.startMs, now)
    val levels = session.startLevel.toString() + "% → " + session.endLevel + "%"
    val duration = formatUsageCompact(session.durationMs)
    // 开放区间补一个「充电中」前缀，与闭环区间区分；用 · 分隔，避免「充电中143时」连读
    return if (session.isOpen) day + " · " + levels + " · 充电中 · " + duration
    else day + " · " + levels + " · " + duration
}

/** 「周四 19:42」：最低电量发生的时刻。 */
internal fun formatWeekdayClock(ms: Long): String {
    val zoned = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return WEEKDAYS[zoned.dayOfWeek.value % 7] + " " + zoned.format(CLOCK)
}

/** 本地日历日标签：今天 / 昨天 / 8月14日。 */
internal fun dayLabel(ms: Long, now: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (day) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> day.format(MONTH_DAY)
    }
}

/** 条形填充比例：分母是本组最大值；为 0 或不正时落 0，避免 NaN 与除零。 */
internal fun rankFraction(value: Long, max: Long): Float {
    if (max <= 0L || value <= 0L) return 0f
    return (value.toFloat() / max.toFloat()).coerceIn(0f, 1f)
}

/**
 * 分流量条的两段宽度（各段相对本组最大合计值的比例）。
 *
 * 移动段从左侧起、WiFi 段紧接着，两段之和 = 该应用合计占比 —— 与原型 s29 的
 * 「同一根条里叠移动（实色）+ WiFi（浅色）」一致；分成两根条会让「谁总量更大」读不出来。
 */
internal fun trafficFractions(traffic: AppTraffic, maxTotal: Long): Pair<Float, Float> =
    rankFraction(traffic.mobileBytes, maxTotal) to rankFraction(traffic.wifiBytes, maxTotal)

/** 命中「超长应用名」的那一行（边界态用）；没有则 null。 */
internal fun longestAppName(usage: List<AppUsage>): AppUsage? =
    usage.filter { it.appName.length > LONG_APP_NAME_CHARS }.maxByOrNull { it.appName.length }

private fun formatClock(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(CLOCK)
