package com.bsfeng.monitor.finance

// 来源：s07 本月档「与上月同期对比」；职责：上月同期的区间、同期长度与逐日对齐的纯计算。
// 不碰数据库：SQL 由 [FinancePeriodService.previousMonthStats] 走与月统计同一条管道。

import com.bsfeng.monitor.finance.model.PeriodBucket
import java.time.LocalDate
import java.time.YearMonth

/** 上月同期统计的 unitKey（不属五档，单独一个键；与 [LAST_DAYS_UNIT_KEY] 同一种做法）。 */
internal const val PREV_MONTH_UNIT_KEY: String = "prevMonth"

/** 上月同期统计的档名（对比行文案：「上月同期」）。 */
internal const val PREV_MONTH_LABEL: String = "上月同期"

/**
 * 上月同期的纯计算：区间取「上月 1 日 .. 上月与同期等长的最后一天」。
 *
 * 「同期」= 浏览月在今天之前已过的天数：浏览本月取今天的日号，浏览完整过去的月份取整天数。
 * 上月没有这个日号时（本月 31 日、上月 2 月）截到上月末 —— 不能拿 2 月 31 日去查库。
 *
 * 桶数按**浏览月的天数**铺满并写日号标签：这样它和 [FinancePeriodService.monthStats] 的逐日桶
 * 一一对齐，界面叠加参考线时不需要另写一套对齐逻辑（上月比浏览月短的那几天自然是 0 桶）。
 */
internal object FinancePreviousPeriod {

    /** yyyy-MM 解析；脏字符串返回 null，不猜一个月出来（与 [FinancePeriodRange.monthRangeOf] 同口径）。 */
    fun yearMonthOf(value: String): YearMonth? =
        runCatching { YearMonth.parse(value.trim()) }.getOrNull()

    /**
     * 同期长度：浏览月**已经过完的天数**，也是被比较的上月最多取到第几天。
     *
     * - 浏览本月：今天的日号（本月 3 号 → 3，只比到 3 号，避免拿半个月比整月）；
     * - 浏览已过去的月份：该月整天数（整月比整月，不受今天几号影响）；
     * - 浏览未来月 / 脏月份：0（没有可比区间）。
     *
     * 上月比浏览月长时（本月 31 日而上月 30 天、9 月对比 8 月）按这个长度截断：两侧天数相等
     * 才谈得上「同期」，多出来的那一天也没有对应的桶可放（桶数与本月档同构）。
     */
    fun elapsedDays(yearMonth: String, today: LocalDate): Int {
        val target = yearMonthOf(yearMonth) ?: return 0
        val current = YearMonth.of(today.year, today.monthValue)
        return when {
            target.isAfter(current) -> 0
            target == current -> today.dayOfMonth
            else -> target.lengthOfMonth()
        }
    }

    /** 桶数 = 浏览月天数（与本月档逐日桶同构）；脏月份返回 0。 */
    fun bucketDays(yearMonth: String): Int = yearMonthOf(yearMonth)?.lengthOfMonth() ?: 0

    /**
     * 可比区间（含两端）：上月 1 日 .. 上月 min(上月天数, 同期长度)。
     *
     * @return null = 没有可比的同期（未来月 / 脏月份），调用方据此给空结果而不去查库
     */
    fun rangeOf(yearMonth: String, today: LocalDate): Pair<String, String>? {
        val target = yearMonthOf(yearMonth) ?: return null
        val elapsed = elapsedDays(yearMonth, today)
        if (elapsed <= 0) return null
        val previous = target.minusMonths(1)
        val lastDay = minOf(previous.lengthOfMonth(), elapsed)
        return previous.atDay(1).toString() to previous.atDay(lastDay).toString()
    }

    /** 「yyyy-MM-dd → 桶」转成「日号 → 桶」；解析不出来的日期直接丢弃（不猜是哪天）。 */
    fun byDay(rows: Map<String, PeriodBucket>): Map<Int, PeriodBucket> {
        val result = mutableMapOf<Int, PeriodBucket>()
        for ((date, bucket) in rows) {
            val day = runCatching { LocalDate.parse(date) }.getOrNull()?.dayOfMonth ?: continue
            result[day] = bucket
        }
        return result
    }

    /** 把「日号 → 桶」铺成 1..[days] 的定长序列；上月没有的日号给 0 桶，标签统一是日号。 */
    fun fill(days: Int, byDay: Map<Int, PeriodBucket>): List<PeriodBucket> =
        (1..days).map { day ->
            val row = byDay[day]
            val label = day.toString()
            if (row == null) PeriodBucket(label = label) else row.copy(label = label)
        }
}
