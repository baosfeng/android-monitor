package com.bsfeng.monitor.ui.overview

// 来源：s01 概览三档改造（原型 s01-今日概览.html 的 s01-pane-today / -7d / -30d）；
// 职责：三档共用的卡片 —— 主图卡（点柱 / 拖动读数 / 全屏 / 分类下钻）、累计卡、构成环卡、全屏面板。
// 为什么单独成文件：三档 pane 只有「用哪条序列」不同，卡片外壳与交互必须同一份（否则三档手感不一致）。

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.CHART_X_TICKS_MAX
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartFullscreenHost
import com.bsfeng.monitor.ui.components.ChartFullscreenState
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.components.RingChart
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.live.CardHead
import com.bsfeng.monitor.ui.live.MetaText
import com.bsfeng.monitor.ui.overview.period.PeriodMetric
import com.bsfeng.monitor.ui.overview.period.BucketGranularity
import com.bsfeng.monitor.ui.overview.period.PeriodSeries
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.categoryDot
import com.bsfeng.monitor.ui.theme.fgFade
import com.bsfeng.monitor.ui.TypeSlice
import com.bsfeng.monitor.ui.theme.monitorMonoBadge
import java.util.Locale

/** 读数行存活时长（与 s07 同一口径：1.6s 无操作回到口径行）。 */
internal const val S01_READOUT_HOLD_MS: Long = 1_600

/** 概览环直径（与 s07 统计页同口径，避免同一种环在两屏不一样大）。 */
internal val S01_RING_SIZE: Dp = 128.dp

/** 概览环线宽。 */
internal val S01_RING_STROKE: Dp = 14.dp

/** 指标的单位字：条 / 分钟 / 次。 */
internal fun periodUnitOf(metric: PeriodMetric): String = when (metric) {
    PeriodMetric.EVENTS -> "条"
    PeriodMetric.ACTIVE_MINUTES -> "分钟"
    PeriodMetric.SKIPS -> "次"
}

/** 读数：`14 日 · 事件 172 条 · 本档峰值`（与原型 .s01-readout 同形态）。 */
internal fun periodReadoutOf(series: PeriodSeries, index: Int): String {
    val bucket = series.buckets.getOrNull(index) ?: return ""
    val isPeak = series.peak?.index == index
    val value = when (series.metric) {
        PeriodMetric.ACTIVE_MINUTES -> minutesText(bucket.value.toLong())
        else -> bucket.value.toInt().toString() + " " + periodUnitOf(series.metric)
    }
    return bucket.label + " · " + series.metric.label + " " + value + if (isPeak) " · 本档峰值" else ""
}

/** 累计读数：`14 日 · 累计 892 条 · 本档合计 892 条`。 */
internal fun periodCumulativeReadoutOf(series: PeriodSeries, index: Int): String {
    val bucket = series.buckets.getOrNull(index) ?: return ""
    val cumulative = series.buckets.take(index + 1).fold(0.0) { acc, b -> acc + b.value.toDouble() }
    val unit = periodUnitOf(series.metric)
    return bucket.label + " · 累计 " + cumulative.toInt() + " " + unit +
        " · 本档合计 " + series.total.toInt() + " " + unit
}

/** 下钻图注：`只看 应用使用 · 合计 356 条 · 峰值 14 日 · 67 条`。 */
internal fun periodFilterNoteOf(series: PeriodSeries, category: String): String {
    val unit = periodUnitOf(series.metric)
    val head = "只看 " + category + " · 合计 " + series.total.toInt() + " " + unit
    series.peak ?: return head
    return head + " · 峰值 " + peakLabelOf(series) + " · " + series.peak!!.value.toInt() + " " + unit
}

