package com.bsfeng.monitor.ui

// 从 ui/MainScreen.kt 拆出：实时事件流的「今日活跃强度」热力区块与「今日事件构成」横条组。
// 只接收值与回调，状态仍由 MainScreen 持有。锚点：s02-heatwrap / s02-compose。

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.staggerEnterAt
import com.bsfeng.monitor.ui.components.BarRow
import com.bsfeng.monitor.ui.components.BarRows
import com.bsfeng.monitor.ui.components.HeatBar
import com.bsfeng.monitor.ui.live.CardHead
import com.bsfeng.monitor.ui.live.MetaText
import com.bsfeng.monitor.ui.live.eventComposeRows
import com.bsfeng.monitor.ui.live.peakOf
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.heatHeight
import java.util.Locale
import com.bsfeng.monitor.ui.live.LiveFilter
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.foundation.HapticTone
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.testTag
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFullscreenHost
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.rememberChartFullscreenState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private val EMPTY_TRACK_HEIGHT = 2.dp

/** 原型 .meta 行盒（14 × 1.47）：CJK 自然行盒比它高，说明行要按它取值才不会撑高整块。 */
private val META_LINE = 20.6.dp

/**
 * 热力条实际渲染高度 46.7（不是 token --heat-h 的 44）。
 *
 * 原型 heat 图默认 w=340，而 svg 被 .chart 拉到容器宽 361，等比缩放后 44 × 361/340 = 46.7。
 * 真值按渲染后的盒子取（proto-screens.json 的 s02-heatwrap 高 75.28 = 20.58 + 8 + 46.7）。
 */
private val HEAT_BAR_H = 46.7.dp
private val EMPTY_TRACK_RADIUS = 2.dp
private const val EMPTY_HEAT_TEXT = "暂无数据"

/**
 * 今日活跃强度：标题行（含峰值文案）+ 24 格热力条。热力不可点选、无 tooltip、不可拖选。
 *
 * 无数据时改画 2dp 浅色空轨：HeatBar 在 values 全 0 时 max 兜底为 1f → level=0 → 会画出
 * chart-1 最深的满高柱（设备实证的 P0 假象）。
 */
@Composable
internal fun LiveIntensityPanel(
    hourlyIntensity: List<Float>,
    modifier: Modifier = Modifier,
    /** 档位（今日逐时 / 7 天逐日 / 30 天逐日）：标题、峰值单位与热力格数都跟它走。 */
    period: OverviewPeriod = OverviewPeriod.TODAY,
    /** 当前档的桶标签（与图同源；空 = 小时序号 / 日序号兜底）。 */
    labels: List<String> = emptyList(),
) {
    val t = LocalDesignTokens.current
    val hasIntensity = hourlyIntensity.any { it > 0f }
    val peak = peakOf(hourlyIntensity)
    // 峰值桶标签：今日补 :00（「09:00」），7/30 天用数据层给的 MM-dd（与图的 x 轴同源）
    val peakLabel = labels.getOrNull(peak.first) ?: if (period == OverviewPeriod.TODAY) {
        String.format(Locale.US, "%02d:00", peak.first)
    } else {
        peak.first.toString()
    }
    // 热力编码的是**活跃分钟**，不是事件条数：单位必须走分钟 → 时分，否则会出现「峰值 11-29 · 156 条」
    // 这种把分钟数当条数的假读数（真机验收发现）。
    val peakText = if (hasIntensity) {
        "峰值 " + peakLabel + " · " + periodMinutesText(peak.second.toLong())
    } else {
        EMPTY_HEAT_TEXT
    }
    val title = when (period) {
        OverviewPeriod.TODAY -> "今日活跃强度"
        OverviewPeriod.WEEK -> "近 7 天活跃强度"
        OverviewPeriod.MONTH -> "近 30 天活跃强度"
    }
    // 原型 s02-heatwrap 只有 padding-inline（0 16）：纵向留白由 .mt-2 / 下一块的 mt-3 提供，
    // 这里加纵向内边距会让热力块高出 16dp、把整个时间线往下推。
    Column(modifier.padding(horizontal = t.space4)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            // 原型 .meta 行盒 = 14 × leading-body 1.47 ≈ 20.6；labelMedium 的行高是 18，
            // 不钉行盒会让整块热力区矮 2.6dp，把后面整条时间线一路往上带。
            Box(Modifier.height(META_LINE)) {
                MetaText(title, Modifier.wrapContentHeight(Alignment.Top, unbounded = true))
            }
            Box(Modifier.height(META_LINE)) {
                MetaText(peakText, Modifier.wrapContentHeight(Alignment.Top, unbounded = true))
            }
        }
        Spacer(Modifier.height(t.space2))
        if (hasIntensity) {
            HeatBar(
                values = hourlyIntensity,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(HEAT_BAR_H),
            )
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(EMPTY_TRACK_HEIGHT)
                    .background(t.borderSoft, RoundedCornerShape(EMPTY_TRACK_RADIUS)),
            )
        }
    }
}

