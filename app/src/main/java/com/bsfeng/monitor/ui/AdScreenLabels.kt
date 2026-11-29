package com.bsfeng.monitor.ui

import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodSeries
import java.time.Instant
import java.time.ZoneId

internal fun monthDayLabel(timestamp: Long): String {
    val date = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
    return date.monthValue.toString() + " 月 " + date.dayOfMonth + " 日"
}

/** 趋势卡标题（按档）：今日逐时 / 近 7 天 / 近 30 天跳过趋势。 */
internal fun trendTitleOf(period: OverviewPeriod): String = when (period) {
    OverviewPeriod.TODAY -> "今日逐时跳过"
    OverviewPeriod.WEEK -> "近 7 天跳过趋势"
    OverviewPeriod.MONTH -> "近 30 天跳过趋势"
}

/**
 * 趋势卡右上区间文案：今日写「0–23 时」，其余写首末日。
 *
 * 首末日取自序列自己的桶标签（与 x 轴同源）——不从档位重新推日期，
 * 否则跨零点那一轮会出现「轴上 10-09…10-15、标题写 10-08 – 10-14」的错位。
 */
internal fun rangeLabelOf(period: OverviewPeriod, series: PeriodSeries): String {
    if (period == OverviewPeriod.TODAY) return "0–23 时 · 单位 次"
    val first = series.buckets.firstOrNull()?.label ?: ""
    val last = series.buckets.lastOrNull()?.label ?: ""
    return first + " – " + last + " · 单位 次"
}

/**
 * 趋势卡 x 轴标签：30 天档降到「日号」。
 *
 * 为什么降：30 个 5 位「MM-dd」在 329dp 里放不下，Row 会把末位挤成「11-」「1」「2」「9」三行竖排
 * （真机验收发现）。30 天窗口内日期自己就能定位，写日号无歧义；7 天档只有 7 个标签，仍保留「MM-dd」。
 *
 * 输入是数据层给的桶标签（`MM-dd` 或 `dd`），非 `MM-dd` 形态原样返回 —— 不在这里猜格式。
 */
internal fun chartDayLabelsOf(labels: List<String>): List<String> = labels.map { label ->
    val dash = label.indexOf('-')
    if (dash >= 0) {
        val day = label.substring(dash + 1).trimStart('0')
        if (day.isEmpty()) "0" else day
    } else {
        label
    }
}
