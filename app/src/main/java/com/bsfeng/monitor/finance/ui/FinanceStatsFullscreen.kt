package com.bsfeng.monitor.finance.ui

// 来源：s07 增量「主图全屏」（页面内浮窗最大化，不是系统 Fullscreen API）；
// 职责：把「当前档主图 + 读数」放进 ChartFullscreenHost 面板里重画 —— 图形与卡片完全同源。
// 为什么单独成文件：FinanceStatsScreen 已经回收了筛选 / 对比 / 全屏三块状态，浮窗装配再放回去会顶到行数上限。

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.ui.components.CHART_X_TICKS_MAX
import com.bsfeng.monitor.ui.components.ChartFullscreenHost
import com.bsfeng.monitor.ui.components.ChartFullscreenState
import com.bsfeng.monitor.ui.theme.LocalDesignTokens

/**
 * s07 主图全屏（锚点 s07-fullscreen 面板 / s07-fullscreen-close 关闭键）。
 *
 * 面板里重画的是**同一份** stats / 指标 / 下钻趋势：用户在浮窗里拖动的读数与卡片里一致，
 * 不会出现「放大后数字变了」。绘图区按面板剩余高度撑满（不是沿用卡片的固定高度：
 * 那样面板下半部会空出一大片，等于没放大）。
 *
 * @param categoryTrend 当前选中分类的逐桶趋势（null = 未筛选）
 * @param previousMonth 上月同期序列（仅本月档；null = 不画虚线）
 */
@Composable
internal fun S07FullscreenHost(
    state: ChartFullscreenState,
    unit: FinancePeriod,
    stats: PeriodStats?,
    metric: S07Metric,
    selectedBucket: Int,
    onSelectBucket: (Int) -> Unit,
    a11yLabel: String,
    selectedCategory: String?,
    categoryTrend: List<PeriodBucket>?,
    categoryTrendLoading: Boolean,
    previousMonth: List<Float>?,
) {
    val t = LocalDesignTokens.current
    val filtered = selectedCategory != null
    // 全屏读数行：与卡片底那一行同源（选中桶的读数）；筛选态读的是该分类趋势桶
    val readout = if (filtered) {
        categoryTrend?.getOrNull(selectedBucket)?.let { bucket ->
            s07BarReadout(unit, bucket, S07Metric.EXPENSE)
        }
    } else {
        stats?.buckets?.getOrNull(selectedBucket)?.let { bucket -> s07BarReadout(unit, bucket, metric) }
    }
    ChartFullscreenHost(
        state = state,
        // 筛选态标题跟卡片一致（「{分类} 逐桶趋势」），否则全屏里看不出在看哪一类
        title = if (filtered) selectedCategory + " 逐桶趋势" else s07MainTitle(unit, metric),
        closeTag = "s07-fullscreen-close",
        panelTag = "s07-fullscreen",
    ) {
        Column(Modifier.fillMaxWidth().weight(1f)) {
            // 图表撑满面板剩余高度（真机实测：固定 2×chartH 会让面板下半部空出一大片，等于没放大）。
            // BoxWithConstraints 拿到的是「面板高 − 标题行 − padding − 读数行」的实际可用高度；
            // 关掉浮窗就回到卡片自己的 chartH —— 高度不进任何状态，所以不会残留。
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                S07MainChart(
                    unit = unit,
                    stats = stats,
                    metric = metric,
                    // 图形数据与卡片完全同源（同一份 stats + 同一个指标）
                    values = s07MetricValues(stats, metric),
                    labels = s07MetricLabels(unit, stats),
                    selectedIndex = selectedBucket,
                    onSelectIndex = onSelectBucket,
                    a11yLabel = a11yLabel,
                    // 占满约束给的高度：柱 / 折线自己按 fillMaxWidth 重算间距与点距
                    height = maxHeight,
                    xTickStep = s07MetricXTickStep(unit),
                    xLabelMax = if (unit == FinancePeriod.ALL) PERIOD_ALL_X_LABEL_MAX else CHART_X_TICKS_MAX,
                    categoryTrend = categoryTrend,
                    categoryTrendLoading = categoryTrendLoading,
                    filterActive = selectedCategory != null,
                    previousMonth = previousMonth,
                )
            }
            if (readout != null) {
                Text(
                    readout,
                    style = MaterialTheme.typography.bodySmall,
                    color = t.fg,
                    modifier = Modifier.fillMaxWidth().padding(top = t.space2),
                )
            }
        }
    }
}

/**
 * 主图的横轴文案（与卡片内同源）：今日档固定 0..23 单字，本月档 1..31，其余取数据层标签。
 *
 * 抽成函数而不是在浮窗里重写：浮窗与卡片写两套标签，迟早出现「卡片 0 时、浮窗 00 时」。
 */
internal fun s07MetricLabels(unit: FinancePeriod, stats: PeriodStats?): List<String> = when (unit) {
    FinancePeriod.DAY -> DAY_HOUR_LABELS
    FinancePeriod.MONTH -> stats?.labels?.takeIf { it.isNotEmpty() } ?: MONTH_DAY_LABELS
    else -> stats?.labels.orEmpty()
}

/** 主图的 X 轴抽稀步长（与卡片内同源）：今日 6、本月 5，其余走通用抽稀。 */
internal fun s07MetricXTickStep(unit: FinancePeriod): Int? = when (unit) {
    FinancePeriod.DAY -> DAY_X_TICK_STEP
    FinancePeriod.MONTH -> MONTH_X_TICK_STEP
    else -> null
}