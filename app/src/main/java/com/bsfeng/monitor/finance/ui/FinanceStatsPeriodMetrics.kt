package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 五档重排（.open-design/src/screens/s07-统计分析.html）；
// 职责：五档驱动整页的**数字纯派生** —— 概况卡三行、当日最大一笔、最高一天 / 最高月、Top 余量、覆盖跨度、周桶日期。
// 文案派生见 FinanceStatsPeriodCopy.kt；红线：每档只出现本档口径的数，不做日均 / 周均 / 年均换算。
// 不含 @Composable：全部可直接 JVM 单测。

import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.PERIOD_WEEK_DAYS
import com.bsfeng.monitor.finance.YEAR_TOP_CATEGORY_LIMIT
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToLong

/** 概况卡一行：标签 + 数值 + 是否支出色（原型 .s07-kv.is-exp；笔数 / 覆盖跨度用中性色）。 */
internal data class S07StatsRow(val label: String, val value: String, val expense: Boolean = false)

/**
 * 概况卡三行（锚点 s07-stats-{unit}，每档固定三行，见红线表）。
 *
 * 每档只放本档自己的数：最高一天 / 最高月都从本档分桶里取，覆盖跨度从本档区间取。
 * 今日「最大一笔」与今日逐笔图注都取自交易列表 —— 该列表是**浏览月**的，
 * 浏览月不是当前月时今日的账不在屏内，此格给占位符而不是猜一个数。
 */
internal fun s07StatsRows(
    unit: FinancePeriod,
    stats: PeriodStats?,
    today: LocalDate,
    yearMonth: String,
    transactions: List<Transaction>,
): List<S07StatsRow> {
    val count = stats?.transactionCount ?: 0
    val expense = stats?.totalExpense ?: 0.0
    val countText = formatCount(count) + " 笔"
    // 单笔均值 = 本档支出 ÷ 本档笔数，四舍五入到元（与全屏金额精度一致）
    val avgText = if (count > 0) yen((expense / count).roundToLong().toDouble(), 0) else PLACEHOLDER_AMOUNT
    val peak = s07PeakBucket(stats) { it.expense }
    val peakText = peak?.let { yen(it.expense, 0) } ?: PLACEHOLDER_AMOUNT
    return when (unit) {
        FinancePeriod.DAY -> listOf(
            S07StatsRow("笔数", countText),
            S07StatsRow("单笔均值", avgText, expense = true),
            S07StatsRow("最大一笔", s07DayMaxExpense(transactions, today)?.let { yen(it, 0) } ?: PLACEHOLDER_AMOUNT, expense = true),
        )
        FinancePeriod.WEEK, FinancePeriod.MONTH -> listOf(
            S07StatsRow("笔数", countText),
            S07StatsRow("单笔均值", avgText, expense = true),
            S07StatsRow(peakDayLabel(unit, stats, yearMonth), peakText, expense = true),
        )
        FinancePeriod.YEAR -> listOf(
            S07StatsRow("笔数", countText),
            S07StatsRow("单笔均值", avgText, expense = true),
            S07StatsRow(peakMonthLabel(stats), peakText, expense = true),
        )
        FinancePeriod.ALL -> listOf(
            S07StatsRow("笔数", countText),
            S07StatsRow("单笔均值", avgText, expense = true),
            S07StatsRow("覆盖跨度", stats?.let { s07SpanText(it.fromDate, it.toDate) } ?: PLACEHOLDER_AMOUNT),
        )
    }
}

/** 今日最大一笔（支出，取绝对值）；今日的交易不在屏内数据源时返回 null。 */
internal fun s07DayMaxExpense(transactions: List<Transaction>, today: LocalDate): Double? {
    val key = today.toString()
    return transactions.filter { it.isExpense && it.date == key }.maxOfOrNull { abs(it.amount) }
}