/**
 * 今日事件构成（锚点 s02-compose）：卡头 + 6 行横条。
 *
 * 数据来自 MainViewModel 的 typeCounts（每轮刷新按记录类型分组计数），不在前端写死样例数；
 * 行序与条色按原型固定，条长 = 条数 / 今日总数（分母即页头与 chip 的同一个 todayEventCount）。
 */
@Composable
internal fun LiveComposeCard(
    typeCounts: Map<RecordType, Int>,
    total: Int,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val counts = remember(typeCounts, total) { eventComposeRows(typeCounts, total) }
    // 原型 s02-实时事件流.html:204-212 的条色：应用 chart-2 / 屏幕 chart-1 / 网络 chart-4 /
    // 充电 chart-3 / 音频 chart-6 / 其他 chart-8。分类色板跨主题固定，不跟强调色走。
    val colors = listOf(t.chart2, t.chart1, t.chart4, t.chart3, t.chart6, t.chart8)
    val rows = counts.mapIndexed { index, row ->
        BarRow(label = row.label, value = row.count, color = colors[index % colors.size])
    }
    // 锚点挂在 .pad 满宽外层（同 s03-stat 的处置）：卡片本身在内层吃 16 内边距。
    Box(modifier.fillMaxWidth()) {
        Box(Modifier.padding(horizontal = t.space4)) {
            AppCard {
                CardHead(
                    "今日事件构成",
                    total.toString() + " 条 · " + rows.count { it.value > 0 } + " 类",
                )
                Spacer(Modifier.height(t.space2))
                BarRows(rows = rows, unit = "条", total = total)
            }
        }
    }
}

/**
 * 近 7 / 30 天的事件构成环（原型 .s02-ringrow：环 + 可点图例）。
 *
 * 交互对齐 s01：点图例 / 环分片 → 顶部类型 chip 同步选中（[onPickType] 由页面转成 LiveFilter），
 * 再点同一类恢复「全部」。为什么不用卡片式横条：7/30 天档的类型多（7 类），横条会把卡撑得很高。
 */