/**
 * 峰值桶的显示标签：小时桶补成 `01:00`（只写 `01` 会被读成 1 号），日 / 月 / 年桶原样。
 *
 * 与 [com.bsfeng.monitor.ui.bucketLabelOf] 同一口径；这里留一份是因为 Cards 在 overview 包、
 * pane 在 ui 包，跨包引用会把「一条文案规则」写成两处 import —— 两处都直接调同一个枚举判断。
 */
internal fun peakLabelOf(series: PeriodSeries): String {
    val label = series.peak?.label ?: return ""
    return if (series.granularity == BucketGranularity.HOUR) label + ":00" else label
}

/** 分钟数短写：6h12m / 54m（读数与峰值都用它）。 */
internal fun minutesText(minutes: Long): String {
    if (minutes < 60) return minutes.toString() + "m"
    val h = minutes / 60
    val m = minutes % 60
    return if (m == 0L) h.toString() + "h" else h.toString() + "h" + m.toString() + "m"
}

/** 卡底口径行（未选中时的图注）：合计 + 峰值，不出现日均这类跨维度派生。 */
internal fun cardNoteOf(series: PeriodSeries): String {
    val unit = periodUnitOf(series.metric)
    val total = when (series.metric) {
        PeriodMetric.ACTIVE_MINUTES -> minutesText(series.total.toLong())
        else -> series.total.toInt().toString() + " " + unit
    }
    val peak = series.peak ?: return "合计 " + total
    val peakValue = when (series.metric) {
        PeriodMetric.ACTIVE_MINUTES -> minutesText(peak.value.toLong())
        else -> peak.value.toInt().toString() + " " + unit
    }
    return "合计 " + total + " · 峰值 " + peakLabelOf(series) + " · " + peakValue
}

/**
 * 概览主图卡（三档共用）。
 *
 * 交互与 s07 同一套：点柱 / 横向拖动画出读数（1.6s 自动消失）、卡头全屏按钮；
 * 选中分类后整卡切成「该分类逐桶趋势」并出现可清除的筛选 chip。
 *
 * @param drill 下钻序列（null = 未筛选 / 还没取到）
 */
