package com.bsfeng.monitor.finance.ui

// 来源：s07 第四轮「Top5 点分类 → 内联趋势小图」（.open-design/impl-notes/s07-period-redesign.md 第四轮 §2.2）；
// 职责：趋势折线的纯派生与文案 —— 逐月 / 逐年金额 → 点（标签 + 金额）、峰值、标题、读屏 / 加载 / 失败 / 空态文案。
// 取数在调用方注入的 suspend 闭包里（ViewModel.categoryMonthlyTotals / categoryYearlyTotals），本文件不碰数据层。

import com.bsfeng.monitor.finance.FinancePeriod

/** 折线的一个点：横轴标签（本年 1..12、全部 4 位年份）+ 该分类这一桶的金额。 */
internal data class S07TrendPoint(val label: String, val value: Double)

/**
 * 趋势取数闭包：(档位, 分类名) → 折线点。
 *
 * 带档位是为了让装配方**只透传一个参数**：本年档整年逐月、全部档逐年，都在同一个闭包里按 unit 分支，
 * 不用给每个档各开一个参数（PaneContent 的两个分支直接传同一个值）。
 */
internal typealias S07TrendSource = suspend (FinancePeriod, String) -> List<S07TrendPoint>

/** 加载中占位：只占一行，不撑高 Top5 卡。 */
internal const val S07_TREND_LOADING: String = "读取中"

/** 取数失败占位：数据层异常向上抛，UI 侧只落这一行，卡片其余部分照常可读。 */
internal const val S07_TREND_ERROR: String = "趋势读取失败"

/** 本年档的 12 个横轴标签：1..12（原型本年档 X 轴不带「月」字，单位写在标题里）。 */
private val S07_TREND_MONTH_LABELS: List<String> = (1..12).map { it.toString() }

/**
 * 逐月金额 → 12 个点（本年档）。
 *
 * 数据层给「分类 → 逐月金额、缺月补 0」，长度取决于区间跨的月数：传整年得 12 个，传别处可能更短。
 * 这里一律补齐到 12 个标签，横轴才不会随区间长度变（长度不变也便于点选与对照）。
 */
internal fun s07TrendPointsOfMonthly(monthly: Map<String, List<Double>>, category: String): List<S07TrendPoint> {
    val values = monthly[category].orEmpty()
    return S07_TREND_MONTH_LABELS.mapIndexed { index, label ->
        S07TrendPoint(label, values.getOrElse(index) { 0.0 })
    }
}

/** 逐年金额 → 点（全部档）：横轴取 pair.first（年份），顺序即数据层的升序。 */
internal fun s07TrendPointsOfYearly(yearly: Map<String, List<Pair<Int, Double>>>, category: String): List<S07TrendPoint> =
    yearly[category].orEmpty().map { (year, amount) -> S07TrendPoint(year.toString(), amount) }

/** 峰值点：第一个最大值（与柱图「只标峰值」同口径）；全 0 / 空列表返回 null，图上不标。 */
internal fun s07TrendPeak(points: List<S07TrendPoint>): S07TrendPoint? =
    points.maxByOrNull { it.value }?.takeIf { it.value > 0.0 }

/** 内联趋势只服务本年 / 全部两档（Top5 卡只在这两档出现；别的档复用卡片也不展开）。 */
internal fun s07TrendSupported(unit: FinancePeriod): Boolean =
    unit == FinancePeriod.YEAR || unit == FinancePeriod.ALL

/** 小图标题：分类 + 本档口径（本年逐月 / 历年逐年），不与卡片提示行重复。 */
internal fun s07TrendTitle(unit: FinancePeriod, category: String): String =
    if (unit == FinancePeriod.ALL) category + " · 历年逐年支出" else category + " · 本年逐月支出"

/** 峰值文案：「峰值 3 月 ¥1,860」/「峰值 2024 年 ¥12,345」；没有正值返回 null。 */
internal fun s07TrendPeakText(unit: FinancePeriod, points: List<S07TrendPoint>): String? {
    val peak = s07TrendPeak(points) ?: return null
    val suffix = if (unit == FinancePeriod.ALL) " 年" else " 月"
    return "峰值 " + peak.label + suffix + " " + yen(peak.value, 0)
}

/** 空态行：该分类本档没有可画的支出（不给全 0 的平线，与空图兜底同口径）。 */
internal fun s07TrendEmptyText(unit: FinancePeriod): String =
    if (unit == FinancePeriod.ALL) "该分类还没有逐年支出" else "该分类本年还没有支出"

/** 读屏文案：标题里的中点读成逗号，接峰值（没有正值时说暂无支出）。 */
internal fun s07TrendA11y(unit: FinancePeriod, category: String, points: List<S07TrendPoint>): String {
    val head = if (unit == FinancePeriod.ALL) category + "历年逐年支出" else category + "本年逐月支出"
    return head + "，" + (s07TrendPeakText(unit, points) ?: "暂无支出")
}
