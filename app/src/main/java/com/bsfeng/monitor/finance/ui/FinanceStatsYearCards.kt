package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 第二轮（.open-design/src/screens/s07-统计分析.html 的 s07-chart-year / s07-top-*）；
// 职责：本年收支双线卡（指标分段 + 点月读数）与 Top 5 分类卡（点分类选中高亮 + 读数）。
// 数据一律来自 ViewModel 侧的 periodStatsOf / periodBreakdown，本文件只做「怎么摆 / 怎么念」。

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.YEAR_TOP_CATEGORY_LIMIT
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.yearBucketsOf
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.components.DualLineChartFrame
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import kotlinx.coroutines.delay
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
    modifier: Modifier = Modifier,
    metricModifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val buckets = yearBucketsOf(stats)
    val labels = buckets.map { it.label }
    var metric by remember { mutableStateOf(S07Metric.EXPENSE) }
    var selected by remember { mutableIntStateOf(-1) }
    val readout = buckets.getOrNull(selected)?.let { bucket -> s07YearReadout(bucket.label, bucket) }
    LaunchedEffect(selected) {
        if (selected < 0) return@LaunchedEffect
        delay(S07_READOUT_HOLD_MS)
        selected = -1
    }
    val a11y = if (readout != null) a11yBase + "，" + readout else a11yBase
    val expenseColor = if (metric == S07Metric.INCOME) t.expenseText.copy(alpha = YEAR_DIMMED_SERIES_ALPHA) else t.expenseText
    val incomeColor = if (metric == S07Metric.EXPENSE) t.incomeText.copy(alpha = YEAR_DIMMED_SERIES_ALPHA) else t.incomeText

    FinanceStatsMainCard(
        title = s07MainTitle(FinancePeriod.YEAR, metric),
        note = note,
        modifier = modifier,
        caption = s07MainCaption(FinancePeriod.YEAR, stats, today, metric),
        readout = readout,
        headerTrailing = {
            FinanceStatsMetricBar(
                metric = metric,
                onSelect = {
                    metric = it
                    selected = -1
                },
                modifier = metricModifier,
            )
        },
    ) {
        StatsChartBox(
            label = a11y,
            modifier = Modifier.chartKeyNav(selected, buckets.size) { selected = it },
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
                    onIndexTap = { index -> selected = index },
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
                    onIndexTap = { index -> selected = index },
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
 * @param legendModifier 图例锚点（s07-legend-{year|all}）
 */
@Composable
internal fun FinanceStatsTopCategoriesCard(
    categories: List<CategoryAmount>,
    unit: FinancePeriod,
    totalExpense: Double,
    modifier: Modifier = Modifier,
    legendModifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val shown = categories.take(YEAR_TOP_CATEGORY_LIMIT)
    var selected by remember(unit) { mutableStateOf<String?>(null) }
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
                        FinanceLegendRow(
                            label = item.name,
                            value = yen(item.amount, 0),
                            color = categoryColorOf(item.name),
                            selected = item.name == selected,
                            onClick = { selected = if (item.name == selected) null else item.name },
                        )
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