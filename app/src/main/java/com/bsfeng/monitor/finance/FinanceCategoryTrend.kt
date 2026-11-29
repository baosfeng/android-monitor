package com.bsfeng.monitor.finance

// 来源：s07 第四轮「点柱展开明细 / Top5 分类趋势」数据层；职责：区间明细上限、月网格与一级归并的纯逻辑（可 JVM 单测）。
// SQL 在 FinanceTransactionDao，这里不碰数据库。

import java.time.LocalDate
import java.time.YearMonth

/**
 * 区间明细与分类趋势的纯逻辑：月份网格、分类一级归并、明细条数上限。
 *
 * 为什么抽成独立对象：三个新 API 的「含两端区间 / 逐月对齐 / 二级归一级」都要逐条断言，
 * 放在 DAO 里只能靠 Robolectric 跑真库验证，慢且难定位。
 */
internal object FinanceCategoryTrend {

    /** 区间明细上限：点柱明细最多展开 5 笔，调用方传再大也只取 200 条。 */
    const val MAX_RANGE_TRANSACTIONS: Int = 200

    /** 明细条数落到 1..[MAX_RANGE_TRANSACTIONS]：0 / 负数按 1 处理，绝不退化成「不限条数」。 */
    fun clampLimit(limit: Int): Int = limit.coerceIn(1, MAX_RANGE_TRANSACTIONS)

    /**
     * 区间跨到的月份（含两端月，yyyy-MM 升序）。
     *
     * 首末月只统计落在区间内的部分，不扩到整月 —— 否则「今天」起的区间会把月初那几天也算进来。
     * 日期不是 yyyy-MM-dd 或 fromDate > toDate 时返回空列表，调用方据此得到「每个分类 → 空列表」。
     */
    fun monthsOf(fromDate: String, toDate: String): List<String> {
        val from = monthOf(fromDate) ?: return emptyList()
        val to = monthOf(toDate) ?: return emptyList()
        if (from > to) return emptyList()
        val months = mutableListOf<String>()
        var current = from
        while (current <= to) {
            months += current.toString()
            current = current.plusMonths(1)
        }
        return months
    }

    /**
     * 逐月金额：键 = 请求的分类（一级名），值长度 = [months] 长度（无数据的月记 0.0）。
     *
     * @param sums 月 → 库里原始分类名 → 金额（SQL 结果；二级名尚未归并）
     */
    fun monthlyTotals(
        months: List<String>,
        categories: List<String>,
        tree: CategoryTree,
        sums: Map<String, Map<String, Double>>,
    ): Map<String, List<Double>> {
        val tops = topLevelKeys(categories, tree)
        if (tops.isEmpty()) return emptyMap()
        val folded = foldToTopLevel(months, tree, sums)
        return tops.associateWith { top -> months.map { folded[it]?.get(top) ?: 0.0 } }
    }

    /**
     * 逐年金额：键 = 请求的分类（一级名），值是 (年份, 金额) 升序序列。
     *
     * 年份轴取**库内 type=0 数据出现过的年份**（升序、缺年补 0），所以某个分类某年没花钱也有 0 点，
     * 折线不会因为缺项而断成两截；空库时每个分类得到空列表。
     *
     * @param sums 年 → 库里原始分类名 → 金额（SQL 结果；二级名尚未归并）
     */
    fun yearlyTotals(
        categories: List<String>,
        tree: CategoryTree,
        sums: Map<Int, Map<String, Double>>,
    ): Map<String, List<Pair<Int, Double>>> {
        val tops = topLevelKeys(categories, tree)
        if (tops.isEmpty()) return emptyMap()
        val years = sums.keys.sorted()
        val folded = foldToTopLevel(years, tree, sums)
        return tops.associateWith { top -> years.map { year -> year to (folded[year]?.get(top) ?: 0.0) } }
    }

    /**
     * 请求的分类名 → 一级名（去掉空白与重复，**保留调用方顺序**）。
     *
     * 传一级名得到自己、传二级名得到父级：调用方拿二级名来问也不会得到一份空数据。
     */
    fun topLevelKeys(categories: List<String>, tree: CategoryTree): List<String> =
        categories.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { tree.topLevelNameOf(it) }
            .distinct()
            .toList()

    /** 把「桶 → 原始分类名 → 金额」折成「桶 → 一级名 → 金额」；只保留 [buckets] 里的桶。 */
    private fun <K> foldToTopLevel(
        buckets: List<K>,
        tree: CategoryTree,
        sums: Map<K, Map<String, Double>>,
    ): Map<K, Map<String, Double>> {
        val keep = buckets.toHashSet()
        val folded = mutableMapOf<K, MutableMap<String, Double>>()
        for ((bucket, rows) in sums) {
            if (bucket !in keep) continue
            val byTop = folded.getOrPut(bucket) { mutableMapOf() }
            for ((name, amount) in rows) {
                val top = tree.topLevelNameOf(name)
                byTop[top] = (byTop[top] ?: 0.0) + amount
            }
        }
        return folded
    }

    /** yyyy-MM-dd → 所在月；格式不对返回 null（不猜日期）。 */
    private fun monthOf(date: String): YearMonth? =
        runCatching { YearMonth.from(LocalDate.parse(date.trim())) }.getOrNull()
}
