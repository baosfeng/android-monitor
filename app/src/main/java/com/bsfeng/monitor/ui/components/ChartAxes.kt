package com.bsfeng.monitor.ui.components

// 从 ui/components/ChartFrame.kt 拆出：坐标轴**绘制件** —— Y 轴刻度列（文字压网格线）、X 轴刻度行
// （按桶序号定位）、以及窄空间读数口径 LocalChartCompactFormat。负责「轴画在哪、刻度写什么」。

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.monitorMonoBadge
import kotlin.math.roundToInt

/**
 * 图表窄空间读数口径（CompositionLocal）：页面装配什么，刻度与直标就写什么。
 *
 * 默认 null = 现状整数刻度（广告页等没有装配方的页面行为与改动前完全一致）；
 * 记账页装配成 `yenCompact`（带 ¥ 前缀），于是同一份图在两种页面各写各的货币口径，
 * 基元层不 import 任何业务格式化函数。
 */
val LocalChartCompactFormat = staticCompositionLocalOf<((Float) -> String)?> { null }

/** 窄空间读数口径的实际取值：装配了 [LocalChartCompactFormat] 才压缩。 */
@Composable
internal fun compactAxisFormat(): ((Float) -> String)? = LocalChartCompactFormat.current

/**
 * Y 轴刻度列：值右对齐，每个刻度文字**垂直居中压在对应网格线上**。
 *
 * 为什么不用 Column + SpaceBetween：SpaceBetween 只能把首末文字的边沿贴到容器上下边，
 * 文字自身还有半个行高（≈7dp）的偏移，顶部再叠上 padT 就是 5~22dp 的错位（审计 s04 #27）。
 * 这里按 [chartRowFraction] 与网格线算同一条 y，再减去半个文字高度居中。
 *
 * 顶格不越过标题行（y 夹到 0）；底部刻度允许贴边溢出 —— x 轴刻度行左端是刻度列留白，
 * 那里没有文字，不会遮挡。
 *
 * @param rows 网格行数（rows + 1 条网格线）
 * @param labelRows 标签行数（labelRows + 1 个刻度值）；标签按 [chartLabelRowIndex] 压到对应网格线上。
 *   面积图 rows=4 / labelRows=2 就是原型「5 条网格只写 0/½/上限」（99-app.js:653-659）。
 */
@Composable
internal fun ChartYAxis(
    max: Float,
    rows: Int,
    height: Dp,
    topInset: Dp = 0.dp,
    labelRows: Int = rows,
    /** 刻度文案口径；null = 现状取整整数（见 [chartYTickLabels]）。 */
    format: ((Float) -> String)? = null,
) {
    val t = LocalDesignTokens.current
    val style = monitorMonoBadge.copy(color = t.muted)
    val labels = chartYTickLabels(max, labelRows.coerceAtLeast(0), format)
    Layout(
        modifier = Modifier.width(CHART_Y_LABEL_WIDTH).height(height),
        content = {
            labels.forEach { label -> Text(label, style = style, maxLines = 1) }
        },
    ) { measurables, constraints ->
        val measured = measurables.map { it.measure(Constraints()) }
        val columnWidth = constraints.maxWidth
        val columnHeight = constraints.maxHeight
        layout(columnWidth, columnHeight) {
            val topRatio = if (columnHeight > 0) {
                (topInset.toPx() / columnHeight).coerceIn(0f, 1f)
            } else {
                0f
            }
            measured.forEachIndexed { index, placeable ->
                val gridRow = chartLabelRowIndex(index, rows, labelRows)
                val centerY = columnHeight * chartRowFraction(gridRow, rows, topRatio)
                val y = (centerY - placeable.height / 2f).coerceAtLeast(0f).roundToInt()
                placeable.place(columnWidth - placeable.width, y)
            }
        }
    }
}

/**
 * 第 [index] 个桶在绘图区里的水平比例（0 = 左边缘、1 = 右边缘）。
 *
 * 三套口径与绘制一一对应：热力按格边界、柱按格中心、点按 (n-1) 等分。
 * 刻度行、参考线（上月同期虚线）与命中判定都从这里取值 —— 各写一份的话，
 * 换像素密度或桶数变化时参考线就会压在两根柱之间。
 */
internal fun chartXFraction(index: Int, count: Int, kind: ChartFrameKind): Float = when {
    kind == ChartFrameKind.Heat -> if (count <= 0) 0f else index.toFloat() / count
    kind == ChartFrameKind.Bars -> if (count <= 0) 0.5f else (index + 0.5f) / count
    count <= 1 -> 0.5f
    else -> index.toFloat() / (count - 1)
}

/**
 * X 轴刻度行：标签按「桶序号占位」真实定位（用 Layout 而不是 weight/Row，
 * 这样 24 小时桶抽稀到 7 个刻度时，刻度仍落在对应柱子上方）。
 *
 * 位置口径与各基元对齐：柱状按「格中心」((i + 0.5) / n)、面积 / 折线按「点」(i / (n - 1))、
 * 热力按「格边界」(i / n)：原型 24 格的刻度是 0/6/12/18/24 五个边界，按格中心摆会整体错半格
 * （99-app.js:822-833 的 i2·(cw+gap)）。首末刻度靠下面的 clamp 贴到两端（原型首 start、末 end）。
 *
 * @param picks 桶序号（热力是边界序号）to 文案
 * @param count 桶总数（决定每个刻度在绘图区内的百分比位置）
 * @param kind 决定刻度落在格中心、数据点还是格边界（与 [ChartPlot] 的分派一致）
 */
@Composable
internal fun ChartXAxis(picks: List<Pair<Int, String>>, count: Int, kind: ChartFrameKind) {
    if (picks.isEmpty()) return
    val t = LocalDesignTokens.current
    fun fractionOf(index: Int): Float = chartXFraction(index, count, kind)
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            picks.forEach { (_, label) ->
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = t.muted,
                    maxLines = 1,
                )
            }
        },
    ) { measurables, constraints ->
        val measured = measurables.map { it.measure(Constraints()) }
        val width = constraints.maxWidth
        val rowHeight = measured.maxOfOrNull { it.height } ?: 0
        layout(width, rowHeight) {
            measured.forEachIndexed { i, placeable ->
                val x = (width * fractionOf(picks[i].first) - placeable.width / 2f).roundToInt()
                    .coerceIn(0, (width - placeable.width).coerceAtLeast(0))
                placeable.place(x, 0)
            }
        }
    }
}