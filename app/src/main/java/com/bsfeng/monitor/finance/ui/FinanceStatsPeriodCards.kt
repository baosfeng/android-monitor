package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 第二轮（.open-design/src/screens/s07-统计分析.html:182-259）；
// 职责：主图卡外壳（h2 + fine 副行 + 指标分段 + 图表 + 读数/口径行）、指标分段、指标柱图卡、概况卡。
// 交互状态（指标 / 选中桶 / 选中分类）由 PaneContent 持有：切档重置、不写 ViewModel。

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.CHART_X_TICKS_MAX
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.components.SegmentedControl
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.monitorMonoValue
import java.time.LocalDate

/** 读数 / 选中态的存活时长：1.6s 无操作回到默认口径行（与周卡读数同一口径）。 */
internal const val S07_READOUT_HOLD_MS: Long = 1_600

/** 读数行淡入淡出时长（原型 --dur-state 同档的 120ms）。 */
internal const val S07_READOUT_FADE_MS: Int = 120

/** 概况卡行间距（原型 .s07-statrows 的 gap = --space-2）。 */
private val OVERVIEW_ROW_GAP = 8.dp

/** 概况卡行盒：原型 .s07-srow 的行高 = 17px × normal(1.47) ≈ 25。 */
private val OVERVIEW_ROW_H = 25.dp

/** 卡头副行（原型 .fine = --text-xs 12px）。 */
private val CAPTION_TOP = 2.dp

/**
 * 主图卡外壳：卡头（h2 + fine 副行 + 右侧指标分段或口径）+ 图表 + 底部一行。
 *
 * 底部一行二选一：[readout] 非空时是交互读数，否则是 [note] 口径行 —— 读数只替换这一行，
 * 卡高稳定。锚点落在卡本体（361 宽）：左右 16 的间距必须在 tag 之外。
 *
 * 第四轮：外层若给了明细槽（[LocalS07BucketDetail]，只有本档主图卡会给），读数行下方再展开
 * 该桶最多 5 笔交易；读数清除时槽位归空，明细一并收起。
 */
@Composable
internal fun FinanceStatsMainCard(
    title: String,
    note: String,
    modifier: Modifier = Modifier,
    caption: String = "",
    meta: String = "",
    readout: String? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    chart: @Composable () -> Unit,
) {
    val t = LocalDesignTokens.current
    // 第四轮：读数行下方展开该桶的明细（PaneContent 只在本档主图卡外层给槽位）
    val detailSlot = LocalS07BucketDetail.current?.takeIf { readout != null && it.visible }
    AppCard(
        modifier = Modifier.padding(top = t.space3).padding(horizontal = t.space4).then(modifier),
        padding = t.space4 + 1.dp,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = t.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (caption.isNotEmpty()) {
                    Text(
                        caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = t.muted,
                        maxLines = 1,
                        modifier = Modifier.padding(top = CAPTION_TOP),
                    )
                }
            }
            if (headerTrailing != null) {
                Spacer(Modifier.width(t.space2))
                headerTrailing()
            } else if (meta.isNotEmpty()) {
                Spacer(Modifier.width(t.space2))
                Text(meta, style = MaterialTheme.typography.bodySmall, color = t.meta, maxLines = 1)
            }
        }
        Spacer(Modifier.height(t.space2))
        chart()
        Spacer(Modifier.height(t.space2))
        // 读数行出现/消失走 120ms 淡入淡出（不新增层，卡高稳定）
        Crossfade(targetState = readout, animationSpec = tween(S07_READOUT_FADE_MS), label = "s07Readout") { current ->
            Text(
                current ?: note,
                style = MaterialTheme.typography.bodySmall,
                color = if (current != null) t.fg else t.meta,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // 明细跟着读数行走：读数 1.6s 清除后整块不再组合，卡高随之收回
        if (detailSlot != null) {
            S07BucketDetailBlock(detail = detailSlot, modifier = Modifier.padding(top = t.space1))
        }
    }
}

/** 图表区的焦点壳：整块可聚焦 + 键盘焦点环 + 一句读屏名；交互（点 / 方向键）由 [modifier] 注入。 */
@Composable
internal fun StatsChartBox(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val t = LocalDesignTokens.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .focusable()
            .keyboardFocusRing(RoundedCornerShape(t.radiusMd))
            .semantics(mergeDescendants = true) { contentDescription = label },
        content = content,
    )
}

/**
 * 指标分段（支出 / 收入 / 笔数）：复用公共 [SegmentedControl]（44dp 触达、键盘 ← →、
 * 选中态语义内建），锚点 s07-metric-{unit} 由调用点传入。
 */
@Composable
internal fun FinanceStatsMetricBar(
    metric: S07Metric,
    onSelect: (S07Metric) -> Unit,
    modifier: Modifier = Modifier,
) {
    SegmentedControl(
        options = S07_METRIC_LABELS,
        selectedIndex = metric.ordinal,
        onSelect = { index -> onSelect(s07MetricAt(index)) },
        // 卡头里的紧凑块：三段各约 56dp，不与标题抢宽
        modifier = modifier.width(168.dp),
    )
}

