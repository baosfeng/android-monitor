package com.bsfeng.monitor.finance

// 来源：s07 分类下钻（点分类看该分类自己的逐桶趋势）；职责：趋势分桶的纯计算 —— 粒度、格子网格、铺满。
// 不碰数据库：SQL 在 FinanceTrendService，键表达式与这里的格子 key 必须同源，改一处必须同步另一处。

import com.bsfeng.monitor.finance.model.PeriodBucket
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/**
 * 分类趋势的分桶粒度。
 *
 * 与五档（[FinancePeriod]）的映射见 [ofPeriod]：今日看小时、本周 / 本月看日、本年看月、全部看年 ——
 * 与 s07 主图的分桶同构，分类折线才能与主图逐根对齐（而不是另起一套 x 轴）。
 *
 * @param key 稳定标识（缓存键 / 日志用），不随文案变化
 */
enum class TrendGranularity(val key: String) {
    HOUR("hour"),
    DAY("day"),
    MONTH("month"),
    YEAR("year"),
    ;

    companion object {

        /** 反查（缓存键里带粒度字符串时用）；未知返回 null，不猜一个粒度出来。 */
        fun ofKey(key: String): TrendGranularity? = entries.firstOrNull { it.key == key }

        /** 五档 → 粒度（s07 分类折线与主图同构的唯一映射点）。 */
        fun ofPeriod(period: FinancePeriod): TrendGranularity = when (period) {
            FinancePeriod.DAY -> HOUR
            FinancePeriod.WEEK, FinancePeriod.MONTH -> DAY
            FinancePeriod.YEAR -> MONTH
            FinancePeriod.ALL -> YEAR
        }
    }
}

/**
 * 分桶网格的一格：SQL 分组键 [key] → x 轴标签 [label]。
 *
 * key 与 label 分开是因为两者口径不同：日粒度按完整日期分组（跨月不撞车），但同一个月的区间
 * 标签要写成日号（与浏览月主图的 "1".."31" 同构）。
 */
internal data class TrendCell(val key: String, val label: String)

/**
 * 分类趋势的桶网格：把 fromDate..toDate 按粒度铺成定长序列。
 *
 * 为什么要铺满而不是只返回有数据的桶：与五档一致 —— 稀疏结果会让图表 x 轴塌陷，
 * 用户看不出「这几天没花钱」和「这几天不存在」的区别。
 */
internal object FinanceTrendGrid {

    /** hour 粒度的桶数（一天 24 个小时，与五档 day 档同数）。 */
    const val HOURS: Int = 24

    /**
     * 网格：粒度决定格子数量与标签。
     *
     * - hour：固定 24 格 "00".."23"（区间只是一天，小时轴与日期无关）；
     * - day：逐日，同月区间标签写日号（"1".."31"），跨月区间写 MM-dd（否则两个 "05" 撞车）；
     * - month：逐月 "yyyy-MM"；year：逐年 "yyyy"。
     *
     * 日期解析不出来、或 fromDate > toDate 时返回空列表 —— 调用方据此得到空结果，
     * 不猜一个区间出来（与 [FinancePeriodRange.monthDates] 同一条口径）。
     */
    fun of(granularity: TrendGranularity, fromDate: String, toDate: String): List<TrendCell> =
        when (granularity) {
            TrendGranularity.HOUR -> (0 until HOURS).map { hour ->
                val label = String.format(Locale.CHINA, "%02d", hour)
                TrendCell(key = label, label = label)
            }
            TrendGranularity.DAY -> dayCells(fromDate, toDate)
            TrendGranularity.MONTH -> monthCells(fromDate, toDate)
            TrendGranularity.YEAR -> yearCells(fromDate, toDate)
        }

    /** 把「SQL 键 → 桶」铺到网格上；缺的格子给 0 桶，标签统一用网格的（不信任 SQL 侧文案）。 */
    fun fill(cells: List<TrendCell>, rows: Map<String, PeriodBucket>): List<PeriodBucket> =
        cells.map { cell ->
            val row = rows[cell.key]
            if (row == null) PeriodBucket(label = cell.label) else row.copy(label = cell.label)
        }

    private fun dayCells(fromDate: String, toDate: String): List<TrendCell> {
        val from = parseDate(fromDate) ?: return emptyList()
        val to = parseDate(toDate) ?: return emptyList()
        if (from > to) return emptyList()
        val sameMonth = from.year == to.year && from.monthValue == to.monthValue
        val cells = mutableListOf<TrendCell>()
        var current = from
        while (current <= to) {
            val date = current.toString()
            cells += TrendCell(
                key = date,
                label = if (sameMonth) current.dayOfMonth.toString() else date.substring(5),
            )
            current = current.plusDays(1)
        }
        return cells
    }

    private fun monthCells(fromDate: String, toDate: String): List<TrendCell> {
        val from = parseDate(fromDate) ?: return emptyList()
        val to = parseDate(toDate) ?: return emptyList()
        if (from > to) return emptyList()
        val cells = mutableListOf<TrendCell>()
        var current = YearMonth.of(from.year, from.monthValue)
        val last = YearMonth.of(to.year, to.monthValue)
        while (current <= last) {
            val label = current.toString()
            cells += TrendCell(key = label, label = label)
            current = current.plusMonths(1)
        }
        return cells
    }

    private fun yearCells(fromDate: String, toDate: String): List<TrendCell> {
        val from = parseDate(fromDate) ?: return emptyList()
        val to = parseDate(toDate) ?: return emptyList()
        if (from > to) return emptyList()
        return (from.year..to.year).map { year ->
            val label = year.toString()
            TrendCell(key = label, label = label)
        }
    }

    private fun parseDate(value: String): LocalDate? =
        runCatching { LocalDate.parse(value.trim()) }.getOrNull()
}
