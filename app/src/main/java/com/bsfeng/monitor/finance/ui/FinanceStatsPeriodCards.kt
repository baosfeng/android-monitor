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
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import androidx.compose.ui.platform.testTag
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.ChartFullscreenState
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

/**
 * 卡头标题的组件级标识（s12a 口径，与页面锚点分层：页面锚点在卡片本体上）。
 * 布局回归测试用它量标题宽度（FinanceStatsHeaderLayoutTest）。
 */
internal const val S07_CARD_TITLE_TAG: String = "chart.card.title"

/** 卡头副行（原型 .fine = --text-xs 12px）。 */
private val CAPTION_TOP = 2.dp

/**
 * 主图卡外壳：卡头（第一行 h2 + 右侧动作，第二行 fine 副行 + 右侧指标分段）+ 图表 + 底部一行。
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
    /** 卡头**第一行**右侧动作（全屏按钮）；null = 不渲染。 */
    headerAction: (@Composable () -> Unit)? = null,
    /** 卡头**第二行**右侧控件（指标分段）；null = 该行只放口径副行 / meta。 */
    headerSecondary: (@Composable () -> Unit)? = null,
    /** 卡头下方的筛选 chip 槽（「只看 X」）；null = 不渲染、不占位。 */
    filterChip: (@Composable () -> Unit)? = null,
    chart: @Composable () -> Unit,
) {
    val t = LocalDesignTokens.current
    // 第四轮：读数行下方展开该桶的明细（PaneContent 只在本档主图卡外层给槽位）
    val detailSlot = LocalS07BucketDetail.current?.takeIf { readout != null && it.visible }
    AppCard(
        modifier = Modifier.padding(top = t.space3).padding(horizontal = t.space4).then(modifier),
        padding = t.space4 + 1.dp,
    ) {
        // 卡头两级（真机实测：标题 + 指标分段 + 全屏按钮挤一行时，1080px 屏上标题只剩约 4 个汉字）：
        // 第一行 = 标题 + 全屏按钮；第二行 = 口径副行 + 指标分段（右对齐）。
        // 这样标题可用宽度 = 卡宽 − 2×padding − 44 − 8 ≈ 280px，五档标题都能写全。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                color = t.fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // 组件级标识（不是页面锚点）：卡头标题的可用宽度是「标题不被截断」的回归判据，
                // 见 FinanceStatsHeaderLayoutTest。走常量以免被锚点对账当成「代码自造页面锚点」。
                modifier = Modifier.weight(1f).testTag(S07_CARD_TITLE_TAG),
            )
            if (headerAction != null) {
                Spacer(Modifier.width(t.space2))
                headerAction()
            }
        }
        if (caption.isNotEmpty() || meta.isNotEmpty() || headerSecondary != null) {
            Row(
                Modifier.fillMaxWidth().padding(top = CAPTION_TOP),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (caption.isNotEmpty()) {
                    Text(
                        caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = t.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // 副行让位给右侧分段：分段固定 168dp，副行超长时先省略而不是把分段挤变形
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (headerSecondary != null) {
                    Spacer(Modifier.width(t.space2))
                    headerSecondary()
                } else if (meta.isNotEmpty()) {
                    Spacer(Modifier.width(t.space2))
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = t.meta, maxLines = 1)
                }
            }
        }
        if (filterChip != null) {
            Spacer(Modifier.height(t.space2))
            filterChip()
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
    /** 分类下钻：选中分类名（非空时主图切成该分类逐桶趋势）。 */
    selectedCategory: String? = null,
    onClearCategory: () -> Unit = {},
    /** 该分类的逐桶趋势（null = 还没取到，图上给「读取中」文案而不是一条 0 线）。 */
    categoryTrend: List<PeriodBucket>? = null,
    categoryTrendLoading: Boolean = false,
    /** 是否处于「只看某分类」筛选态（与趋势是否已到达无关）。 */
    filterActive: Boolean = false,
    /** 全屏浮窗状态；null = 卡头不出现全屏按钮（默认，既有调用点零影响）。 */
    fullscreen: ChartFullscreenState? = null,
    /** 全屏按钮锚点（每档一个字面量）；[fullscreen] 非空时才挂。 */
    fullscreenTag: String = "",
    /** 上月同期（仅本月档传）：主图叠加虚线参考。 */
    previousMonth: PeriodStats? = null,
) {
    val haptic = rememberHaptic()
    val t = LocalDesignTokens.current
    val labels = labelsOverride ?: stats?.labels?.takeIf { it.isNotEmpty() } ?: labelsFallback
    val values = s07MetricValues(stats, metric).takeIf { it.isNotEmpty() } ?: List(labels.size) { 0f }
    val readout = stats?.buckets?.getOrNull(selectedIndex)?.let { bucket -> s07BarReadout(unit, bucket, metric) }
    // 图注按「是否筛选」分流：筛选态画的是该分类逐桶折线、没有上月同期虚线，
    // 沿用未筛选图注会出现「文字写虚线、图上没有虚线」（真机实测发现）。
    val shownNote = when {
        // 筛选态：只讲该分类自己的口径（合计 / 峰值），不提虚线、不提退款抵扣
        filterActive || selectedCategory != null ->
            selectedCategory?.let { s07FilterNote(unit, it, categoryTrend) }
                ?: s07FilterCaption(unit, categoryTrend)
        // 全退款（支出档没有正值可画）→ 说明行
        metric == S07Metric.EXPENSE && values.none { it > 0f } -> s07EmptyChartNote(stats)
        // 收入 / 笔数档每笔都有桶，图注不能再说「退款不画柱」
        else -> s07NoteForMetric(note, metric)
    }
    // 未筛选 + 本月档且有上月同期：图注补一句「虚线 = 上月同期」（ChartFrame 只画线，文案由调用点负责）
    val compareNote = if (previousMonth != null && !filterActive && selectedCategory == null) {
        shownNote + " · 虚线 = 上月同期"
    } else {
        shownNote
    }
    val a11y = buildString {
        append(if (readout != null) a11yBase + "，" + readout else a11yBase)
        // 筛选态图上没有虚线，读屏也不该念
        if (previousMonth != null && !filterActive && selectedCategory == null) append("，虚线 = 上月同期")
        if (selectedCategory != null) append("，只看 " + selectedCategory)
    }
    FinanceStatsMainCard(
        title = if (selectedCategory != null) selectedCategory + " 逐桶趋势" else s07MainTitle(unit, metric),
        note = compareNote,
        modifier = modifier,
        // 筛选态 caption 只留档位口径（合计在卡底图注里，两处都写会重复）
        caption = if (selectedCategory != null) unit.label + "口径" else s07MainCaption(unit, stats, today, metric),
        readout = readout,
        // 第一行右侧：只有全屏按钮（指标分段移到第二行，把整行宽度让给标题）
        headerAction = fullscreen?.let { fs ->
            {
                S07FullscreenButton(
                    onClick = fs::open,
                    contentDescription = s07MainTitle(unit, metric) + "全屏",
                    modifier = Modifier.s07FullscreenTagOf(unit),
                )
            }
        },
        // 第二行右侧：指标分段（下钻时不显示：折线只有「该类支出」一条口径，切指标会自相矛盾）
        headerSecondary = if (selectedCategory == null) {
            {
                FinanceStatsMetricBar(metric = metric, onSelect = onMetricChange, modifier = metricModifier)
            }
        } else {
            null
        },
        filterChip = if (selectedCategory != null) {
            {
                S07FilterChip(
                    category = selectedCategory,
                    onClear = onClearCategory,
                    modifier = Modifier.s07FilterTagOf(unit),
                )
            }
        } else {
            null
        },
    ) {
        val previousSeries = s07PreviousSeries(stats, previousMonth)
        S07MainChart(
            unit = unit,
            stats = stats,
            metric = metric,
            values = values,
            labels = labels,
            selectedIndex = selectedIndex,
            onSelectIndex = onSelectIndex,
            a11yLabel = a11y,
            // 锚点 s07-compare-month 落在绘图区盒上（只在本月档确有对比数据时出现）
            modifier = Modifier.s07CompareTagOf(previousSeries != null),
            xTickStep = xTickStep,
            xLabelMax = xLabelMax,
            categoryTrend = categoryTrend,
            categoryTrendLoading = categoryTrendLoading,
            filterActive = filterActive,
            // 长度必须与本月桶一一对齐，不等就不画（见 s07PreviousSeries 的注释）
            previousMonth = previousSeries,
        )
    }
}

/**
 * 上月同期序列：与本月主图的桶逐一对应（同日号），**长度不等就返回 null（整条不画）**。
 *
 * 为什么不补 0：本月有 31 号、上月没有时，补 0 等于画出一条「上月 31 号花了 0 元」的折线，
 * 而事实是「上月不存在这一天」。少画一段只是缺参考，画错一段是给出错误结论。
 * 数据层已按日号 1..N 补齐缺天的桶（见 FinancePreviousPeriod），相等的情况才是常态。
 */
internal fun s07PreviousSeries(current: PeriodStats?, previous: PeriodStats?): List<Float>? {
    val currentBuckets = current?.buckets.orEmpty()
    val prevBuckets = previous?.buckets.orEmpty()
    if (currentBuckets.isEmpty() || prevBuckets.size != currentBuckets.size) return null
    return prevBuckets.map { it.expense.toFloat() }
}

/** 下钻态卡头副行：口径 + 合计（与主图同源，不写「本月」这类跨档字眼）。 */
internal fun s07FilterCaption(unit: FinancePeriod, trend: List<PeriodBucket>?): String {
    val total = trend?.sumOf { it.expense } ?: 0.0
    return "逐桶趋势 · 合计 " + yen(total, 0) + " · " + unit.label + "口径"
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