/** 「最高一天（10/18）」：本周用周一 + 桶下标还原日期，本月用桶标签（日号）+ 浏览月。 */
internal fun peakDayLabel(unit: FinancePeriod, stats: PeriodStats?, yearMonth: String): String {
    val peak = s07PeakBucket(stats) { it.expense } ?: return "最高一天"
    val day = when (unit) {
        FinancePeriod.WEEK -> {
            val monday = parseDateOrNull(stats?.fromDate) ?: return "最高一天"
            slashMonthDay(monday.plusDays(s07BucketIndexOf(stats, peak).toLong()))
        }
        else -> {
            val month = yearMonth.substringAfter('-').toIntOrNull() ?: return "最高一天"
            month.toString() + "/" + peak.label
        }
    }
    return "最高一天（" + day + "）"
}

/** 「最高月（7 月）」：本年档 12 个月桶里支出最高的那个月。 */
internal fun peakMonthLabel(stats: PeriodStats?): String {
    val peak = s07PeakBucket(stats) { it.expense } ?: return "最高月"
    return "最高月（" + peak.label + " 月）"
}

/**
 * Top 5 之外余量的合计行（第二轮原型「其余 12 类合计 ¥4,696」）。
 *
 * 分类数不足 limit 时返回 null（不出现「其余 0 类合计」这种空行）。
 */
internal fun s07TopRestText(categories: List<CategoryAmount>, limit: Int = YEAR_TOP_CATEGORY_LIMIT): String? {
    val rest = categories.drop(limit)
    if (rest.isEmpty()) return null
    return "其余 " + rest.size + " 类合计 " + yen(rest.sumOf { it.amount }, 0)
}

/**
 * 覆盖跨度（原型「8 年 7 个月」）：首末两笔所在**月份**之间的整月数。
 *
 * 按整月而不是天数：跨 8 年 7 个月的账写成「3,140 天」读者没法一眼换算；
 * 不足一个月按 1 个月计 —— 只有一个月的数据不该显示「0 个月」。
 */
internal fun s07SpanText(fromDate: String, toDate: String): String {
    val from = parseYearMonthOrNull(fromDate) ?: return PLACEHOLDER_AMOUNT
    val to = parseYearMonthOrNull(toDate) ?: return PLACEHOLDER_AMOUNT
    val months = ChronoUnit.MONTHS.between(from, to).toInt().coerceAtLeast(1)
    val years = months / 12
    val rest = months % 12
    return when {
        years <= 0 -> rest.toString() + " 个月"
        rest == 0 -> years.toString() + " 年"
        else -> years.toString() + " 年 " + rest + " 个月"
    }
}

/**
 * 本周 7 个桶 → (支出, 收入, yyyy-MM-dd)。
 *
 * 数据层 WEEK 桶的标签是「一..日」，而原型横轴与读数是**日号**（10/12..10/18），
 * 所以日期由周一（WEEK 区间的 fromDate）逐日推出来；推不出来时退回桶标签。
 */
internal fun s07WeekValues(stats: PeriodStats?): List<Triple<Float, Float, String>> {
    val dates = s07WeekDates(stats?.fromDate.orEmpty())
    return stats?.buckets.orEmpty().mapIndexed { index, bucket ->
        Triple(bucket.expense.toFloat(), bucket.income.toFloat(), dates.getOrNull(index) ?: bucket.label)
    }
}

/** 周桶对应的 7 个日期（周一..周日）；fromDate 解析失败时为空列表（X 轴标签一并退化）。 */
internal fun s07WeekDates(fromDate: String): List<String> {
    val monday = parseDateOrNull(fromDate) ?: return emptyList()
    return (0 until PERIOD_WEEK_DAYS).map { monday.plusDays(it.toLong()).toString() }
}

/** 分桶里 selector 最大的那个（全 0 / 空返回 null，交给调用点给占位符）。 */
internal fun s07PeakBucket(stats: PeriodStats?, selector: (PeriodBucket) -> Double): PeriodBucket? =
    stats?.buckets?.filter { selector(it) > 0.0 }?.maxByOrNull(selector)

