package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 五档重排（.open-design/src/screens/s07-统计分析.html）；
// 职责：五档驱动整页的**文案纯派生** —— 区间行、主图标题与口径、图注、分类构成 / 概况 / Top 卡标题、空态标题。
// 数字派生（概况卡三行 / 峰值 / 覆盖跨度）见 FinanceStatsPeriodMetrics.kt。
// 口径冲突以 .open-design/impl-notes/s07-period-redesign.md 为准（含「每档只出现本档口径」红线）。
// 不含 @Composable：全部可直接 JVM 单测。

import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * 五档逐段锚点（原型 s07-period-{unit}，与 s04-unitbar 同一套「label 即档位」的写法）。
 *
 * 收成常量而不是写在调用点的集合字面量：锚点对账要从实参回溯到字面量（≤3 跳），
 * 写在实参里的 listOf 会断链，五个锚点会全被判成「代码里没有」。
 */
internal val S07_PERIOD_TAGS: List<String> = listOf(
    "s07-period-day",
    "s07-period-week",
    "s07-period-month",
    "s07-period-year",
    "s07-period-all",
)

/** 空态标题按档（原型 s07:347-355 逐字）。 */
internal fun s07PeriodEmptyTitle(unit: FinancePeriod): String = when (unit) {
    FinancePeriod.DAY -> "今天还没有可统计的支出"
    FinancePeriod.WEEK -> "本周还没有可统计的支出"
    FinancePeriod.MONTH -> "本月还没有可统计的支出"
    FinancePeriod.YEAR -> "今年还没有可统计的支出"
    FinancePeriod.ALL -> "还没有可统计的支出"
}

/** 区间行首词（原型 s07-rh b）：今天 / 本周 / 本月 / 今年 / 全部；也用作分类构成卡标题的前缀。 */
internal fun s07RangeHead(unit: FinancePeriod): String = when (unit) {
    FinancePeriod.DAY -> "今天"
    FinancePeriod.WEEK -> "本周"
    FinancePeriod.MONTH -> "本月"
    FinancePeriod.YEAR -> "今年"
    FinancePeriod.ALL -> "全部"
}

/**
 * 区间行文案（锚点 s07-rangehint）。
 *
 * 本月档返回空串：这一档的位置由月份条（s07-monthbar）占着，原型里两者互斥。
 * 该档统计还没取到（stats 为 null / 日期为空）时只给首词，不拿占位符拼出假区间。
 */
internal fun s07RangeHint(unit: FinancePeriod, stats: PeriodStats?, today: LocalDate): String {
    val head = s07RangeHead(unit)
    val parts = when (unit) {
        FinancePeriod.MONTH -> return ""
        FinancePeriod.DAY -> listOf(cnMonthDay(today) + "（" + weekdayCn(today) + "）")
        FinancePeriod.WEEK, FinancePeriod.YEAR -> {
            val from = parseDateOrNull(stats?.fromDate)
            val to = parseDateOrNull(stats?.toDate)
            if (from == null || to == null) return head
            listOf(cnMonthDay(from) + " – " + cnMonthDay(to), daySpan(from, to).toString() + " 天")
        }
        FinancePeriod.ALL -> {
            val from = parseDateOrNull(stats?.fromDate)
            val to = parseDateOrNull(stats?.toDate)
            if (from == null || to == null) return head
            listOf(yearMonthCn(from) + " – " + yearMonthCn(to), s07SpanText(from.toString(), to.toString()))
        }
    }
    return (listOf(head) + parts).joinToString(" · ")
}

/** 主图卡标题（原型五档 h2 逐字）。 */
internal fun s07MainTitle(unit: FinancePeriod, metric: S07Metric = S07Metric.EXPENSE): String = when (unit) {
    FinancePeriod.DAY -> "今日逐时" + metricWord(metric)
    FinancePeriod.WEEK -> "本周每日收支"
    FinancePeriod.MONTH -> "本月每日" + metricWord(metric)
    // 本年双线：支出 / 收入都还是「收支走势」，只有笔数态换成单条笔数折线
    FinancePeriod.YEAR -> if (metric == S07Metric.COUNT) "本年逐月笔数" else "本年收支走势"
    FinancePeriod.ALL -> "历年" + metricWord(metric)
}

