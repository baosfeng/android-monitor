package com.bsfeng.monitor.ui

// 来源：s01 概览三档改造（原型 s01-今日概览.html 的 s01-pane-today / -7d / -30d）；
// 职责：三档各自的内容顺序 —— KPI 四卡 → 主图（可下钻 / 全屏 / 读数）→ 累计卡 / 行程 → 类型构成环。
// 卡片外壳与交互在 overview/OverviewPeriodCards.kt（三档共用一份，避免三档手感不一致）。

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartFullscreenState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import com.bsfeng.monitor.ui.device.DeviceUsageQuickButton
import com.bsfeng.monitor.ui.hoursMinutes
import com.bsfeng.monitor.ui.thousands
import com.bsfeng.monitor.ui.overview.OverviewCumulativeCard
import com.bsfeng.monitor.ui.overview.OverviewPeriodChartCard
import com.bsfeng.monitor.ui.overview.OverviewRingCard
import com.bsfeng.monitor.ui.overview.S01_CHART_READOUT_HOLD_MS
import com.bsfeng.monitor.ui.overview.recordTypeLabelOf
import com.bsfeng.monitor.ui.overview.rememberPeriodDrillSeries
import com.bsfeng.monitor.ui.overview.period.CategoryCount
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodSeries
import com.bsfeng.monitor.ui.overview.period.PeriodStats
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NavigateNext
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.live.LiveEventRow
import com.bsfeng.monitor.ui.live.CardHead
import com.bsfeng.monitor.ui.live.MetaText
import com.bsfeng.monitor.ui.overview.PeriodIconAction
import kotlinx.coroutines.delay

/**
 * 一档的渲染上下文：数据 + 当前时刻 + 交互状态。
 *
 * 三档 pane 只差「用哪条序列、几个桶」，交互（下钻 / 全屏 / 读数）必须共用同一份状态 ——
 * 各档自己 remember 会导致切档后读数与选中分类莫名残留。
 */
internal class S01PaneContext(
    val period: OverviewPeriod,
    val stats: PeriodStats<RecordType>,
    val now: Long,
    val selectedCategory: RecordType?,
    val onSelectCategory: (RecordType?) -> Unit,
    val fullscreen: ChartFullscreenState,
    /** 本档支出（财务口径，与事件序列不同源，见 OverviewState 的 today/week/monthExpense）。 */
    val expense: Double,
    val income: Double,
)

/** 今日档（锚点 s01-pane-today）：24 小时桶 + 今日行程 + 最近事件 + 快捷入口。 */
internal fun LazyListScope.todayPaneS01(
    ctx: S01PaneContext,
    state: OverviewState,
    onOpenLive: () -> Unit,
    onOpenFinance: () -> Unit,
    onOpenTrip: () -> Unit,
    onOpenLiveEvent: (Record) -> Unit,
    onHaptic: () -> Unit,
    onOpenDevice: () -> Unit = {},
) {
    kpiItemsS01(ctx)
    chartItemsS01(
        ctx = ctx,
        title = "今日逐时事件量",
        caption = "0–23 时 · 单位 条 · 横向拖动可跨桶读数",
        chartTag = "s01-chart24h",
        fsTag = "s01-chart24h-fs",
        filterBarTag = "s01-chart24h-filterbar",
        filterClearTag = "s01-chart24h-filter-clear",
        barTag = "s01-chart24h-bar",
        readoutTag = "s01-chart24h-readout",
        xTickStep = 6,
        headerTag = "s01-chart24h-head",
        plotWrapperTag = "s01-chart24h-area",
        heatValues = ctx.stats.events.values(),
        metaText = peakMetaOf(ctx.stats.events),
    )
    item(key = "card-trip") {
        TripCardS01(
            timeline = state.trip,
            dayStart = state.tripDayStart,
            dayEnd = state.lastUpdatedAt,
            onClick = onOpenTrip,
        )
    }
    ringItemsS01(ctx, ringTag = "s01-ring", legendTag = "s01-ring-legend", readoutTag = "s01-ring-readout")
    item(key = "card-recent") { RecentCardS01(state, onOpenLive, onOpenLiveEvent, onHaptic) }
    item(key = "quick") { QuickActionsS01(state, onOpenLive, onOpenFinance, onOpenDevice) }
}

