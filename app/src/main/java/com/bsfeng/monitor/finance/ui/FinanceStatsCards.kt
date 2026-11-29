package com.bsfeng.monitor.finance.ui

// 来源：原 finance/ui/FinanceStatsScreen.kt 的 KPI 行与近 7 天柱卡 + 第二轮图例交互；
// 职责：五档共用的 KPI 三格、本周「每日收支」分组柱（点击 / 拖动 / ← → 读数，1.6s 清除）、
// 可点图例行（点选高亮，44dp 触达）。锚点由调用点传 testTag 字面量。

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.ui.components.animatedAmount
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade
import kotlinx.coroutines.delay

/** 图例行间距（原型 .legend gap = --space-2 = 8px）。 */
internal val LEGEND_ROW_GAP: Dp = 8.dp

/** 可点图例行高：触达下限 44dp（原型 li 只有 20.6 且不可点；可点后必须够 44）。 */
private val LEGEND_ROW_H: Dp = 44.dp

/** 选中行的色点外环：2dp（原型 li.is-on .legend-dot box-shadow 0 0 0 2px）。 */
private val LEGEND_DOT_RING = 2.dp

/** 本周柱区宽高比（原型 svg viewBox 340×176）。 */
private const val WEEK_CHART_ASPECT: Float = 340f / 176f

/**
 * 三格 KPI 行（锚点 s07-kpis）：支出 / 收入 / 结余跟**当前档**走，整卡一个焦点停位、整体朗读。
 *
 * 锚点 = 原型 .grid-3（宽 361、x 16）：16dp 内边距在外层 Box，tag 落在内层 Row 上。
 */
@Composable
internal fun FinanceStatsKpiRow(stats: PeriodStats?, modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(t.radiusMd)
    val expense = stats?.totalExpense ?: 0.0
    val income = stats?.totalIncome ?: 0.0
    val balance = stats?.balance ?: 0.0
    val spoken = "支出 " + formatCount(expense.toInt()) + " 元，收入 " + formatCount(income.toInt()) + " 元，结余 " +
        formatCount(balance.toInt()) + " 元"
    Box(Modifier.fillMaxWidth().padding(horizontal = t.space4)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(modifier)
                .focusable()
                .keyboardFocusRing(shape)
                .semantics(mergeDescendants = true) { contentDescription = spoken },
            // 原型 .grid-3 gap = 8px（--space-2）
            horizontalArrangement = Arrangement.spacedBy(t.space2),
        ) {
            KpiTile("支出", amountText(expense), t.expenseText, Modifier.weight(1f))
            KpiTile("收入", amountText(income), t.incomeText, Modifier.weight(1f))
            KpiTile("结余", amountText(balance), if (balance >= 0) t.fg else t.expenseText, Modifier.weight(1f))
        }
    }
}

/** KPI 数值：走数字滚动（同 s04 的口径）；档位切换后数值跟着滚到新值。 */
@Composable
private fun amountText(value: Double): String = yen(animatedAmount(value.toFloat()).toDouble(), 0)

/**
 * 本周「每日收支」分组柱卡（锚点 s07-chart-week）。
 *
 * 交互：单击柱组 / 横向拖动 → 卡底换成该日读数「18 日 · 支出 ¥268 · 收入 ¥1,200 · 3 笔」，
 * 1.6s 自动清除；柱区可键盘聚焦，← → 逐日移动读数（首末不回绕）。本周固定双柱，不切指标。
 */
