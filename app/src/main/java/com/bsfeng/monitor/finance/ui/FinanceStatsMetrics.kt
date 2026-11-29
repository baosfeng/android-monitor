package com.bsfeng.monitor.finance.ui

// 来源：原 finance/ui/FinanceStatsScreen.kt 的派生常量；职责：统计页共用的小口径 —— 24 小时格数、
// 环与图例的最大分类数、柱图 X 轴的日期标签。
// 五档派生（区间行 / 图注 / 概况卡）见 FinanceStatsPeriodCopy.kt 与 FinanceStatsPeriodMetrics.kt。

/** 24 小时 */
internal const val HOURS = 24

/**
 * 环形图与图例最多展示的分类数。
 *
 * 原型 s07 的图例是 6 行（餐饮/交通/购物/娱乐/居住/医疗）；分类更多时完整清单在分类页，
 * 这里只做概览，多出的分类由概况卡 / Top 卡的口径行交代。
 */
internal const val CATEGORY_LIMIT = 6

/** 日期标签：2026-10-08 → 08（本周柱图的 X 轴日号）。 */
internal fun dayLabelOf(date: String): String = date.takeLast(2)