/**
 * 指标柱图卡（今日逐时 / 本月逐日 / 历年逐年共用）。
 *
 * 交互：点柱 → 卡底换成该桶读数（1.6s 自动清除）；← → 移动选中桶；卡头分段切指标
 * （支出 / 收入 / 笔数，柱高与峰值直标随指标变）。
 */
@Composable
internal fun FinanceStatsMetricBarChartCard(
    unit: FinancePeriod,
    stats: PeriodStats?,
    today: LocalDate,
    note: String,
    a11yBase: String,
    labelsFallback: List<String>,
    modifier: Modifier = Modifier,
    metricModifier: Modifier = Modifier,
    xTickStep: Int? = null,
    xLabelMax: Int = CHART_X_TICKS_MAX,
    /** 横轴文案覆盖（今日档固定 0..23 单字，数据层给的是两位「00..23」）。 */
    labelsOverride: List<String>? = null,
    /** 指标（页面级按档记忆）与共享选中桶（主图 ↔ 图 2，-1 = 无）。 */
    metric: S07Metric,
    onMetricChange: (S07Metric) -> Unit,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
) {
    val haptic = rememberHaptic()
    val labels = labelsOverride ?: stats?.labels?.takeIf { it.isNotEmpty() } ?: labelsFallback
    val values = s07MetricValues(stats, metric).takeIf { it.isNotEmpty() } ?: List(labels.size) { 0f }
    val readout = stats?.buckets?.getOrNull(selectedIndex)?.let { bucket -> s07BarReadout(unit, bucket, metric) }
    // 支出档没有正值可画（全退款）时，空白绘图区会被读成「图表坏了」：换成一句说明
    val shownNote = when {
        // 全退款（支出档没有正值可画）→ 说明行
        metric == S07Metric.EXPENSE && values.none { it > 0f } -> s07EmptyChartNote(stats)
        // 收入 / 笔数档每笔都有桶，图注不能再说「退款不画柱」
        else -> s07NoteForMetric(note, metric)
    }
    val a11y = if (readout != null) a11yBase + "，" + readout else a11yBase
    FinanceStatsMainCard(
        title = s07MainTitle(unit, metric),
        note = shownNote,
        modifier = modifier,
        caption = s07MainCaption(unit, stats, today, metric),
        readout = readout,
        headerTrailing = {
            FinanceStatsMetricBar(metric = metric, onSelect = onMetricChange, modifier = metricModifier)
        },
    ) {
        StatsChartBox(
            label = a11y,
            modifier = Modifier.chartKeyNav(selectedIndex, values.size, onSelectIndex),
        ) {
            ChartFrame(
                values = values,
                xLabels = labels,
                kind = ChartFrameKind.Bars,
                title = "",
                unit = "",
                valueLabels = ChartValueLabels.Peak,
                xTickStep = xTickStep,
                xLabelMax = xLabelMax,
                onIndexTap = { index ->
                    haptic(HapticTone.LIGHT)
                    onSelectIndex(index)
                },
                selectedIndex = selectedIndex.takeIf { it >= 0 },
            )
        }
    }
}

/** 图表键盘：← → 移动选中桶（首末不回绕），Enter 无额外动作；与周卡 / 热力卡同一口径。 */
internal fun Modifier.chartKeyNav(selected: Int, size: Int, onSelect: (Int) -> Unit): Modifier =
    this.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || size <= 0) return@onPreviewKeyEvent false
        val step = when (event.key) {
            Key.DirectionLeft -> -1
            Key.DirectionRight -> 1
            else -> 0
        }
        if (step == 0) {
            if (event.key == Key.Enter || event.key == Key.NumPadEnter) true else false
        } else {
            val current = if (selected < 0) 0 else selected
            val next = (current + step).coerceIn(0, size - 1)
            // 到边界时停在原地：收起已选中的桶只由「点同一柱」触发，方向键不能把它关掉
            if (next != selected) onSelect(next)
            true
        }
    }

/** 概况卡：标题 + 三行「标签 … 数值」（行内容见 s07StatsRows；支出类走 expense-text）。 */
@Composable
internal fun FinanceStatsOverviewCard(
    title: String,
    rows: List<S07StatsRow>,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    Box(
        Modifier
            .padding(top = t.space3)
            .then(modifier)
            .fillMaxWidth()
            .focusable()
            .keyboardFocusRing(RoundedCornerShape(t.radiusLg))
            .semantics(mergeDescendants = true) {
                contentDescription = title + "，" + rows.joinToString("，") { it.label + " " + it.value }
            },
    ) {
        AppCard(modifier = Modifier.padding(horizontal = t.space4), padding = t.space4 + 1.dp) {
            StatsCardTitleRow(title, "支出口径")
            Spacer(Modifier.height(t.space2))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OVERVIEW_ROW_GAP)) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(OVERVIEW_ROW_H),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(row.label, style = MaterialTheme.typography.bodySmall, color = t.meta, maxLines = 1)
                        Text(
                            row.value,
                            style = monitorMonoValue,
                            color = if (row.expense) t.expenseText else t.fg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}