@Composable
internal fun FinanceStatsWeekCard(
    stats: PeriodStats?,
    title: String,
    meta: String,
    note: String,
    a11yBase: String,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val values = remember(stats) { s07WeekValues(stats) }
    var selected by remember { mutableIntStateOf(-1) }
    val readout = stats?.buckets?.getOrNull(selected)?.let { bucket ->
        s07WeekReadout(s07DayNumberOf(values.getOrNull(selected)?.third.orEmpty()), bucket)
    }
    LaunchedEffect(selected) {
        if (selected < 0) return@LaunchedEffect
        delay(S07_READOUT_HOLD_MS)
        selected = -1
    }
    val density = LocalDensity.current
    val padLeftPx = with(density) { WEEK_AXIS_PAD_LEFT.toPx() }
    val padRightPx = with(density) { WEEK_AXIS_PAD_RIGHT.toPx() }
    val a11y = if (readout != null) a11yBase + "，" + readout else a11yBase
    // 一组柱都没有正值（全退款）时给说明行，不留一张空网格
    val shownNote = if (values.none { maxOf(it.first, it.second) > 0f }) s07EmptyChartNote(stats) else note

    FinanceStatsMainCard(
        title = title,
        note = shownNote,
        modifier = modifier,
        meta = meta,
        readout = readout,
    ) {
        StatsChartBox(
            label = a11y,
            modifier = Modifier
                // 原型 svg viewBox 340×176，显示宽 327 时高 169.3（不是 token chart-h 148）
                .aspectRatio(WEEK_CHART_ASPECT)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || values.isEmpty()) return@onPreviewKeyEvent false
                    val step = when (event.key) {
                        Key.DirectionLeft -> -1
                        Key.DirectionRight -> 1
                        else -> if (event.key == Key.Enter || event.key == Key.NumPadEnter) 0 else return@onPreviewKeyEvent false
                    }
                    if (step == 0) return@onPreviewKeyEvent true
                    val current = if (selected < 0) 0 else selected
                    val next = (current + step).coerceIn(0, values.lastIndex)
                    if (next != selected) {
                        haptic(HapticTone.LIGHT)
                        selected = next
                    }
                    true
                }
                .pointerInput(values, padLeftPx, padRightPx) {
                    fun dayIndexAt(x: Float): Int {
                        if (values.isEmpty()) return 0
                        val plot = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
                        val group = plot / values.size
                        return ((x - padLeftPx) / group).toInt().coerceIn(0, values.lastIndex)
                    }
                    detectTapGestures { offset ->
                        selected = dayIndexAt(offset.x)
                        haptic(HapticTone.LIGHT)
                    }
                }
                .pointerInput(values, padLeftPx, padRightPx) {
                    fun dayIndexAt(x: Float): Int {
                        if (values.isEmpty()) return 0
                        val plot = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
                        val group = plot / values.size
                        return ((x - padLeftPx) / group).toInt().coerceIn(0, values.lastIndex)
                    }
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> selected = dayIndexAt(offset.x) },
                        onDragCancel = { selected = -1 },
                        onDragEnd = { },
                    ) { change, _ -> selected = dayIndexAt(change.position.x) }
                },
        ) {
            GroupedBarChart(
                values = values,
                modifier = Modifier.fillMaxSize(),
                xLabels = values.map { dayLabelOf(it.third) },
            )
            // 选中柱组加深一档（120ms）
            val day = selected
            if (day in values.indices) {
                val highlight = remember(day, values.size) { day to values.size }
                Canvas(Modifier.fillMaxSize()) {
                    val group = ((size.width - padLeftPx - padRightPx) / highlight.second).coerceAtLeast(1f)
                    drawRoundRect(
                        color = t.fgFade(7),
                        topLeft = Offset(padLeftPx + group * highlight.first, 0f),
                        size = Size(group, size.height),
                        cornerRadius = CornerRadius(6f, 6f),
                    )
                }
            }
        }
    }
}

/**
 * 可点图例单行：色点 + 分类名（超长省略）+ 金额；选中行加粗 + 色点外环 + 留底。
 *
 * 行高 44dp（可点后必须到触达下限）；行距 8。点整行回调 [onClick]，再点同一行由调用方恢复。
 */
@Composable
internal fun FinanceLegendRow(
    label: String,
    value: String,
    color: Color,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(t.radiusMd)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(LEGEND_ROW_H)
            .clip(shape)
            .background(if (selected) t.fgFade(7) else t.fgFade(0))
            .testTag("row.legend")
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    Modifier.clickable(interactionSource = interaction, indication = null) {
                        haptic(HapticTone.LIGHT)
                        onClick()
                    }
                },
            )
            .padding(horizontal = t.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(t.dotSize + LEGEND_DOT_RING * 2)
                .clip(CircleShape)
                .then(if (selected) Modifier.border(LEGEND_DOT_RING, color.copy(alpha = 0.45f), CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            LegendDot(color)
        }
        Spacer(Modifier.width(t.space2))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) t.fg else t.fg2,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(t.space2))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) t.fg else t.meta,
        )
    }
}

/** 2026-10-08 → 10月08日（本周读数文案）。 */
internal fun monthDayLabelOf(isoDate: String): String {
    val parts = isoDate.split("-")
    val month = parts.getOrNull(1)?.toIntOrNull()
    val day = parts.getOrNull(2)?.toIntOrNull()
    if (month == null || day == null) return isoDate
    val dayText = if (day < 10) "0" + day else day.toString()
    return "" + month + "月" + dayText + "日"
}
