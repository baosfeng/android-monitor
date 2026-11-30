package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 第二轮（.open-design/src/screens/s07-统计分析.html 的 s07-chart-year / s07-top-*）；
// 职责：本年收支双线卡（指标分段 + 点月读数）与 Top 5 分类卡（点分类选中高亮 + 读数）。
// 数据一律来自 ViewModel 侧的 periodStatsOf / periodBreakdown，本文件只做「怎么摆 / 怎么念」。

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.YEAR_TOP_CATEGORY_LIMIT
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.yearBucketsOf
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFullscreenState
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.components.DualLineChartFrame
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import java.time.LocalDate

/** 年度趋势绘图区高：整图 150 − 单位行 18 − X 轴行 19（原型 svg 显示高 150）。 */
private val YEAR_TREND_PLOT_H = 150.dp - 37.dp

/** 非选中序列的淡化不透明度（原型未选中那条 polyline 是 opacity:.55）。 */
private const val YEAR_DIMMED_SERIES_ALPHA: Float = 0.55f

/**
 * 本年「收支走势」双线卡（锚点 s07-chart-year）。
 *
 * 指标分段（支出 / 收入 / 笔数）：选支出时支出线加重、收入线淡化（原型 stroke-width 2.6 / 1.6 + opacity .55）；
 * 选收入反过来；选笔数时画 12 个月的**笔数折线**（原型只画了支出态，笔数态是实现增量）。
 *
 * 交互：点某月 → 卡底换成「7 月 · 支出 ¥2,856 · 收入 ¥3,000 · 34 笔」，1.6s 清除；← → 移动选中月。
 */
@Composable
internal fun FinanceStatsYearTrendCard(
    stats: PeriodStats?,
    today: LocalDate,
    note: String,
    a11yBase: String,
    /** 指标（页面级按档记忆）与共享选中桶（主图 ↔ 累计折线）。 */
    metric: S07Metric,
    onMetricChange: (S07Metric) -> Unit,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    metricModifier: Modifier = Modifier,
    /** 全屏浮窗状态；非空时卡头出现全屏按钮（锚点 s07-fullscreen-year）。 */
    fullscreen: ChartFullscreenState? = null,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val buckets = yearBucketsOf(stats)
    val labels = buckets.map { it.label }
    val readout = buckets.getOrNull(selectedIndex)?.let { bucket -> s07YearReadout(bucket.label, bucket) }
    val a11y = if (readout != null) a11yBase + "，" + readout else a11yBase
    val expenseColor = if (metric == S07Metric.INCOME) t.expenseText.copy(alpha = YEAR_DIMMED_SERIES_ALPHA) else t.expenseText
    val incomeColor = if (metric == S07Metric.EXPENSE) t.incomeText.copy(alpha = YEAR_DIMMED_SERIES_ALPHA) else t.incomeText

    FinanceStatsMainCard(
        title = s07MainTitle(FinancePeriod.YEAR, metric),
        note = note,
        modifier = modifier,
        caption = s07MainCaption(FinancePeriod.YEAR, stats, today, metric),
        readout = readout,
        headerAction = fullscreen?.let { fs ->
            {
                S07FullscreenButton(
                    onClick = fs::open,
                    contentDescription = s07MainTitle(FinancePeriod.YEAR, metric) + "全屏",
                    modifier = Modifier.s07FullscreenTagOf(FinancePeriod.YEAR),
                )
            }
        },
        headerSecondary = {
            FinanceStatsMetricBar(metric = metric, onSelect = onMetricChange, modifier = metricModifier)
        },
    ) {
        StatsChartBox(
            label = a11y,
            modifier = Modifier.chartKeyNav(selectedIndex, buckets.size, onSelectIndex),
        ) {
            if (metric == S07Metric.COUNT) {
                // 笔数态：原型未画，实现用同口径的单条折线（每月笔数），避免这一档点了没反应
                ChartFrame(
                    values = buckets.map { it.count.toFloat() },
                    xLabels = labels,
                    kind = ChartFrameKind.Line,
                    title = "",
                    unit = "",
                    yTicks = 2,
                    yLabelRows = 2,
                    valueLabels = ChartValueLabels.None,
                    // 笔数折线也必须压缩刻度：年笔数会到四位数，窄卡片放不下
                    compactAxis = true,
                    onIndexTap = { index ->
                        haptic(HapticTone.LIGHT)
                        onSelectIndex(index)
                    },
                    onIndexDrag = { index -> onSelectIndex(index) },
                    selectedIndex = selectedIndex.takeIf { it >= 0 },
                )
            } else {
                DualLineChartFrame(
                    primary = buckets.map { it.expense.toFloat() },
                    secondary = buckets.map { it.income.toFloat() },
                    xLabels = labels,
                    // 原型本年档 X 轴 1..12 全标
                    xTickIndices = if (buckets.size == 12) buckets.indices.toList() else null,
                    primaryColor = expenseColor,
                    secondaryColor = incomeColor,
                    height = YEAR_TREND_PLOT_H,
                    // 本年双线走压缩刻度（¥1.2万）：年累计到六位数，窄卡片必须压
                    compactAxis = true,
                    onIndexTap = { index ->
                        haptic(HapticTone.LIGHT)
                        onSelectIndex(index)
                    },
                    // 拖动连续读数（两条线共用同一个桶）
                    onIndexDrag = { index -> onSelectIndex(index) },
                    selectedIndex = selectedIndex.takeIf { it >= 0 },
                )
            }
        }
    }
}

