package com.bsfeng.monitor.finance.ui

// 来源：s07 增量（分类下钻 + 主图全屏 + 本月对比）；
// 职责：s07 主图卡里的三件「可复用小块」——筛选 chip 行、全屏按钮、主图本体（含下月同期虚线）。
// 为什么单独成文件：这三块被五档主图共用，塞回 FinanceStatsPeriodCards 会让「卡片外壳」与
// 「图怎么画」互相牵着改；这里只管「主图里到底画什么」。

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.ui.components.CHART_X_TICKS_MAX
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFullscreenState
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade

/**
 * 全屏按钮的组件级标识（s12a 组件锚点口径，与页面锚点 s07-fullscreen-{unit} 分层：
 * 页面锚点由调用点挂在按钮外层，组件标识挂在内部图标上，两者不互相顶掉）。
 */
internal const val S07_COMPONENT_FULLSCREEN_TAG: String = "chart.fullscreen"

/** 筛选 chip 的锚点（每档一个字面量，运行时拼接的对账脚本认不出）。 */
internal fun s07FilterTagOf(unit: FinancePeriod): Modifier = when (unit) {
    FinancePeriod.DAY -> Modifier.testTag("s07-filter-day")
    FinancePeriod.WEEK -> Modifier.testTag("s07-filter-week")
    FinancePeriod.MONTH -> Modifier.testTag("s07-filter-month")
    FinancePeriod.YEAR -> Modifier.testTag("s07-filter-year")
    FinancePeriod.ALL -> Modifier.testTag("s07-filter-all")
}

/**
 * 上月同期虚线的锚点（s07-compare-month，只在真有对比数据时挂）。
 *
 * 写成条件分支而不是运行时拼串：对账脚本只认字面量 / 可追踪常量。
 */
internal fun s07CompareTagOf(active: Boolean): Modifier =
    if (active) Modifier.testTag("s07-compare-month") else Modifier

/** 全屏按钮锚点（每档一个字面量）。 */
internal fun s07FullscreenTagOf(unit: FinancePeriod): Modifier = when (unit) {
    FinancePeriod.DAY -> Modifier.testTag("s07-fullscreen-day")
    FinancePeriod.WEEK -> Modifier.testTag("s07-fullscreen-week")
    FinancePeriod.MONTH -> Modifier.testTag("s07-fullscreen-month")
    FinancePeriod.YEAR -> Modifier.testTag("s07-fullscreen-year")
    FinancePeriod.ALL -> Modifier.testTag("s07-fullscreen-all")
}

/**
 * 「只看 X」筛选 chip（原型 .s07-filterbar > .s07-filterchip）：选中分类后出现在主图卡头下方，点一下清除。
 *
 * 两层两个锚点：外层是本档筛选条（s07-filter-{unit}），chip 自身是 s07-filter-clear ——
 * 原型也是这个结构（filterbar 用 data-od-id=day/week/…，里面的 chip 用 data-filter-clear）。
 * 芯片本身 44dp 触达；读屏名写全（「只看购物，双击清除筛选」），不只念「购物 ×」。
 */
@Composable
internal fun S07FilterChip(
    category: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val shape = RoundedCornerShape(t.radiusPill)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .height(t.tapMin)
                .clip(shape)
                .background(t.fgFade(7))
                .border(1.dp, t.fgFade(24), shape)
                .testTag("s07-filter-clear")
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    haptic(HapticTone.LIGHT)
                    onClear()
                }
                .padding(horizontal = t.space3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.space1),
        ) {
            Text(
                "只看 " + category,
                style = MaterialTheme.typography.labelMedium,
                color = t.fg,
                maxLines = 1,
            )
            Icon(
                Icons.Filled.Close,
                contentDescription = "清除「只看" + category + "」筛选",
                tint = t.fg2,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}


/** 卡头的全屏按钮（原型 .icon-btn.s07-fsbtn）：44dp 触达 + LIGHT 触觉。 */
@Composable
internal fun S07FullscreenButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val shape = RoundedCornerShape(t.radiusPill)
    Box(
        modifier = modifier
            .size(t.tapMin)
            .clip(shape)
            .background(t.fgFade(5))
            .border(1.dp, t.borderSoft, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptic(HapticTone.LIGHT)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Outlined.OpenInFull,
            contentDescription = contentDescription,
            tint = t.fg2,
            // 组件级标识挂内部子节点：页面锚点（s07-fullscreen-{unit}）留在外层 Box 上。
            // 走常量而不是字面量：锚点账本只收页面锚点，组件标识在代码里集中一处，也不进「自增」判定。
            modifier = Modifier.size(t.space5).testTag(S07_COMPONENT_FULLSCREEN_TAG),
        )
    }
}

/**
 * 主图本体：柱 / 折线 + 可选的上月同期虚线。
 *
 * 分类下钻时换成该分类的逐桶趋势（折线，x 轴直接取桶标签 —— 与主图同构，不另造轴）；
 * 未筛选时画本档指标柱图。两条路径共用同一套锚点与读数回调，卡片外壳不用分叉。
 *
 * @param onSelectIndex 点 / 拖动到的桶（读数与明细都由调用方渲染）
 */