@Composable
internal fun LiveComposeRingCard(
    typeCounts: Map<RecordType, Int>,
    total: Int,
    period: OverviewPeriod,
    legendTag: String,
    selectedFilter: LiveFilter,
    onPickType: (LiveFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    // 与筛选 chip 同源：五类 + 其他（其他不可选，没有对应的 chip）
    val rows = remember(typeCounts, total) { eventComposeRows(typeCounts, total) }
    val pickable = rows.filter { it.label != "其他" && it.count > 0 }
    val segmentLabels = pickable.map { it.label }
    val selectedLabel = if (selectedFilter == LiveFilter.ALL) null else selectedFilter.label
    val pickedIndex = segmentLabels.indexOf(selectedLabel).takeIf { it >= 0 }
    val title = if (period == OverviewPeriod.TODAY) "今日事件构成" else period.label + "事件构成"
    // 卡片由 OverviewRingCard 自己出（它内含 AppCard + 卡头）。
    // 之前我在外面又包一层 AppCard + CardHead，嵌套卡把内层压成 0 高，环与图例整块不渲染（真机验收发现）。
    Box(modifier.fillMaxWidth()) {
        Box(Modifier.padding(horizontal = t.space4)) {
            if (pickable.isEmpty()) {
                AppCard {
                    CardHead(title, total.toString() + " 条")
                    Spacer(Modifier.height(t.space3))
                    MetaText("本档还没有类型数据")
                }
            } else {
                com.bsfeng.monitor.ui.overview.OverviewRingCard(
                    title = title,
                    caption = total.toString() + " 条 · 点图例高亮该类型",
                    slices = pickable.map { TypeSlice(it.label, it.count) },
                    ringTag = "s02-compose-ring",
                    legendTag = legendTag,
                    readoutTag = "s02-compose-readout",
                    selectedCategory = selectedLabel,
                    onSelectCategory = { label: String? ->
                        haptic(HapticTone.LIGHT)
                        val next = if (label == null) {
                            LiveFilter.ALL
                        } else {
                            LiveFilter.entries.firstOrNull { it.label == label } ?: LiveFilter.ALL
                        }
                        onPickType(next)
                    },
                )
            }
        }
    }
}

/**
 * 分钟数的显示形态（与 s01 活跃卡同一口径）：<60 写 45m，否则 2h36m。
 *
 * 留本地副本是因为这里在 ui 包、s01 那份在 ui.overview 包；
 * 两处都只是「分钟 → 时分」一条规则，跨包 import 反而更绕。
 */
private fun periodMinutesText(minutes: Long): String {
    if (minutes < 60) return minutes.toString() + "m"
    val h = minutes / 60
    val m = minutes % 60
    return if (m == 0L) h.toString() + "h" else h.toString() + "h" + m.toString() + "m"
}

/**
 * s02 的 7 / 30 天每日事件量卡（锚点 s02-chart7d / s02-chart30d + 全屏按钮）。
 *
 * 复用 ChartFrame（点柱 / 拖动读数 / 压缩刻度）；全屏走 ChartFullscreenHost，
 * 面板锚点与关闭键锚点由这里给（s02-fullscreen / s02-fullscreen-close），不与 s01 共用。
 */
@Composable
internal fun S02PeriodChartCard(
    period: OverviewPeriod,
    series: com.bsfeng.monitor.ui.overview.period.PeriodSeries,
    chartTag: String,
    fsTag: String,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val fullscreen = rememberChartFullscreenState()
    var selected by remember(series.metric, period) { mutableIntStateOf(-1) }
    val labels = series.buckets.map { it.label }
    val values = series.values()
    val title = period.label + "每日事件量"
    Box(modifier.fillMaxWidth()) {
        Box(Modifier.padding(horizontal = t.space4)) {
            AppCard(modifier = Modifier.testTag(chartTag)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, color = t.fg, maxLines = 1)
                        Text(
                            "单位 条 · 横向拖动可跨桶读数",
                            style = MaterialTheme.typography.labelSmall,
                            color = t.muted,
                            maxLines = 1,
                        )
                    }
                    com.bsfeng.monitor.ui.overview.PeriodIconAction(
                        contentDescription = title + "全屏",
                        modifier = Modifier.testTag(fsTag),
                        onClick = fullscreen::open,
                    )
                }
                Spacer(Modifier.height(t.space3))
                ChartFrame(
                    values = values,
                    xLabels = labels,
                    kind = ChartFrameKind.Bars,
                    title = "",
                    unit = "单位 条",
                    valueLabels = ChartValueLabels.Peak,
                    compactAxis = true,
                    onIndexTap = { selected = it },
                    onIndexDrag = { selected = it },
                    selectedIndex = selected.takeIf { it >= 0 },
                )
                Spacer(Modifier.height(t.space2))
                Text(
                    if (selected >= 0) {
                        labels.getOrNull(selected)?.let { label ->
                            label + " · 事件 " + values.getOrNull(selected)?.toInt() + " 条"
                        } ?: ""
                    } else {
                        "合计 " + series.total.toInt() + " 条"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected >= 0) t.fg else t.meta,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    ChartFullscreenHost(
        state = fullscreen,
        title = title,
        closeTag = "s02-fullscreen-close",
        panelTag = "s02-fullscreen",
    ) {
        Column(Modifier.fillMaxWidth().weight(1f)) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                ChartFrame(
                    values = values,
                    xLabels = labels,
                    kind = ChartFrameKind.Bars,
                    title = "",
                    unit = "单位 条",
                    valueLabels = ChartValueLabels.Peak,
                    compactAxis = true,
                    height = maxHeight,
                    onIndexTap = { selected = it },
                    onIndexDrag = { selected = it },
                    selectedIndex = selected.takeIf { it >= 0 },
                )
            }
        }
    }
}

