package com.bsfeng.monitor.ui.device

// s29 设备使用：数值文案与条宽换算（纯函数，无 Composable）。
//
// 三套时长写法，各有各的位置，不要互相替换：
//   · formatDurationShort —— KPI / 卡头 / 「其余 N 个」这类**整句**里的值，≥24 小时折「X 天 Y 时」；
//     不折的话近 30 日档的充电时长会到「136 时 30 分」，KPI 格内（约 91dp）被 ellipsis 截断。
//   · formatUsageCompact —— 排行行右侧 64dp 的数值列，省掉空格、天以下不折（「1时06分」）。
//   · formatSignedMinutes —— 今日档「较 7 日均值 +58 分」的差值徽标。
//
// 流量一律 GB / MB（formatTrafficSize）：原型 s29 的数值列是「6.2 GB / 596 MB」，
// 旧的「6.2G / 596M」少一个空格，和卡头「合计 7.8 GB」混排时两种写法会并排出现。

import com.bsfeng.monitor.device.AppTraffic
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** 排行默认展示几行（原型 s29 Top5），其余收进「其余 N 个应用」。 */
internal const val APP_RANK_COLLAPSED = 5

/** 分应用流量只列前几名（原型 s29 四行）；流量长尾极长，列多了读不出重点。 */
internal const val TRAFFIC_RANK_LIMIT = 4

private val HM_CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")
private val SLASH_MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d")

/** 周一 = 1 … 周日 = 7；取模后 0 落周日。 */
private val WEEKDAYS = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

/** 单字星期（原型 s29 趋势柱的横轴：一 二 三 四 五 六 今天）。 */
private val WEEKDAY_INITIALS = arrayOf("日", "一", "二", "三", "四", "五", "六")

/** 今日档趋势柱的横轴刻度（原型固定 5 个：00 / 06 / 12 / 18 / 23）。 */
internal val DAY_TICKS = listOf("00", "06", "12", "18", "23")

/** 时长（整句用）：「6 时 12 分」/「58 分」/「5 天 16 时」/「不足 1 分」。 */
internal fun formatDurationShort(ms: Long): String {
    // 0 与「不足 1 分钟」不是一回事：0 就是没充过电 / 没用过，写成「不足 1 分」会像有数据
    if (ms <= 0L) return "0 分"
    val totalMinutes = ms.coerceAtLeast(0L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours >= 24L -> {
            val days = hours / 24L
            val rest = hours % 24L
            days.toString() + " 天 " + rest + " 时"
        }

        hours > 0L -> hours.toString() + " 时 " + minutes + " 分"
        totalMinutes > 0L -> totalMinutes.toString() + " 分"
        else -> "不足 1 分"
    }
}

/** 时长（排行行 64dp 数值列）：紧凑写法，天也折但省掉空格。 */
/**
 * 时长（趋势徽标）：精确到分、**不折天**。
 *
 * 折天会让 28 时 15 分与 28 时 30 分都显示成「1 天 4 时」，徽标本来就靠这个数字看总量差多少。
 */
internal fun formatUsageExact(ms: Long): String {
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

/** 时长（排行行）：紧凑写法，≥24 小时折天（30 日档的 36 时读成「1天12时」更像人话）。 */
internal fun formatUsageCompact(ms: Long): String {
    if (ms <= 0L) return "0分"
    val totalMinutes = ms.coerceAtLeast(0L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours >= 24L -> {
            val days = hours / 24L
            val rest = hours % 24L
            if (rest > 0L) days.toString() + "天" + rest + "时" else days.toString() + "天"
        }

        hours > 0L && minutes > 0L -> hours.toString() + "时" + minutes + "分"
        hours > 0L -> hours.toString() + "时"
        totalMinutes > 0L -> minutes.toString() + "分"
        else -> "不足1分"
    }
}

/**
 * 与 7 日均值的差值：「+58 分」/「-12 分」/「0 分」。
 *
 * 四舍五入到分钟：差值本身是毫秒，带小数位的「+58.3 分」在这个位置读不出信息。
 * 负号用 ASCII 减号，与仓库其它数字文案一致（不是 typographic minus）。
 */
internal fun formatSignedMinutes(ms: Long): String {
    val minutes = (ms / 60_000.0).roundToLong()
    if (minutes == 0L) return "0 分"
    return (if (minutes > 0L) "+" else "-") + abs(minutes) + " 分"
}

/**
 * 流量（一律 GB / MB）：≥1 GB 保留一位小数（7.8 GB），不足 1 GB 写整数 MB（393 MB），
 * 不足 1 MB 保留一位小数（0.5 MB）—— 三种写法都不会出现「0 MB」这种把真实用量抹掉的数。
 */
internal fun formatTrafficSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mib = 1024.0 * 1024.0
    val gib = mib * 1024.0
    val value = bytes.toDouble()
    return when {
        value >= gib -> String.format(Locale.US, "%.1f GB", value / gib)
        value >= mib -> String.format(Locale.US, "%.0f MB", value / mib)
        else -> String.format(Locale.US, "%.1f MB", value / mib)
    }
}

/** 每小时放电百分点：掉电为负值（口径不取绝对值），采样不足时「—」。 */
internal fun formatRatePerHour(rate: Double?): String {
    if (rate == null) return "—"
    // 领域层按「末-首」给带符号值（掉电为负）；上屏只给掉电速率，负号会被读成笔误
    return String.format(Locale.US, "%.1f%%/h", abs(rate))
}

/** 最低电量：「31%」；没有采样时「—」。 */
internal fun formatLevel(level: Int?): String = level?.let { it.toString() + "%" } ?: "—"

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

/** 趋势柱横轴的单字星期：一 … 日；[isToday] 时写「今天」。 */
internal fun formatWeekdayInitial(ms: Long, now: Long, isToday: Boolean): String {
    if (isToday) return "今天"
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    return WEEKDAY_INITIALS[day.dayOfWeek.value % 7]
}

/** 「11/7」：30 日档横轴的首 / 中 / 末刻度。 */
internal fun formatSlashDate(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(SLASH_MONTH_DAY)

/** 「16:00」：今日档峰值所在小时。 */
internal fun formatHourLabel(hour: Int): String =
    hour.coerceIn(0, 23).toString().padStart(2, '0') + ":00"

/** 「22:11」：充电段起止时刻。 */
internal fun formatHmClock(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(HM_CLOCK)

/** 「周四」：完整星期（周维度文案用）。 */
internal fun formatWeekdayLong(ms: Long): String {
    val zoned = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return WEEKDAYS[zoned.dayOfWeek.value % 7]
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