@Composable
internal fun OverviewPeriodChartCard(
    title: String,
    caption: String,
    series: PeriodSeries,
    chartTag: String,
    fsTag: String,
    filterBarTag: String,
    filterClearTag: String,
    barTag: String,
    readoutTag: String,
    modifier: Modifier = Modifier,
    kind: ChartFrameKind = ChartFrameKind.Bars,
    xTickStep: Int? = null,
    xLabelMax: Int = CHART_X_TICKS_MAX,
    fullscreen: ChartFullscreenState? = null,
    filterCategory: String? = null,
    onClearFilter: () -> Unit = {},
    drill: PeriodSeries? = null,
    /** 卡头锚点（原型 s01-chart24h-head 这类子块锚点）；空串 = 不挂。 */
    headerTag: String = "",
    /** 绘图区外层锚点（原型把 -area 打在 .s01-plot 上）；空串 = 不挂。 */
    plotWrapperTag: String = "",
    /** 热力条数值（原型只有今日档的逐时强度下有）；null = 不画。 */
    heatValues: List<Float>? = null,
    /** 卡底口径行文案（原型 .row-between 的「逐时活跃强度 / 峰值 09:00」）；空串 = 不画。 */
    metaText: String = "",
) {
    val t = LocalDesignTokens.current
    var selected by remember(series.metric, filterCategory) { mutableIntStateOf(-1) }
    val shown = if (filterCategory != null) drill else series
    val readout = shown?.let { s -> if (selected >= 0) periodReadoutOf(s, selected) else null }
    val note = if (filterCategory != null && shown != null) {
        periodFilterNoteOf(shown, filterCategory)
    } else {
        cardNoteOf(series)
    }

    AppCard(modifier = modifier.testTag(chartTag)) {
        PeriodCardHead(title, caption, fsTag, fullscreen, title, headerTag)
        if (filterCategory != null) {
            Spacer(Modifier.height(t.space2))
            PeriodFilterChip(
                category = filterCategory,
                onClear = onClearFilter,
                modifier = Modifier.testTag(filterBarTag),
                chipTag = filterClearTag,
            )
        }
        Spacer(Modifier.height(t.space3))
        if (filterCategory != null && shown == null) {
            // 下钻还没取到：给一行说明，而不是画全量柱（卡头写着「只看 X」、图却是全量会自相矛盾）
            MetaText("正在读取「" + filterCategory + "」的逐桶趋势…")
        } else {
            val target = shown ?: series
            Box(Modifier.fillMaxWidth().then(if (plotWrapperTag.isEmpty()) Modifier else Modifier.testTag(plotWrapperTag))) {
            ChartFrame(
                values = target.values(),
                xLabels = target.buckets.map { it.label },
                kind = if (filterCategory != null) ChartFrameKind.Line else kind,
                title = "",
                unit = "单位 " + periodUnitOf(series.metric),
                valueLabels = if (filterCategory != null) ChartValueLabels.None else ChartValueLabels.Peak,
                compactAxis = true,
                xTickStep = xTickStep,
                xLabelMax = xLabelMax,
                onIndexTap = { selected = it },
                onIndexDrag = { selected = it },
                selectedIndex = selected.takeIf { it >= 0 },
                modifier = Modifier.testTag(barTag),
            )
            }
        }
        if (heatValues != null) {
            Spacer(Modifier.height(t.space3))
            com.bsfeng.monitor.ui.live.HeatStrip(
                values = heatValues,
                modifier = Modifier.testTag("s01-chart24h-heat"),
            )
        }
        if (metaText.isNotEmpty()) {
            Spacer(Modifier.height(t.space2))
            Row(
                Modifier.fillMaxWidth().testTag("s01-chart24h-meta"),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetaText("逐时活跃强度")
                MetaText(metaText)
            }
        }
        Spacer(Modifier.height(t.space2))
        Text(
            readout ?: note,
            style = MaterialTheme.typography.bodySmall,
            color = if (readout != null) t.fg else t.meta,
            modifier = Modifier.fillMaxWidth().testTag(readoutTag),
        )
    }

    if (fullscreen != null) {
        OverviewChartFullscreen(
            state = fullscreen,
            title = title,
            series = shown ?: series,
            kind = if (filterCategory != null) ChartFrameKind.Line else kind,
            selected = selected,
            onSelect = { selected = it },
        )
    }
}