/**
 * Top 5 分类卡（锚点 s07-top-year / s07-top-all）：一级分类按金额降序最多 5 行。
 *
 * 交互：点某行 → 该行留底加粗、卡底出现「已选 购物 ¥4,862（26%）」，再点恢复；
 * 提示行（点分类看月度趋势 · 其余 N 类合计 ¥X）始终在，读数行只在选中时出现。
 *
 * 第四轮：选中行下方**内联展开**该分类的趋势小图（本年 12 个月 / 全部逐年），再点同一行收起、
 * 点另一行切换；展开与否完全由 [selectedCategory] 决定，小图自己管读取中 / 失败 / 空态三行。
 *
 * @param trendSource 趋势取数闭包（按档注入：本年逐月 / 全部逐年）；null = 小图自己解析 ViewModel 兜底
 *   （PaneContent 现状不改签名也能用；测试注入假数据走这一条）
 * @param legendModifier 图例锚点（s07-legend-{year|all}）
 */
@Composable
internal fun FinanceStatsTopCategoriesCard(
    categories: List<CategoryAmount>,
    unit: FinancePeriod,
    totalExpense: Double,
    /** 与环图例 / 排行共享的选中分类。 */
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    modifier: Modifier = Modifier,
    trendSource: S07TrendSource? = null,
    legendModifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val shown = categories.take(YEAR_TOP_CATEGORY_LIMIT)
    val selected = selectedCategory
    val readout = shown.firstOrNull { it.name == selected }?.let { s07TopSelectReadout(it.name, it.amount, totalExpense) }
    Box(Modifier.padding(top = t.space3).then(modifier).fillMaxWidth()) {
        AppCard(modifier = Modifier.padding(horizontal = t.space4), padding = t.space4 + 1.dp) {
            StatsCardTitleRow(s07TopTitle(unit), "累计")
            Spacer(Modifier.height(t.space2))
            if (shown.isEmpty()) {
                Text("本档还没有可统计的支出分类", style = MaterialTheme.typography.bodySmall, color = t.muted)
            } else {
                Column(legendModifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LEGEND_ROW_GAP)) {
                    shown.forEach { item ->
                        // 行与小图同属一个 item：8dp 行距只出现在分类与分类之间，展开时不会把行和小图拉远
                        Column(Modifier.fillMaxWidth()) {
                            FinanceLegendRow(
                                label = item.name,
                                value = yen(item.amount, 0),
                                color = categoryColorOf(item.name),
                                selected = item.name == selected,
                                onClick = { onSelectCategory(if (item.name == selected) null else item.name) },
                            )
                            val source = trendSource
                            // 不要求显式 source：FinanceStatsCategoryTrend 自己有「就地解析 ViewModel」的 fallback
                            // （PaneContent 两个分支不传 trendSource 时也能展开，真机验收发现过这一格）
                            if (item.name == selected && s07TrendSupported(unit)) {
                                // 第四轮：选中行下方展开趋势小图（锚点 s07-trend-{year|all}，账本由 leader 登记）
                                FinanceStatsCategoryTrend(
                                    category = item.name,
                                    unit = unit,
                                    source = source,
                                    modifier = Modifier.s07TrendAnchorOf(unit),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(t.space3))
            Text(
                s07TopHint(unit, s07TopRestText(categories)),
                style = MaterialTheme.typography.bodySmall,
                color = t.meta,
            )
            if (readout != null) {
                Spacer(Modifier.height(t.space1))
                Text(readout, style = MaterialTheme.typography.bodySmall, color = t.fg)
            }
        }
    }
}