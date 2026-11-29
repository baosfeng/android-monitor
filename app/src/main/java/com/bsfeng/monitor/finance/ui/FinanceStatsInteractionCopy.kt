package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 第二轮（.open-design/src/screens/s07-统计分析.html 的 .s07-readout 行与卡头文案）；
// 职责：**交互相关文案**的纯派生 —— 点柱 / 点折线 / 点排行 / 点图例后的读数行，以及主图卡头副行、
// 图 2 标题口径、分类排行标题、Top 5 提示行。口径：读数只替换卡底口径行（1.6s 自动清除），
// 不展开交易明细、不跨维度换算。

import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import java.time.LocalDate

/** 2026-10-08 → 8（读数里的「8 日」；去掉前导零，与原型「12 日」同一写法）。 */
internal fun s07DayNumberOf(isoDate: String): String {
    val day = isoDate.split("-").getOrNull(2)?.toIntOrNull() ?: return isoDate
    return day.toString()
}

/** 横轴单位（读数里跟在该桶标签后面的字）：12 时 / 18 日 / 7 月 / 2026 年。 */
internal fun s07AxisSuffix(unit: FinancePeriod): String = when (unit) {
    FinancePeriod.DAY -> "时"
    FinancePeriod.WEEK, FinancePeriod.MONTH -> "日"
    FinancePeriod.YEAR -> "月"
    FinancePeriod.ALL -> "年"
}

/** 读数里的指标值：金额「¥86」、笔数「3 笔」。 */
internal fun s07MetricValueText(metric: S07Metric, bucket: PeriodBucket): String = when (metric) {
    S07Metric.EXPENSE -> yen(bucket.expense, 0)
    S07Metric.INCOME -> yen(bucket.income, 0)
    S07Metric.COUNT -> formatCount(bucket.count) + " 笔"
}

/**
 * 单指标柱图的读数（今日 / 本月 / 历年）：原型「12 时 · 支出 ¥86 · 1 笔」。
 *
 * 金额指标后面再补一句笔数（同一桶的 count）；笔数指标本身就是笔数，不再重复。
 */
internal fun s07BarReadout(unit: FinancePeriod, bucket: PeriodBucket, metric: S07Metric): String {
    val head = bucket.label + " " + s07AxisSuffix(unit)
    // 笔数指标本身就是笔数：不再写「笔数 3 笔」，只给「12 时 · 3 笔」
    if (metric == S07Metric.COUNT) return head + " · " + formatCount(bucket.count) + " 笔"
    val metricText = s07MetricLabelOf(metric) + " " + s07MetricValueText(metric, bucket)
    return head + " · " + metricText + " · " + formatCount(bucket.count) + " 笔"
}

/** 指标名（读数用；与分段文案同源）。 */
internal fun s07MetricLabelOf(metric: S07Metric): String = metric.label

/** 本周分组柱的读数：原型「18 日 · 支出 ¥268 · 收入 ¥1,200 · 3 笔」。 */
internal fun s07WeekReadout(label: String, bucket: PeriodBucket): String =
    label + " 日 · 支出 " + yen(bucket.expense, 0) + " · 收入 " + yen(bucket.income, 0) +
        " · " + formatCount(bucket.count) + " 笔"

/** 本年双线 / 笔数折线的读数：原型「7 月 · 支出 ¥2,856 · 收入 ¥3,000 · 34 笔」。 */
internal fun s07YearReadout(label: String, bucket: PeriodBucket): String =
    label + " 月 · 支出 " + yen(bucket.expense, 0) + " · 收入 " + yen(bucket.income, 0) +
        " · " + formatCount(bucket.count) + " 笔"

/**
 * 累计折线的读数：原型「至 18 日 · 累计支出 ¥2,468」/「至 2026 年 · 累计净值 ¥33,820」。
 *
 * [net] 为 true 时是「累计净值」（累计收入 − 支出），全部档用。
 */
internal fun s07CumulativeReadout(unit: FinancePeriod, label: String, value: Float, net: Boolean): String {
    val head = "至 " + label + " " + s07AxisSuffix(unit)
    val name = if (net) "累计净值" else "累计支出"
    return head + " · " + name + " " + yen(value.toDouble(), 0)
}

/** 图例点选高亮的读数：原型「已高亮 购物 ¥862（35%）· 其余分片 40% 不透明」。 */
internal fun s07RingReadout(name: String, amount: Double, total: Double): String =
    "已高亮 " + name + " " + yen(amount, 0) + "（" + s07SharePercent(amount, total) + "%）· 其余分片 40% 不透明"

/** 排行条点选后的读数：原型「购物 · 支出 ¥86 · 占比 32%」。 */
internal fun s07RankReadout(name: String, amount: Double, total: Double): String =
    name + " · 支出 " + yen(amount, 0) + " · 占比 " + s07SharePercent(amount, total) + "%"