/** 卡头：标题 + 副行 + 右侧全屏按钮（两级布局，标题不被按钮挤窄）。 */
@Composable
private fun PeriodCardHead(
    title: String,
    caption: String,
    fsTag: String,
    fullscreen: ChartFullscreenState?,
    fullscreenTitle: String,
    headerTag: String = "",
) {
    val t = LocalDesignTokens.current
    Row(
        Modifier.fillMaxWidth().then(if (headerTag.isEmpty()) Modifier else Modifier.testTag(headerTag)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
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
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (fullscreen != null) {
            Spacer(Modifier.width(t.space2))
            PeriodIconAction(
                contentDescription = fullscreenTitle + "全屏",
                modifier = Modifier.testTag(fsTag),
                onClick = fullscreen::open,
            )
        }
    }
}

/** 全屏 / 返回类图标动作的组件级标识（s12a 口径，不进页面锚点账本）。 */
internal const val S01_ICON_ACTION_TAG: String = "button.icon"

/** 44dp 圆形图标按钮（全屏 / 关闭共用）。 */
@Composable
internal fun PeriodIconAction(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.OpenInFull,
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
            // 组件级标识（不是页面锚点）：a11y 门禁要求可点元素有稳定标识
            .testTag(S01_ICON_ACTION_TAG)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptic(HapticTone.LIGHT)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = t.fg2, modifier = Modifier.size(t.space5))
    }
}
/** 构成环卡（三档共用）：环 + 可点图例 + 读数行；点分片/图例都触发 [onSelectCategory]。 */
@Composable
internal fun OverviewRingCard(
    title: String,
    caption: String,
    slices: List<TypeSlice>,
    ringTag: String,
    legendTag: String,
    readoutTag: String,
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    modifier: Modifier = Modifier,
    /** 构成环全屏（原型 s01-ring-fs）：把环放大看，图例与读数仍在面板里。 */
    fullscreen: ChartFullscreenState? = null,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val total = slices.sumOf { it.count }
    val pickedIndex = slices.indexOfFirst { it.label == selectedCategory }.takeIf { it >= 0 }
    val colors = slices.indices.map { t.categoryDot(it) }
    val dimmed = if (pickedIndex == null) {
        colors
    } else {
        colors.mapIndexed { i, c -> if (i == pickedIndex) c else c.copy(alpha = 0.4f) }
    }
    val readout = slices.getOrNull(pickedIndex ?: -1)?.let { slice ->
        "已高亮 " + slice.label + " " + slice.count + " 条（" +
            (if (total > 0) slice.count * 100 / total else 0) + "%）"
    }
    AppCard(modifier = modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { CardHead(title, caption) }
            if (fullscreen != null) {
                PeriodIconAction(
                    contentDescription = title + "全屏",
                    modifier = Modifier.testTag("s01-ring-fs"),
                    onClick = fullscreen::open,
                )
            }
        }
        Spacer(Modifier.height(t.space3))
        if (slices.isEmpty()) {
            MetaText("本档还没有类型数据")
            return@AppCard
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            RingChart(
                segments = slices.map { it.count.toFloat() },
                colors = dimmed,
                size = S01_RING_SIZE,
                strokeWidth = S01_RING_STROKE,
                cap = StrokeCap.Butt,
                onSegmentTap = { index ->
                    val slice = slices.getOrNull(index)
                    if (slice != null) {
                        haptic(HapticTone.LIGHT)
                        onSelectCategory(if (slice.label == selectedCategory) null else slice.label)
                    }
                },
                highlightIndex = pickedIndex,
                modifier = Modifier.testTag(ringTag),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(String.format(Locale.US, "%,d", total), style = MaterialTheme.typography.headlineSmall, color = t.fg)
                Text("条", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        Spacer(Modifier.height(t.space3))
        Column(Modifier.fillMaxWidth().testTag(legendTag), verticalArrangement = Arrangement.spacedBy(t.space1)) {
            slices.forEach { slice ->
                val index = slices.indexOf(slice)
                LegendRowS01(
                    label = slice.label,
                    value = slice.count.toString() + " 条",
                    color = colors[index],
                    selected = slice.label == selectedCategory,
                    onClick = {
                        haptic(HapticTone.LIGHT)
                        onSelectCategory(if (slice.label == selectedCategory) null else slice.label)
                    },
                )
            }
        }
        Spacer(Modifier.height(t.space2))
        Text(
            readout ?: "点环上分片或图例可高亮该类型",
            style = MaterialTheme.typography.bodySmall,
            color = if (readout != null) t.fg else t.meta,
            modifier = Modifier.fillMaxWidth().testTag(readoutTag),
        )
    }
}

/** 累计卡（近 7 天累计曲线 / 近 30 天每日事件量柱）：主图 + 读数 + 全屏。 */
@Composable
internal fun OverviewCumulativeCard(
    title: String,
    caption: String,
    series: PeriodSeries,
    kind: ChartFrameKind,
    cumulative: Boolean,
    chartTag: String,
    fsTag: String,
    plotTag: String,
    readoutTag: String,
    modifier: Modifier = Modifier,
    fullscreen: ChartFullscreenState? = null,
) {
    val t = LocalDesignTokens.current
    var selected by remember(series.metric) { mutableIntStateOf(-1) }
    // 累计口径：把每日值前缀求和画曲线（图上看到的就是「到这一天为止」的累计）
    val values = if (cumulative) {
        series.buckets.runningFold(0f) { acc, b -> acc + b.value }.drop(1)
    } else {
        series.values()
    }
    val readout = if (selected >= 0) {
        if (cumulative) periodCumulativeReadoutOf(series, selected) else periodReadoutOf(series, selected)
    } else {
        null
    }
    AppCard(modifier = modifier.testTag(chartTag)) {
        PeriodCardHead(title, caption, fsTag, fullscreen, title)
        Spacer(Modifier.height(t.space3))
        ChartFrame(
            values = values,
            xLabels = series.buckets.map { it.label },
            kind = kind,
            title = "",
            unit = "单位 " + periodUnitOf(series.metric),
            valueLabels = ChartValueLabels.Peak,
            compactAxis = true,
            onIndexTap = { selected = it },
            onIndexDrag = { selected = it },
            selectedIndex = selected.takeIf { it >= 0 },
            modifier = Modifier.testTag(plotTag),
        )
        Spacer(Modifier.height(t.space2))
        Text(
            readout ?: cardNoteOf(series),
            style = MaterialTheme.typography.bodySmall,
            color = if (readout != null) t.fg else t.meta,
            modifier = Modifier.fillMaxWidth().testTag(readoutTag),
        )
    }
    if (fullscreen != null) {
        OverviewChartFullscreen(
            state = fullscreen,
            title = title,
            series = series,
            kind = kind,
            selected = selected,
            onSelect = { selected = it },
        )
    }
}

/** 可点图例行：44dp 触达，选中留底 + 加粗（与 s07 图例同口径）。 */
@Composable
internal fun LegendRowS01(
    label: String,
    value: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(t.radiusMd)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(t.tapMin)
            .clip(shape)
            .background(if (selected) t.fgFade(7) else t.fgFade(0))
            .testTag("row.legend")
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = t.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(t.dotSize).clip(RoundedCornerShape(t.radiusPill)).background(color))
        Spacer(Modifier.width(t.space2))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) t.fg else t.fg2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = monitorMonoBadge.copy(color = if (selected) t.fg else t.meta))
    }
}