/** 近 7 天档（锚点 s01-pane-7d）：7 个日桶 + 累计曲线 + 类型环 + 跳过最多。 */
internal fun LazyListScope.weekPaneS01(ctx: S01PaneContext, topSkipped: List<TypeSlice>) {
    kpiItemsS01(ctx)
    chartItemsS01(
        ctx = ctx,
        title = "近 7 天每日事件量",
        caption = "单位 条 · 横向拖动可跨桶读数",
        chartTag = "s01-chart7d",
        fsTag = "s01-chart7d-fs",
        filterBarTag = "s01-chart7d-filterbar",
        filterClearTag = "s01-chart7d-filter-clear",
        barTag = "s01-chart7d-bar",
        readoutTag = "s01-chart7d-readout",
    )
    cumulativeItemsS01(
        ctx = ctx,
        cumulative = true,
        kind = ChartFrameKind.Area,
        title = "近 7 天累计事件",
        caption = "从首日起累计 · 单位 条 · 横向拖动可跨桶读数",
        chartTag = "s01-cum7d",
        fsTag = "s01-cum7d-fs",
        plotTag = "s01-cum7d-line",
        readoutTag = "s01-cum7d-readout",
    )
    ringItemsS01(ctx, ringTag = "s01-ring7d", legendTag = "s01-ring7d-legend", readoutTag = "s01-ring7d-readout")
    item(key = "top7d") { TopSkippedCardS01(topSkipped) }
}

/** 近 30 天档（锚点 s01-pane-30d）：30 个日桶 + 每日事件量柱 + 类型环。 */
internal fun LazyListScope.monthPaneS01(ctx: S01PaneContext) {
    kpiItemsS01(ctx)
    chartItemsS01(
        ctx = ctx,
        title = "近 30 天每日事件量",
        caption = "单位 条 · 横向拖动可跨桶读数",
        chartTag = "s01-chart30d",
        fsTag = "s01-chart30d-fs",
        filterBarTag = "s01-chart30d-filterbar",
        filterClearTag = "s01-chart30d-filter-clear",
        barTag = "s01-chart30d-line",
        readoutTag = "s01-chart30d-readout",
        kind = ChartFrameKind.Area,
    )
    // 标题是「累计」，图与读数就必须真的是累计（上一轮刚因「文案说虚线、图上没虚线」返工过）：
    // 这里 cumulative = true（逐日前缀求和）+ 面积图，读数走 periodCumulativeReadoutOf
    cumulativeItemsS01(
        ctx = ctx,
        cumulative = true,
        kind = ChartFrameKind.Area,
        title = "近 30 天累计事件",
        caption = "从首日起累计 · 单位 条 · 横向拖动可跨桶读数",
        chartTag = "s01-cum30d",
        fsTag = "s01-cum30d-fs",
        plotTag = "s01-cum30d-bar",
        readoutTag = "s01-cum30d-readout",
    )
    ringItemsS01(ctx, ringTag = "s01-ring30d", legendTag = "s01-ring30d-legend", readoutTag = "s01-ring30d-readout")
}
/** KPI 四卡（三档同结构，只有数字与本档合计不同）：事件 / 活跃 / 跳过广告 / 支出。 */
private fun LazyListScope.kpiItemsS01(ctx: S01PaneContext) {
    val events = ctx.stats.events
    val minutes = ctx.stats.activeMinutes
    val skips = ctx.stats.skips
    item(key = "kpi") {
        val t = LocalDesignTokens.current
        Column(
            Modifier.fillMaxWidth().testTag(kpiRowTagOf(ctx.period)).testTag(paneTagOf(ctx.period)),
            verticalArrangement = Arrangement.spacedBy(t.space2),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.space2)) {
                StaticKpiCard(
                    label = "事件",
                    unit = "条",
                    value = thousands(events.total.toInt()),
                    delta = peakWithLabelText(events),
                    deltaTone = DeltaTone.MUTED,
                    modifier = Modifier.weight(1f).testTag(kpiTagOf(ctx.period, MetricSlot.EVENTS)),
                )
                StaticKpiCard(
                    label = "活跃",
                    value = hoursMinutes(minutes.total.toLong()),
                    delta = peakWithLabelText(minutes),
                    deltaTone = DeltaTone.MUTED,
                    modifier = Modifier.weight(1f).testTag(kpiTagOf(ctx.period, MetricSlot.ACTIVE)),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.space2)) {
                StaticKpiCard(
                    label = "跳过广告",
                    unit = "次",
                    value = thousands(skips.total.toInt()),
                    delta = peakWithLabelText(skips),
                    deltaTone = DeltaTone.MUTED,
                    modifier = Modifier.weight(1f).testTag(kpiTagOf(ctx.period, MetricSlot.SKIPS)),
                )
                StaticKpiCard(
                    label = if (ctx.period == OverviewPeriod.TODAY) "今日支出" else "支出",
                    value = "¥" + money(ctx.expense),
                    delta = "收入 ¥" + money(ctx.income) + " · 结余 ¥" + money(ctx.income - ctx.expense),
                    deltaTone = DeltaTone.MUTED,
                    modifier = Modifier.weight(1f).testTag(kpiTagOf(ctx.period, MetricSlot.SPEND)),
                )
            }
        }
    }
}