/**
 * s02 一档内容的头部（作为时间线 LazyColumn 的 header 项）：类型 chip → 7/30 天主图 → 活跃强度 →
 * 筛选提示 → 事件构成（今日横条 / 7·30 天环+图例）。
 *
 * 为什么整块走 LazyColumn 而不是固定 Column：393×852 下这堆内容 600+dp，固定列会把环和图例裁掉
 * （真机验收看到的「只有卡头、环不见了」）。拆成独立函数让页面本体只剩「页头 + 档位条 + 时间线」。
 */
internal fun LazyListScope.s02HeaderItems(
    period: OverviewPeriod,
    filterItems: List<String>,
    filterIndex: Int,
    onSelectFilter: (Int) -> Unit,
    activeMinutes: List<Float>,
    activeLabels: List<String>,
    composeEventCount: Int,
    filterCounts: Map<RecordType, Int>,
    composeTotal: Int,
    eventsSeries: com.bsfeng.monitor.ui.overview.period.PeriodSeries,
    selectedFilter: LiveFilter,
    onPickType: (LiveFilter) -> Unit,
    todayTypeCounts: Map<RecordType, Int>,
    showFilterTip: Boolean,
) {
    item(key = "chips") {
        LiveFilterChips(
            items = filterItems,
            selectedIndex = filterIndex,
            onSelect = onSelectFilter,
        )
    }
    if (period != OverviewPeriod.TODAY) {
        item(key = "chart") {
            Spacer(Modifier.height(LocalDesignTokens.current.space3))
            S02PeriodChartCard(
                period = period,
                series = eventsSeries,
                chartTag = if (period == OverviewPeriod.WEEK) "s02-chart7d" else "s02-chart30d",
                fsTag = if (period == OverviewPeriod.WEEK) "s02-chart7d-fs" else "s02-chart30d-fs",
            )
        }
    }
    item(key = "heat") {
        LiveIntensityPanel(
            hourlyIntensity = activeMinutes,
            period = period,
            labels = activeLabels,
            modifier = Modifier.testTag("s02-heatwrap"),
        )
    }
    if (showFilterTip) {
        item(key = "tip") { LiveFilterTip() }
    }
    item(key = "compose") {
        Spacer(Modifier.height(LocalDesignTokens.current.space3))
        if (period == OverviewPeriod.TODAY) {
            LiveComposeCard(
                typeCounts = todayTypeCounts,
                total = composeEventCount,
                modifier = Modifier.testTag("s02-compose").staggerEnterAt(1),
            )
        } else {
            LiveComposeRingCard(
                typeCounts = filterCounts,
                total = composeTotal,
                period = period,
                legendTag = if (period == OverviewPeriod.WEEK) "s02-legend7d" else "s02-legend30d",
                selectedFilter = selectedFilter,
                onPickType = onPickType,
                modifier = Modifier.testTag("s02-compose").staggerEnterAt(1),
            )
        }
    }
    item(key = "timeline-gap") { Spacer(Modifier.height(LocalDesignTokens.current.space3)) }
}