/**
 * 构成环的全屏面板：环放大到面板高度的六成、图例与读数保真。
 *
 * 与图表全屏同一载体（ChartFullscreenHost），锚点 s01-fullscreen / s01-fullscreen-close 由载体给。
 */
@Composable
internal fun OverviewRingFullscreen(
    state: ChartFullscreenState,
    title: String,
    slices: List<TypeSlice>,
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
) {
    val t = LocalDesignTokens.current
    val total = slices.sumOf { it.count }
    val colors = slices.indices.map { t.categoryDot(it) }
    val pickedIndex = slices.indexOfFirst { it.label == selectedCategory }.takeIf { it >= 0 }
    ChartFullscreenHost(
        state = state,
        title = title,
        closeTag = "s01-fullscreen-close",
        panelTag = "s01-fullscreen",
    ) {
        Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val side = if (maxWidth < maxHeight) maxWidth else maxHeight
                RingChart(
                    segments = slices.map { it.count.toFloat() },
                    colors = colors,
                    size = side * 0.8f,
                    strokeWidth = S01_RING_STROKE * 1.5f,
                    cap = StrokeCap.Butt,
                    onSegmentTap = { index ->
                        val slice = slices.getOrNull(index)
                        if (slice != null) {
                            onSelectCategory(if (slice.label == selectedCategory) null else slice.label)
                        }
                    },
                    highlightIndex = pickedIndex,
                )
            }
            Text(
                String.format(Locale.US, "%,d", total) + " 条 · 共 " + slices.size + " 类",
                style = MaterialTheme.typography.bodySmall,
                color = t.meta,
                modifier = Modifier.fillMaxWidth().padding(top = t.space2),
            )
        }
    }
}