/** KPI 卡槽（锚点后缀与档位一一对应：s01-kpi-* / s01-k7-* / s01-k30-*）。 */
internal enum class MetricSlot(val suffix: String) {
    EVENTS("events"),
    ACTIVE("active"),
    SKIPS("skip"),
    SPEND("spend"),
}

/** KPI 卡片锚点（三档各一套字面量）。 */
internal fun kpiTagOf(period: OverviewPeriod, slot: MetricSlot): String = when (period) {
    OverviewPeriod.TODAY -> "s01-kpi-" + slot.suffix
    OverviewPeriod.WEEK -> "s01-k7-" + slot.suffix
    OverviewPeriod.MONTH -> "s01-k30-" + slot.suffix
}

/** KPI 容器锚点（s01-kpi / s01-kpi7d / s01-kpi30d）。 */
internal fun kpiRowTagOf(period: OverviewPeriod): String = when (period) {
    OverviewPeriod.TODAY -> "s01-kpi"
    OverviewPeriod.WEEK -> "s01-kpi7d"
    OverviewPeriod.MONTH -> "s01-kpi30d"
}

/**
 * KPI 副行：峰值桶 + 值（不写日均 / 周均这类跨维度派生）。
 *
 * 桶标签统一走 [bucketLabelOf]：小时桶补成「01:00」（只写「01」会被读成 1 号），
 * 值与标签之间用「 · 」分隔 —— 三档同一形态，读起来才不像拼错的句子。
 */
internal fun peakWithLabelText(series: PeriodSeries): String {
    val peak = series.peak ?: return "本档无数据"
    val value = when (series.metric) {
        com.bsfeng.monitor.ui.overview.period.PeriodMetric.ACTIVE_MINUTES -> com.bsfeng.monitor.ui.overview.minutesText(peak.value.toLong())
        else -> peak.value.toInt().toString() + " " + com.bsfeng.monitor.ui.overview.periodUnitOf(series.metric)
    }
    return "峰值 " + bucketLabelOf(series) { peak.label } + " · " + value
}

/**
 * 桶标签的显示形态：小时桶 "01" → "01:00"，日桶 / 月桶 / 年桶原样（已是 MM-dd 这种自解释形态）。
 *
 * 为什么只补小时：日桶标签带 "-" 一眼是日期，小时桶的不带任何分隔符，「01」「23」会被读成日号。
 */
internal fun bucketLabelOf(series: PeriodSeries, label: () -> String): String {
    val raw = label()
    return if (series.granularity == com.bsfeng.monitor.ui.overview.period.BucketGranularity.HOUR) {
        raw + ":00"
    } else {
        raw
    }
}
/** 主图项：可下钻 + 全屏 + 点柱/拖动读数。 */
private fun LazyListScope.chartItemsS01(
    ctx: S01PaneContext,
    title: String,
    caption: String,
    chartTag: String,
    fsTag: String,
    filterBarTag: String,
    filterClearTag: String,
    barTag: String,
    readoutTag: String,
    xTickStep: Int? = null,
    kind: ChartFrameKind = ChartFrameKind.Bars,
    headerTag: String = "",
    plotWrapperTag: String = "",
    heatValues: List<Float>? = null,
    metaText: String = "",
) {
    item(key = "chart") {
        // 下钻序列：选中类型后按「本档 + 该类型」再查一条（与主图同一套桶边界）
        val drillEvents = rememberPeriodDrillSeries(ctx.period, ctx.selectedCategory, ctx.now)
        OverviewPeriodChartCard(
            title = if (ctx.selectedCategory != null) recordTypeLabelOf(ctx.selectedCategory) + " 逐桶趋势" else title,
            caption = caption,
            series = ctx.stats.events,
            chartTag = chartTag,
            fsTag = fsTag,
            filterBarTag = filterBarTag,
            filterClearTag = filterClearTag,
            barTag = barTag,
            readoutTag = readoutTag,
            kind = kind,
            xTickStep = xTickStep,
            fullscreen = ctx.fullscreen,
            filterCategory = ctx.selectedCategory?.let { recordTypeLabelOf(it) },
            onClearFilter = { ctx.onSelectCategory(null) },
            drill = drillEvents,
            headerTag = headerTag,
            plotWrapperTag = plotWrapperTag,
            heatValues = heatValues,
            metaText = metaText,
        )
    }
}