/** 指标词：支出 / 收入 / 笔数（本周档不切换，不经过这里）。 */
private fun metricWord(metric: S07Metric): String = when (metric) {
    S07Metric.EXPENSE -> "支出"
    S07Metric.INCOME -> "收入"
    S07Metric.COUNT -> "笔数"
}

/** 主图卡右上口径（原型 meta 逐字）。 */
internal fun s07MainMeta(unit: FinancePeriod, stats: PeriodStats?, today: LocalDate): String = when (unit) {
    FinancePeriod.DAY -> "0–23 时 · 单位 ¥"
    FinancePeriod.WEEK -> "周一 – 周日 · 单位 ¥"
    FinancePeriod.MONTH -> "逐日 · 单位 ¥"
    FinancePeriod.YEAR -> {
        // 本年档的数据只到「今天所在的月」，所以区间写 1–<当前月> 月，不谎报 1–12 月
        val lastMonth = parseDateOrNull(stats?.toDate)?.monthValue ?: today.monthValue
        "1–" + lastMonth + " 月 · 单位 ¥"
    }
    FinancePeriod.ALL -> "逐年 · 单位 ¥"
}

/** 主图的读屏名（原型 svg 的 aria-label：图在屏上是一张纯绘制的图，不给名字读屏只会说「图片」）。 */
internal fun s07MainA11y(unit: FinancePeriod, stats: PeriodStats?, today: LocalDate): String {
    val total = yen(stats?.totalExpense ?: 0.0, 0)
    return when (unit) {
        FinancePeriod.DAY -> "今日 0 到 23 时逐时支出柱，合计 " + total
        FinancePeriod.WEEK -> "本周每日支出与收入分组柱，支出合计 " + total
        FinancePeriod.MONTH -> "本月每日支出柱，合计 " + total
        FinancePeriod.YEAR -> {
            val lastMonth = parseDateOrNull(stats?.toDate)?.monthValue ?: today.monthValue
            "本年 1 到 " + lastMonth + " 月支出与收入双线，支出累计 " + total
        }
        FinancePeriod.ALL -> "历年支出柱，合计 " + total
    }
}

/** 分类构成卡标题（原型：今日 / 本周 / 本月分类构成；年 / 全部档没有环，改 Top 5，见 [s07TopTitle]）。 */
internal fun s07RingTitle(unit: FinancePeriod): String = unit.label + "分类构成"

/** 概况卡标题：档位名 + 概况。 */
internal fun s07StatsTitle(unit: FinancePeriod): String = unit.label + "概况"

/** Top 分类卡标题（原型：本年 Top 5 分类 / 全部 Top 5 分类）。 */
internal fun s07TopTitle(unit: FinancePeriod): String = unit.label + " Top 5 分类"

/**
 * 主图下方图注（原型 meta mt-2）——只解释**本档**口径，不跨维度派生。
 *
 * 今日档优先列当天逐笔（时 · 分类 · 金额，原型文案形态）；当天交易不在屏内数据源时退回分桶说明。
 */
internal fun s07MainNote(
    unit: FinancePeriod,
    stats: PeriodStats?,
    today: LocalDate,
    transactions: List<Transaction>,
): String {
    val base = when (unit) {
        FinancePeriod.DAY -> s07DayNote(stats, transactions, today)
        FinancePeriod.WEEK -> s07WeekNote(stats)
        FinancePeriod.MONTH -> "逐日桶 · 未到期日期按 0 计，不参与最高一天"
        FinancePeriod.YEAR -> s07YearNote(today)
        FinancePeriod.ALL -> s07AllNote(stats, today)
    }
    // 退款是「支出 + 负数金额」：柱 / 线只画正值，负值桶在图上不存在，
    // 不写这一句时「KPI 263 / 柱面 293」会被读成算错（真机验收发现）。
    val refund = s07RefundDeduction(stats)
    // 全负时主图卡已经换成一句「退款抵扣…无正向支出可绘制」的说明（见 s07EmptyChartNote），
    // 图注再重复一遍就是同一句话出现两次（真机验收发现），所以只在「有正值可画」时补差额。
    val hasPositive = stats?.buckets?.any { it.expense > 0.0 } == true
    return when {
        // 全负且不是今日档：主图卡已换成一句说明，再叠一行「支出最高 — / 收入最高 —」只是噪音
        refund != null && !hasPositive && unit != FinancePeriod.DAY -> ""
        refund != null && hasPositive -> base + " · 含退款抵扣 " + yen(refund, 0) + "（不画柱）"
        else -> base
    }
}

