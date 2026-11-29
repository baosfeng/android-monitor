package com.bsfeng.monitor.finance.ui

// 来源：原 finance/ui/FinanceStatsScreen.kt 的 KPI 行与近 7 天柱卡；职责：五档共用的 KPI 三格、
// 本周「每日收支」分组柱（点 / 拖 / 方向键读数）与图例行、日期文案。
// 五档数据源与卡片装配见 FinanceStatsPeriodSection.kt；锚点由调用点传 testTag 字面量。

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/**
 * 图例行盒：li 高 = 14px 正文行盒 20.6（原型没有额外 padding）。
 *
 * 内层 Text 的 CJK 自然行盒是 25dp，6 行会多出 26dp；钉成 20.6 后整卡的
 * 「标题 + 环 150 + 图例」才与原型 369.5 对得上。
 */
private val LEGEND_ROW_H: Dp = 20.6.dp

/** 本周柱区宽高比（原型 svg viewBox 340×176）。 */
private const val WEEK_CHART_ASPECT: Float = 340f / 176f

/**
 * 三格 KPI 行（锚点 s07-kpis）：支出 / 收入 / 结余跟**当前档**走，整卡一个焦点停位、整体朗读。
 *
 * 锚点 = 原型 .grid-3（宽 361、x 16）：16dp 内边距在外层 Box，tag 落在内层 Row 上，
 * 否则同一节点上的 padding 会被语义盒吃掉，量出来是 393。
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
            // 原型 .grid-3 gap = 8px（--space-2），不是卡间距的 12
            horizontalArrangement = Arrangement.spacedBy(t.space2),
        ) {
            KpiTile("支出", amountText(expense), t.expenseText, Modifier.weight(1f))
            KpiTile("收入", amountText(income), t.incomeText, Modifier.weight(1f))
            // 结余为负时转红（金额方向由语义色表达）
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
 * 单击柱组 / 横向拖动 → 顶部浮出该日读数「10月08日 · 支出 ¥132 · 收入 ¥900」，1.6s 自动消失；
 * 柱区可键盘聚焦，← → 逐日移动读数（首末不回绕），Enter 无额外动作。
 *
 * @param values 每项 = (支出, 收入, yyyy-MM-dd)；日期用于读数文案与 X 轴日号
 */
@Composable
internal fun FinanceStatsWeekCard(
    values: List<Triple<Float, Float, String>>,
    title: String,
    meta: String,
    note: String,
    a11yLabel: String,
    modifier: Modifier = Modifier,
    /** 没有可画的支出 / 收入时的一句话：分组柱会退化成 0/1/1 三条假刻度，看起来像图表坏了。 */
    emptyNote: String? = null,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    var tipDay by remember { mutableStateOf<Int?>(null) }
    // 口径：抬指/tap 后 1.6s 自动消失
    LaunchedEffect(tipDay) {
        val day = tipDay ?: return@LaunchedEffect
        delay(1_600)
        if (tipDay == day) tipDay = null
    }
    val density = LocalDensity.current
    val padLeftPx = with(density) { WEEK_AXIS_PAD_LEFT.toPx() }
    val padRightPx = with(density) { WEEK_AXIS_PAD_RIGHT.toPx() }

    // 支出、收入都 ≤0（例如本周只有一笔退款）时分组柱没有可画的柱，Y 轴还会退化成 0/1/1：
    // 换成一句说明，和主图卡同一口径（真机验收发现）
    val nothingToDraw = values.none { it.first > 0f || it.second > 0f }
    FinanceStatsMainCard(title = title, meta = meta, note = note, modifier = modifier) {
        if (nothingToDraw && emptyNote != null) {
            Text(
                emptyNote,
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
                modifier = Modifier.fillMaxWidth().padding(vertical = t.space3),
            )
            return@FinanceStatsMainCard
        }
        StatsChartBox(
            label = a11yLabel,
            modifier = Modifier
                // 原型 svg viewBox 340×176，显示宽 327 时高 169.3（不是 token chart-h 148）
                .aspectRatio(WEEK_CHART_ASPECT)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            val step = if (event.key == Key.DirectionLeft) -1 else 1
                            if (values.isNotEmpty()) {
                                val next = ((tipDay ?: 0) + step).coerceIn(0, values.lastIndex)
                                if (next != tipDay) {
                                    haptic(HapticTone.LIGHT)
                                    tipDay = next
                                }
                            }
                            true
                        }
                        Key.Enter, Key.NumPadEnter -> true
                        else -> false
                    }
                }
                .pointerInput(values, padLeftPx, padRightPx) {
                    fun dayIndexAt(x: Float): Int {
                        if (values.isEmpty()) return 0
                        val plot = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
                        val group = plot / values.size
                        return ((x - padLeftPx) / group).toInt().coerceIn(0, values.lastIndex)
                    }
                    detectTapGestures { offset ->
                        tipDay = dayIndexAt(offset.x)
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
                        onDragStart = { offset -> tipDay = dayIndexAt(offset.x) },
                        onDragCancel = { tipDay = null },
                        onDragEnd = { },
                    ) { change, _ -> tipDay = dayIndexAt(change.position.x) }
                },
        ) {
            GroupedBarChart(
                values = values,
                modifier = Modifier.fillMaxSize(),
                // 日期画进 canvas（原型同一个 svg），避免外面再起一行 19dp 的轴
                xLabels = values.map { dayLabelOf(it.third) },
            )
            // 读数浮层：原型没有「预留高度」的读数条，读数直接盖在绘图区顶部，
            // 再预留 20dp 会把整卡推高（已实测 +28）。浮层不吃点击：pointerInput 在父层。
            val tip = tipDay
            if (tip != null && tip in values.indices) {
                val item = values[tip]
                Text(
                    monthDayLabelOf(item.third) + " · 支出 " + yen(item.first.toDouble(), 0) +
                        " · 收入 " + yen(item.second.toDouble(), 0),
                    style = MaterialTheme.typography.labelSmall,
                    color = t.fg,
                    modifier = Modifier.align(Alignment.TopStart),
                )
            }
            // 选中柱组加深一档（120ms）
            val day = tipDay
            if (day != null && day in values.indices) {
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
 * 图例单行：色点 + 分类名（超长省略）+ 金额。
 *
 * 行距 8（原型 .legend gap），行内不加上下内边距：原型 li 高 20.6 = 14px 正文行盒本身。
 * **不做可点**：原型只有 li:hover 的 2px 右移（触屏没有 hover），做成 clickable 会得到一行
 * 20.6dp 的点击区（运行时 a11y 审计判 <44dp）且点了没有任何反应。
 */
@Composable
internal fun FinanceLegendRow(label: String, value: String, color: Color) {
    val t = LocalDesignTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(LEGEND_ROW_H)
            .testTag("row.legend"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendDot(color)
        Spacer(Modifier.width(t.space2))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = t.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(t.space2))
        Text(value, style = MaterialTheme.typography.bodySmall, color = t.meta)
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