/** 累计 / 每日量卡项（近 7 天累计曲线、近 30 天每日柱）。 */
private fun LazyListScope.cumulativeItemsS01(
    ctx: S01PaneContext,
    cumulative: Boolean,
    kind: ChartFrameKind,
    title: String,
    caption: String,
    chartTag: String,
    fsTag: String,
    plotTag: String,
    readoutTag: String,
) {
    item(key = "cumulative") {
        OverviewCumulativeCard(
            title = title,
            caption = caption,
            series = ctx.stats.events,
            kind = kind,
            cumulative = cumulative,
            chartTag = chartTag,
            fsTag = fsTag,
            plotTag = plotTag,
            readoutTag = readoutTag,
            fullscreen = ctx.fullscreen,
        )
    }
}

/** 类型构成环项：环分片 / 图例点选 → 主图下钻到该类型。 */
private fun LazyListScope.ringItemsS01(
    ctx: S01PaneContext,
    ringTag: String,
    legendTag: String,
    readoutTag: String,
) {
    item(key = "ring") {
        OverviewRingCard(
            title = ctx.period.label + "类型分布",
            caption = "共 " + ctx.stats.events.total.toInt() + " 条",
            slices = ctx.stats.composition.map { TypeSlice(recordTypeLabelOf(it.category), it.count) },
            ringTag = ringTag,
            legendTag = legendTag,
            readoutTag = readoutTag,
            selectedCategory = ctx.selectedCategory?.let { recordTypeLabelOf(it) },
            fullscreen = ctx.fullscreen,
            onSelectCategory = { label: String? ->
                // 环给的是文案，翻回类型枚举：找不到就当作「清除筛选」，不猜一个类型出来
                ctx.onSelectCategory(
                    if (label == null) {
                        null
                    } else {
                        ctx.stats.composition.map { it.category }
                            .firstOrNull { recordTypeLabelOf(it) == label }
                    },
                )
            },
        )
    }
}
/** 「最近事件」卡（今日档）：标题 + 查看全部 + 最多三行。 */
@Composable
internal fun RecentCardS01(
    state: OverviewState,
    onOpenLive: () -> Unit,
    onOpenLiveEvent: (Record) -> Unit,
    onHaptic: () -> Unit,
) {
    val t = LocalDesignTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .testTag("s01-recent")
            .padding(1.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(t.radiusLg))
            .background(t.surface)
            .border(1.dp, t.borderSoft, androidx.compose.foundation.shape.RoundedCornerShape(t.radiusLg))
            .padding(t.space4),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "最近事件",
                style = MaterialTheme.typography.titleMedium,
                color = t.fg,
                modifier = Modifier.weight(1f),
            )
            PeriodIconAction(
                contentDescription = "查看全部事件",
                modifier = Modifier.testTag("s01-recent-all"),
                onClick = { onHaptic(); onOpenLive() },
                icon = androidx.compose.material.icons.Icons.Outlined.NavigateNext,
            )
        }
        Spacer(Modifier.height(t.space3))
        if (state.recentEvents.isEmpty()) {
            MetaText("今天还没有事件")
        } else {
            state.recentEvents.take(RECENT_ROWS).forEachIndexed { index, record ->
                LiveEventRow(
                    record = record,
                    modifier = when (index) {
                        0 -> Modifier.testTag("s01-recent-1")
                        1 -> Modifier.testTag("s01-recent-2")
                        else -> Modifier.testTag("s01-recent-3")
                    },
                    showSeconds = false,
                    onClick = { onHaptic(); onOpenLiveEvent(record) },
                )
            }
        }
    }
}