/**
 * 本档负值桶（退款抵扣）合计；没有负值返回 null。
 *
 * 口径与支出 SUM 一致：退款行是 type=0 + 负数金额，柱图只画正值，
 * 所以「支出合计」会比柱面可见之和小一个退款额。
 */
internal fun s07RefundDeduction(stats: PeriodStats?): Double? {
    val refund = stats?.buckets?.sumOf { if (it.expense < 0.0) it.expense else 0.0 } ?: 0.0
    return if (refund < 0.0) refund else null
}

/**
 * 主图没有可画的支出时的兜底文案（今天只有退款 / 本档只有收入）。
 *
 * 空白绘图区和「图表坏了」长得一样：全负桶时 ChartFrame 不画柱也不画刻度，
 * 必须换一句说明，让人知道「不是没数据，是这笔支出被退款抵扣了」。
 */
internal fun s07EmptyChartNote(stats: PeriodStats?): String {
    val total = stats?.totalExpense ?: 0.0
    return if (total < 0.0) {
        "本档支出为退款抵扣 " + yen(total, 0) + "，无正向支出可绘制"
    } else {
        "本档没有支出，暂无可绘制的柱"
    }
}

/**
 * 今日逐笔清单（原型「08:00 交通 ¥38 · 12:00 餐饮 ¥86 …」）。
 *
 * transactions 是**浏览月**的交易列表：浏览月不是当前月时今天的账根本不在里面，
 * 返回 null 由 [s07DayNote] 退回分桶口径，不伪造「今天没有支出」。
 * 超过 4 笔时截断并补「等 N 笔」——一屏放不下整天的账，图注只给前四笔。
 */
internal fun s07DayHourListing(transactions: List<Transaction>, today: LocalDate): String? {
    val key = today.toString()
    val rows = transactions
        .filter { it.isExpense && it.date == key }
        .sortedBy { it.dateTime }
    if (rows.isEmpty()) return null
    // 退款行写负数：写成正数时「15:00 餐饮 ¥30」会被读成花了 30，而它其实是退回 30
    val shown = rows.take(DAY_NOTE_MAX_ROWS).joinToString(" · ") { tx ->
        val amount = if (tx.amount < 0.0) "-" + yen(abs(tx.amount), 0) else yen(abs(tx.amount), 0)
        hourOf(tx.dateTime) + " " + tx.categoryName.ifBlank { "未分类" } + " " + amount
    }
    val rest = rows.size - DAY_NOTE_MAX_ROWS
    return if (rest > 0) shown + " · 等 " + rest + " 笔" else shown
}

/** 今日图注兜底：交易列表不在屏内时只讲分桶口径（合计），不编造分类。 */
private fun s07DayNote(stats: PeriodStats?, transactions: List<Transaction>, today: LocalDate): String {
    s07DayHourListing(transactions, today)?.let { return it }
    return "逐时桶 · 合计 " + yen(stats?.totalExpense ?: 0.0, 0)
}

/** 本周图注：支出最高的一天 + 收入单日最高（原型「支出最高 10/18 ¥268 · 收入单日最高 10/18 ¥1,200」）。 */
internal fun s07WeekNote(stats: PeriodStats?): String {
    val monday = parseDateOrNull(stats?.fromDate)
    return "支出最高 " + weekCellText(monday, stats, s07PeakBucket(stats) { it.expense }, expense = true) +
        " · 收入单日最高 " + weekCellText(monday, stats, s07PeakBucket(stats) { it.income }, expense = false)
}