@Composable
internal fun S07MainChart(
    unit: FinancePeriod,
    stats: PeriodStats?,
    metric: S07Metric,
    values: List<Float>,
    labels: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    a11yLabel: String,
    modifier: Modifier = Modifier,
    xTickStep: Int? = null,
    xLabelMax: Int = CHART_X_TICKS_MAX,
    /** 分类下钻的趋势桶；null = 还没取到（结合 [filterActive] 区分「未筛选」与「筛选但没数据」）。 */
    categoryTrend: List<PeriodBucket>? = null,
    categoryTrendLoading: Boolean = false,
    /**
     * 是否处于筛选态。必须由调用方显式给：只看 [categoryTrend] 是否为空分不出
     * 「没筛选」和「筛了但趋势还没到」—— 后者画普通柱图会让卡头的「只看 X」chip 与图形自相矛盾。
     */
    filterActive: Boolean = false,
    /** 上月同期（仅本月档）：长度与 [values] 对齐才画虚线。 */
    previousMonth: List<Float>? = null,
    height: Dp? = null,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val filtered = filterActive || categoryTrend != null
    // 下钻时横轴用趋势桶自己的标签（与主图同构），否则沿用主图标签
    val trendLabels = categoryTrend?.map { it.label }.orEmpty()
    val trendValues = categoryTrend?.map { it.expense.toFloat() }.orEmpty()
    StatsChartBox(
        label = a11yLabel,
        modifier = modifier.chartKeyNav(selectedIndex, if (filtered) trendValues.size else values.size, onSelectIndex),
    ) {
        if (filtered) {
            if (categoryTrendLoading || categoryTrend == null) {
                // 取数中 / 本档还没取到：给一行说明而不是一条贴基线的 0 折线
                // （0 线会被读成「这类没花钱」；画普通柱图又与卡头的「只看 X」chip 矛盾）
                Text(
                    if (categoryTrendLoading) "正在读取该分类的逐桶趋势…" else "本档正在取该分类的逐桶趋势…",
                    style = MaterialTheme.typography.bodySmall,
                    color = t.meta,
                    modifier = Modifier.fillMaxWidth().padding(vertical = t.space5),
                )
            } else {
                ChartFrame(
                    values = trendValues,
                    xLabels = trendLabels,
                    kind = ChartFrameKind.Line,
                    title = "",
                    unit = "",
                    yTicks = 2,
                    yLabelRows = 2,
                    valueLabels = ChartValueLabels.None,
                    compactAxis = true,
                    height = height,
                    xTickStep = xTickStep,
                    xLabelMax = xLabelMax,
                    onIndexTap = { index ->
                        haptic(HapticTone.LIGHT)
                        onSelectIndex(index)
                    },
                    onIndexDrag = { index -> onSelectIndex(index) },
                    selectedIndex = selectedIndex.takeIf { it >= 0 },
                )
            }
        } else {
            ChartFrame(
                values = values,
                xLabels = labels,
                kind = ChartFrameKind.Bars,
                title = "",
                unit = "",
                valueLabels = ChartValueLabels.Peak,
                // 窄空间口径：刻度与柱顶直标一起走「¥1.2万」（页面装配了 LocalChartCompactFormat）
                compactAxis = true,
                height = height,
                xTickStep = xTickStep,
                xLabelMax = xLabelMax,
                onIndexTap = { index ->
                    haptic(HapticTone.LIGHT)
                    onSelectIndex(index)
                },
                // 拖动连续读数：横向拖过多少桶就回调多少个桶（纵向仍交给外层滚动）
                onIndexDrag = { index -> onSelectIndex(index) },
                selectedIndex = selectedIndex.takeIf { it >= 0 },
                referenceSeries = previousMonth,
            )
        }
    }
}

/**
 * 五档主图卡的统一入口：把「卡片锚点 / 指标锚点」按档传成字面量，并注入下钻、全屏与对比参考。
 *
 * 为什么包一层而不是在五个分支里重复传参：五个调用点只有锚点、X 轴抽稀与横轴覆盖三处不同，
 * 其余参数（下钻趋势、全屏状态、上月同期）每档都要一样；各写一遍必然漏掉某一档。
 *
 * @param chartTag 卡片锚点（s07-chart-{unit}，字面量由调用点给，对账脚本要认得出）
 * @param metricTag 指标分段锚点（s07-metric-{unit}）
 */
@Composable
internal fun MainChartCardFor(
    unit: FinancePeriod,
    stats: PeriodStats?,
    today: java.time.LocalDate,
    note: String,
    a11yBase: String,
    labelsFallback: List<String>,
    chartTag: String,
    metricTag: String,
    metric: S07Metric,
    onMetricChange: (S07Metric) -> Unit,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    trend: List<PeriodBucket>?,
    trendLoading: Boolean,
    fullscreen: ChartFullscreenState?,
    previousMonth: PeriodStats?,
    xTickStep: Int? = null,
    xLabelMax: Int = CHART_X_TICKS_MAX,
    labelsOverride: List<String>? = null,
) {
    FinanceStatsMetricBarChartCard(
        unit = unit,
        stats = stats,
        today = today,
        note = note,
        a11yBase = a11yBase,
        labelsFallback = labelsFallback,
        modifier = Modifier.testTag(chartTag),
        metricModifier = Modifier.testTag(metricTag),
        xTickStep = xTickStep,
        xLabelMax = xLabelMax,
        labelsOverride = labelsOverride,
        metric = metric,
        onMetricChange = onMetricChange,
        selectedIndex = selectedIndex,
        onSelectIndex = onSelectIndex,
        selectedCategory = selectedCategory,
        onClearCategory = { onSelectCategory(null) },
        categoryTrend = trend,
        categoryTrendLoading = trendLoading,
        filterActive = selectedCategory != null,
        fullscreen = fullscreen,
        previousMonth = previousMonth,
    )
}