/** Top 5 点分类后的读数：原型「已选 购物 ¥4,862（26%）」。 */
internal fun s07TopSelectReadout(name: String, amount: Double, total: Double): String =
    "已选 " + name + " " + yen(amount, 0) + "（" + s07SharePercent(amount, total) + "%）"


// ========== 第二轮：卡头副行 / 图 2 / 排行 / Top 提示（纯文案） ==========

/**
 * 主图卡头副行（原型的 p.fine）：支出/收入/笔数三档在标题下写口径，本周档没有（口径在右上 meta）。
 *
 * 单位跟指标走：切到「笔数」时写「单位 笔」，不留在「单位 ¥」（Y 轴这时是笔数）。
 */
internal fun s07MainCaption(unit: FinancePeriod, stats: PeriodStats?, today: LocalDate, metric: S07Metric): String {
    val unitText = if (metric == S07Metric.COUNT) "笔" else "¥"
    return when (unit) {
        FinancePeriod.WEEK -> ""
        FinancePeriod.MONTH -> "逐日 · 未到期按 0 计"
        FinancePeriod.DAY -> "0–23 时 · 单位 " + unitText
        FinancePeriod.YEAR -> {
            val lastMonth = parseDateOrNull(stats?.toDate)?.monthValue ?: today.monthValue
            "1–" + lastMonth + " 月 · 单位 " + unitText
        }
        FinancePeriod.ALL -> "逐年 · 单位 " + unitText
    }
}

/**
 * 分类下钻的图注（筛选态替代 [s07MainNote]）。
 *
 * 为什么必须分流：筛选态主图画的是「该分类逐桶趋势折线」，**没有**上月同期虚线；
 * 沿用未筛选的图注会出现「文字写虚线、图上没有虚线」（真机实测发现）。
 *
 * 文案形态对齐原型 .s07-fplot 的读数行：「只看 购物 · 合计 ¥862 · 峰值 18 日 ¥96」。
 * 全 0 趋势时只写合计，不写「峰值 —」（没有峰值的图不该出现一个占位峰值）。
 */
internal fun s07FilterNote(unit: FinancePeriod, category: String, trend: List<PeriodBucket>?): String {
    val head = "只看 " + category + " · 合计 " + yen(trend?.sumOf { it.expense } ?: 0.0, 0)
    val peak = trend?.maxByOrNull { it.expense }
    if (peak == null || peak.expense <= 0.0) return head
    return head + " · 峰值 " + peak.label + " " + s07AxisSuffix(unit) + " " + yen(peak.expense, 0)
}

/** 图 2 的标题（累计支出折线；全部档是累计净值折线）。 */
internal fun s07ExtraTitle(unit: FinancePeriod): String = when (unit) {
    FinancePeriod.WEEK -> "本周累计支出"
    FinancePeriod.MONTH -> "本月累计支出"
    FinancePeriod.YEAR -> "本年累计支出"
    FinancePeriod.ALL -> "历年累计净值"
    FinancePeriod.DAY -> ""
}

/** 图 2 的右上口径。 */
internal fun s07ExtraMeta(unit: FinancePeriod): String =
    if (unit == FinancePeriod.ALL) "累计收入 − 支出 · 单位 ¥" else "累计 · 单位 ¥"

/** 分类排行卡标题（今日 / 本月两档）。 */
internal fun s07RankTitle(unit: FinancePeriod): String = when (unit) {
    FinancePeriod.DAY -> "今日分类排行"
    FinancePeriod.MONTH -> "本月分类排行"
    else -> unit.label + "分类排行"
}

/** 分类排行的右上口径：今日报本日分类总数，本月报排序口径。 */
internal fun s07RankMeta(unit: FinancePeriod, categoryCount: Int): String = when (unit) {
    FinancePeriod.DAY -> "Top 5 · 本日 " + categoryCount + " 类"
    else -> "按金额降序"
}

/** Top 5 卡的提示行：点分类做什么 + 其余分类的余量合计（原型「点分类看月度趋势 · 其余 12 类合计 ¥4,696」）。 */
internal fun s07TopHint(unit: FinancePeriod, rest: String?): String {
    val head = when (unit) {
        FinancePeriod.ALL -> "点分类看该类逐年支出"
        else -> "点分类看月度趋势"
    }
    return if (rest == null) head else head + " · " + rest
}

/** 图例卡默认行：点图例做什么（选中后换成读数）。 */
internal fun s07RingHint(): String = "点图例高亮该分类"

/** 排行卡默认行：点排行做什么（选中后换成读数）。 */
internal fun s07RankHint(): String = "点排行看单类占比"

/** 累计折线卡默认行：点折线做什么（选中后换成读数）。 */
internal fun s07CumulativeHint(net: Boolean): String =
    if (net) "点折线看累计净值" else "点折线看累计支出"