/** 本年图注：未开始的月份 + 当前月截至今天的累计（原型「11–12 月尚未开始；10 月为截至 10/18 的累计」）。 */
internal fun s07YearNote(today: LocalDate): String {
    val parts = mutableListOf<String>()
    val next = today.monthValue + 1
    if (next <= MONTHS_IN_YEAR) {
        // 11 月时只剩 12 一个月，写成「12 月尚未开始」而不是「12–12 月」
        parts += if (next == MONTHS_IN_YEAR) {
            next.toString() + " 月尚未开始"
        } else {
            next.toString() + "–12 月尚未开始"
        }
    }
    parts += today.monthValue.toString() + " 月为截至 " + slashMonthDay(today) + " 的累计"
    return parts.joinToString("；")
}

/** 全部图注：最早一笔的年月 + 末年的口径（今年 = 年内累计）。 */
internal fun s07AllNote(stats: PeriodStats?, today: LocalDate): String {
    val from = parseDateOrNull(stats?.fromDate) ?: return "还没有可统计的支出"
    val to = parseDateOrNull(stats?.toDate) ?: today
    val head = "最早一笔在 " + from.year + " 年 " + from.monthValue + " 月"
    val tail = to.year.toString() + if (to.year == today.year) " 年为年内累计" else " 年为全年"
    return head + " · " + tail
}

/** 周图注一格：「10/18 ¥268」；该序列没有数据时给占位符。 */
private fun weekCellText(
    monday: LocalDate?,
    stats: PeriodStats?,
    bucket: PeriodBucket?,
    expense: Boolean,
): String {
    if (bucket == null || monday == null) return PLACEHOLDER_AMOUNT
    val day = monday.plusDays(s07BucketIndexOf(stats, bucket).toLong())
    val amount = if (expense) bucket.expense else bucket.income
    return slashMonthDay(day) + " " + yen(amount, 0)
}

/** 「10 月 18 日」（原型区间行文案）。 */
internal fun cnMonthDay(date: LocalDate): String = date.monthValue.toString() + " 月 " + date.dayOfMonth + " 日"

/** 「2018 年 3 月」（全部档区间端点的年月）。 */
internal fun yearMonthCn(date: LocalDate): String = date.year.toString() + " 年 " + date.monthValue + " 月"

/** 「10/18」（图注与「最高一天」括号里的短日期）。 */
internal fun slashMonthDay(date: LocalDate): String = date.monthValue.toString() + "/" + date.dayOfMonth

/** 周一..周日（原型「今天 · 10 月 18 日（周日）」）。 */
internal fun weekdayCn(date: LocalDate): String = WEEKDAY_CN[date.dayOfWeek.value - 1]

/** 「08:00」：交易时间戳的小时位；取不到时给占位符。 */
internal fun hourOf(dateTime: String): String {
    val hour = dateTime.substringAfter(' ', "").take(2).toIntOrNull() ?: return "--:--"
    return (if (hour < 10) "0" else "") + hour + ":00"
}

/** 区间天数（含两端，至少 1 天）。 */
internal fun daySpan(from: LocalDate, to: LocalDate): Long =
    ChronoUnit.DAYS.between(from, to).coerceAtLeast(0) + 1

/** 单日图注最多列几笔（原型图注是 4 行）。 */
internal const val DAY_NOTE_MAX_ROWS: Int = 4

private const val MONTHS_IN_YEAR = 12

private val WEEKDAY_CN: List<String> = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
/**
 * 非支出指标下的图注：去掉「含退款抵扣 …（不画柱）」。
 *
 * 退款是「支出 + 负额」，只在支出柱上不画；切到收入 / 笔数时每一笔都有桶，
 * 留着「不画柱」会让用户以为该指标缺数据（真机验收发现）。
 */
internal fun s07NoteForMetric(note: String, metric: S07Metric): String =
    if (metric == S07Metric.EXPENSE) note else note.substringBefore(" · 含退款抵扣")