/** 快捷入口（今日档）：去实时事件流 / 设备使用 / 去记账（本月支出 + 结余）。 */
@Composable
internal fun QuickActionsS01(
    state: OverviewState,
    onOpenLive: () -> Unit,
    onOpenFinance: () -> Unit,
    onOpenDevice: () -> Unit = {},
) {
    val t = LocalDesignTokens.current
    Column(
        Modifier.fillMaxWidth().testTag("s01-quick"),
        verticalArrangement = Arrangement.spacedBy(t.space3),
    ) {
        PrimaryTextButton(
            text = "去实时事件流",
            modifier = Modifier.testTag("s01-quick-live"),
            onClick = onOpenLive,
        )
        // 设备使用（push 屏）：文案带今天的屏幕时长，值由设备使用页自己的读取入口给出
        DeviceUsageQuickButton(
            onClick = onOpenDevice,
            modifier = Modifier.testTag("s01-quick-device"),
        )
        GhostTextButton(
            text = "记账 · 本月支出 ¥" + money(state.monthExpense) +
                " · 结余 ¥" + money(state.monthIncome - state.monthExpense),
            modifier = Modifier.testTag("s01-quick-finance"),
            onClick = onOpenFinance,
        )
    }
}
/** 档位 → RangeSegment 下标（今日 0 / 近 7 天 1 / 近 30 天 2）。 */
internal fun financePeriodIndexOfS01(period: OverviewPeriod): Int = when (period) {
    OverviewPeriod.TODAY -> 0
    OverviewPeriod.WEEK -> 1
    OverviewPeriod.MONTH -> 2
}

/** RangeSegment 下标 → 档位。 */
internal fun overviewPeriodAt(index: Int): OverviewPeriod = when (index) {
    0 -> OverviewPeriod.TODAY
    1 -> OverviewPeriod.WEEK
    else -> OverviewPeriod.MONTH
}

/** 由页面状态组装一档的上下文（支出 / 收入按档取 OverviewState 的对应字段）。 */
internal fun s01PaneContextOf(
    state: OverviewState,
    period: OverviewPeriod,
    now: Long,
    selectedCategory: RecordType?,
    onSelectCategory: (RecordType?) -> Unit,
    fullscreen: ChartFullscreenState,
): S01PaneContext {
    val expense = when (period) {
        OverviewPeriod.TODAY -> state.todayExpense
        OverviewPeriod.WEEK -> state.weekExpense
        OverviewPeriod.MONTH -> state.monthExpense
    }
    val income = when (period) {
        OverviewPeriod.TODAY -> state.todayIncome
        OverviewPeriod.WEEK -> state.weekIncome
        OverviewPeriod.MONTH -> state.monthIncome
    }
    return S01PaneContext(
        period = period,
        stats = state.periodStats.of(period),
        now = now,
        selectedCategory = selectedCategory,
        onSelectCategory = onSelectCategory,
        fullscreen = fullscreen,
        expense = expense,
        income = income,
    )
}

/** 一档的 pane 容器锚点（s01-pane-today / s01-pane-7d / s01-pane-30d）。 */
internal fun paneTagOf(period: OverviewPeriod): String = when (period) {
    OverviewPeriod.TODAY -> "s01-pane-today"
    OverviewPeriod.WEEK -> "s01-pane-7d"
    OverviewPeriod.MONTH -> "s01-pane-30d"
}

/** 主图卡底的口径行：峰值桶 + 值（原型「峰值 09:00 · 54 分钟」，小时桶补 :00）。 */
internal fun peakMetaOf(series: PeriodSeries): String {
    val peak = series.peak ?: return "暂无数据"
    val value = com.bsfeng.monitor.ui.overview.minutesText(peak.value.toLong())
    return "峰值 " + bucketLabelOf(series) { peak.label } + " · " + value
}

/** 「本周跳过最多」卡（锚点 s01-top7d）：前三名应用 + 次数；空态一行说明。 */
@Composable
internal fun TopSkippedCardS01(apps: List<TypeSlice>) {
    val t = LocalDesignTokens.current
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().testTag("s01-top7d"),
    ) {
        com.bsfeng.monitor.ui.components.AppCard {
            CardHead("本周跳过最多", if (apps.isEmpty()) "暂无记录" else "共 " + apps.sumOf { it.count } + " 次")
            Spacer(Modifier.height(t.space3))
            if (apps.isEmpty()) {
                MetaText("本周还没有跳过记录")
            } else {
                apps.take(3).forEach { slice ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = t.space3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        com.bsfeng.monitor.ui.live.TypeIconDot(com.bsfeng.monitor.domain.model.RecordType.APP_USAGE)
                        Spacer(Modifier.width(t.space3))
                        Text(
                            slice.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = t.fg,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            slice.count.toString() + " 次",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            ),
                            color = t.muted,
                        )
                    }
                }
            }
        }
    }
}