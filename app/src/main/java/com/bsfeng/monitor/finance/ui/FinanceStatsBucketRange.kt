package com.bsfeng.monitor.finance.ui

// 来源：s07 第四轮「点柱 / 点节点展开该桶明细」（.open-design/impl-notes/s07-period-redesign.md 第四轮 §2.1）；
// 职责：**纯派生** —— 桶下标 → 该桶的日期区间、明细行文案（时间 · 分类 · 金额）、明细模型。无 @Composable，JVM 可单测。
// 渲染与取数见 FinanceStatsBucketDetailBlock.kt。

import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import java.time.LocalDate
import java.time.YearMonth

/** 明细最多几笔：桶明细只回答「这几笔是什么」，全量在记账列表里。 */
internal const val S07_DETAIL_LIMIT: Int = 5

/** 明细读取失败的一行文案（异常原文只进日志、不上屏）。 */
internal const val S07_DETAIL_FAILED_TEXT: String = "明细读取失败"

/** 分类缺失时的占位（早期导入的账可能没有分类名）。 */
internal const val S07_DETAIL_CATEGORY_FALLBACK: String = "未分类"

/**
 * 桶下标 → 该桶的日期区间（含两端，`yyyy-MM-dd`）；返回 null 表示这个下标没有可查区间。
 *
 * 按档位固定口径，不看分桶金额：今日 / 本周 / 本月是单日（d, d）；本年取选中月的整月
 * `yyyy-MM-01`~月末；全部取选中年的全年 `yyyy-01-01`~`yyyy-12-31`。
 *
 * @param bucketIndex 选中桶下标（负数 = 没有选中）
 * @param stats 本档统计（给区间起点与桶标签；为空时按 [today] 兜底）
 * @param yearMonth 本月档的浏览月（`yyyy-MM`）
 */
internal fun s07BucketDateRange(
    unit: FinancePeriod,
    bucketIndex: Int,
    stats: PeriodStats?,
    yearMonth: String,
    today: LocalDate,
): Pair<String, String>? {
    if (bucketIndex < 0) return null
    val label = stats?.buckets?.getOrNull(bucketIndex)?.label
    return when (unit) {
        FinancePeriod.DAY -> {
            val day = parseDateOrNull(stats?.fromDate) ?: today
            day.toString() to day.toString()
        }
        FinancePeriod.WEEK -> {
            // 周桶标签是「一..日」，日期由周一逐日推出（与 s07WeekDates 同一口径）
            val monday = parseDateOrNull(stats?.fromDate)
                ?: today.minusDays((today.dayOfWeek.value - 1).toLong())
            val day = monday.plusDays(bucketIndex.toLong()).toString()
            day to day
        }
        FinancePeriod.MONTH -> {
            val month = runCatching { YearMonth.parse(yearMonth) }.getOrNull()
                ?: parseDateOrNull(stats?.fromDate)?.let { YearMonth.from(it) }
                ?: return null
            val dayOfMonth = label?.toIntOrNull() ?: (bucketIndex + 1)
            if (dayOfMonth !in 1..month.lengthOfMonth()) return null
            val day = month.atDay(dayOfMonth).toString()
            day to day
        }
        FinancePeriod.YEAR -> {
            val year = parseDateOrNull(stats?.fromDate)?.year ?: today.year
            val monthValue = label?.toIntOrNull() ?: (bucketIndex + 1)
            if (monthValue !in 1..12) return null
            val month = YearMonth.of(year, monthValue)
            month.atDay(1).toString() to month.atEndOfMonth().toString()
        }
        FinancePeriod.ALL -> {
            val year = label?.toIntOrNull() ?: return null
            LocalDate.of(year, 1, 1).toString() to LocalDate.of(year, 12, 31).toString()
        }
    }
}

/** `yyyy-MM-dd HH:mm:ss` → `HH:mm`；取不到时刻返回空串（该行只写分类与金额，不空一列）。 */
internal fun s07DetailTimeText(dateTime: String): String {
    val text = dateTime.trim()
    if (text.length < 16 || text[10] != ' ') return ""
    return text.substring(11, 16)
}

/** 明细金额：`displayAmount`（两位小数 + 千分位）加符号；退款（amount < 0）照显示负号。 */
internal fun s07DetailAmountText(transaction: Transaction): String =
    (if (transaction.amount < 0) "-¥" else "¥") + transaction.displayAmount

/** 明细一行：「18:32 · 餐饮 · ¥38.00」（与读数行同一套 ` · ` 分隔）。 */
internal fun s07DetailRowText(transaction: Transaction): String {
    val category = transaction.categoryName.takeIf { it.isNotBlank() } ?: S07_DETAIL_CATEGORY_FALLBACK
    return listOf(s07DetailTimeText(transaction.dateTime), category, s07DetailAmountText(transaction))
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
}

/** 一档主图的明细：读数行下方展开的 3–5 行「时间 · 分类 · 金额」。 */
internal data class S07BucketDetail(
    val unit: FinancePeriod,
    val rows: List<Transaction> = emptyList(),
    val failed: Boolean = false,
) {
    /** 读取中（既没有行也没失败）时整块不组合：读数行已经说了这一桶有几笔，先给空块会跳一下。 */
    val visible: Boolean get() = failed || rows.isNotEmpty()
}