/** 桶在序列里的下标（找不到落 0：周图注按周一 + 下标还原日期）。 */
internal fun s07BucketIndexOf(stats: PeriodStats?, bucket: PeriodBucket): Int =
    stats?.buckets?.indexOf(bucket) ?: 0

/** 解析 yyyy-MM-dd；非法 / 空串返回 null（调用点给占位符，不猜日期）。 */
internal fun parseDateOrNull(text: String?): LocalDate? =
    text?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

private fun parseYearMonthOrNull(text: String?): YearMonth? =
    text?.takeIf { it.length >= 7 }?.let { runCatching { YearMonth.from(LocalDate.parse(it)) }.getOrNull() }


// ========== 第二轮：指标切换 / 累计 / 排行（纯派生） ==========

/** 主图指标（支出 / 收入 / 笔数）：卡头小分段切换，柱高、直标与读数跟着换。 */
internal enum class S07Metric(val label: String) {
    EXPENSE("支出"),
    INCOME("收入"),
    COUNT("笔数"),
}

/** 指标分段的文案（原型 s07-metricbar 的三段）。 */
internal val S07_METRIC_LABELS: List<String> = S07Metric.entries.map { it.label }

/** 指标分段的下标（未知落支出）。 */
internal fun s07MetricAt(index: Int): S07Metric = S07Metric.entries.getOrElse(index) { S07Metric.EXPENSE }

/** 指标 → 该指标的分桶序列（桶里 expense / income / count 三列都齐，切指标不重查库）。 */
internal fun s07MetricValues(stats: PeriodStats?, metric: S07Metric): List<Float> = when (metric) {
    S07Metric.EXPENSE -> stats?.expenseValues.orEmpty()
    S07Metric.INCOME -> stats?.incomeValues.orEmpty()
    S07Metric.COUNT -> stats?.countValues.orEmpty()
}

/** 累计序列：第 i 个点 = 前 i+1 个桶之和（累计支出折线）。 */
internal fun s07Cumulative(values: List<Float>): List<Float> {
    var sum = 0f
    return values.map { value ->
        sum += value
        sum
    }
}

/** 累计净值：逐点累计（收入 − 支出），全部档的「历年累计净值」折线。 */
internal fun s07CumulativeNet(income: List<Float>, expense: List<Float>): List<Float> {
    val size = maxOf(income.size, expense.size)
    var sum = 0f
    return (0 until size).map { index ->
        sum += (income.getOrNull(index) ?: 0f) - (expense.getOrNull(index) ?: 0f)
        sum
    }
}

/** 排行条一行：[fraction] 是条宽占比（按本组金额最大值归一，1 = 最长）。 */
internal data class S07RankRow(val name: String, val amount: Double, val fraction: Float)

/**
 * 分类排行（Top N）：金额降序取前 [limit] 个，条宽按**本组最大值**归一。
 *
 * 归一按本组最大值而不是总额：排行条回答「谁比谁多」，按总额归一时第一根也只有
 * 35% 长（购物 862 / 2468），条形长度浪费一半，看起来像图表坏了。
 */
internal fun s07RankRows(categories: List<CategoryAmount>, limit: Int = YEAR_TOP_CATEGORY_LIMIT): List<S07RankRow> {
    val rows = categories.take(limit)
    val max = rows.maxOfOrNull { it.amount }?.takeIf { it > 0.0 } ?: 0.0
    return rows.map { row ->
        S07RankRow(row.name, row.amount, if (max > 0.0) (row.amount / max).toFloat().coerceIn(0f, 1f) else 0f)
    }
}

/** 占比百分数（0..100，四舍五入；分母 ≤0 给 0，避免除零与 NaN 文案）。 */
internal fun s07SharePercent(amount: Double, total: Double): Int =
    if (total > 0.0) ((amount / total) * 100).roundToLong().toInt().coerceIn(0, 100) else 0
