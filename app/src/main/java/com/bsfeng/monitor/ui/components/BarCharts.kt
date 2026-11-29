package com.bsfeng.monitor.ui.components

// 从 ui/components/Charts.kt 拆出：条形类图表 —— BarChart（柱状 + 柱顶数值）、HeatBar（24h 热力色阶）。负责「按柱 / 按格比较大小」的绘制。

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.heatRamp
import com.bsfeng.monitor.ui.theme.monitorMonoBadge

/**
 * 图表基元（原 ui/components/Charts.kt 的文件级约定，随拆分保留）：
 * 全部自绘 Canvas，零第三方图表/动画库（交互口径 §6）；绘制时长走 --dur-chart / --dur-chart-fast，
 * 只动几何与 opacity。
 *
 * 热路径（J4）：动画值 `Animatable` 只在 **绘制期** 读（drawWithCache 的 build 块在
 * observeReads 作用域内执行，状态失效只触发重绘、不触发重组）；Path / dashPathEffect 这类
 * 每帧重建的对象放进缓存块，仅 values 或 size 变化时重建。 *
 * 色彩三角色（交接文档 §2.1）：序列色 [DesignTokens.chartSeq] 用于柱状 / 折线 / 面积 /
 * sparkline（跟随主题强调色，同一图表内同色）；分类色板 [DesignTokens.chartRamp] 用于扇形
 * 图分片（跨主题固定）。两者不得混用。
 */

/**
 * 柱状图：底部锚定生长，逐根错峰；柱顶直标数值（原型 App.chart.bars）。
 * **同一图表内所有柱子同色**（序列色 [DesignTokens.chartSeq]，跟随主题强调色）——
 * 原型早期逐柱循环取色会画成「彩虹柱」，交接文档 §2.1 硬性要求 1 明确不允许。
 * 顶部留白 padT = 22dp 容纳数值，柱体绘制在 padT..height 区间。
 */
@Composable
fun BarChart(
    values: List<Float>,
    modifier: Modifier = Modifier,
    /** 传多色会破坏「柱状图单色」约束，仅在特殊对照场景使用；默认 null = 序列色单色。 */
    colors: List<Color>? = null,
    animated: Boolean = rememberMotionEnabled(),
    /** 柱顶直标数值（原型 d.vlabels !== false）。 */
    showValues: Boolean = true,
    /**
     * 只标峰值（原型 data-chart-vlabels='peak'，99-app.js:745-747,763-766）：只给最大那根柱直标，
     * 0 值仍不标（一排 0 压在 X 轴日期上是噪点）。周 / 月 / 近 7 天柱图都走这一档。
     */
    peakOnly: Boolean = false,
    /**
     * 柱高缩放基准（默认取 values 的最大值）。
     *
     * 带 Y 轴刻度的外壳（[ChartFrame]）必须传同一个值，否则柱高与刻度各按一种口径：
     * 柱顶标着 468、刻度却把 468 画在 93% 高度处，读数自相矛盾。
     */
    maxValue: Float? = null,
    /** 网格线条数-1（默认 4 → 5 条线）；柱图按原型只画 0 与 max 两条时传 1。 */
    gridRows: Int = 4,
    /** 选中柱（外部联动：点柱 / 点另一张图后同一桶高亮）；null = 无选中（默认行为不变）。 */
    selectedIndex: Int? = null,
    /**
     * 柱顶直标的文案口径；null = 现状 [chartValueLabel]（整数去尾、非整数留一位）。
     * 窄卡片传压缩口径（如 `yenCompact`）—— 六位数金额直标会把柱顶挤成两行。
     */
    valueFormat: ((Float) -> String)? = null,
) {
    val t = LocalDesignTokens.current
    val ramp = colors ?: listOf(t.chartSeq)
    val border = t.border
    val valueStyle = monitorMonoBadge.copy(color = t.muted)
    val measurer = rememberTextMeasurer()
    val anim = chartAnim(values, animated, t.durChartFast)
    Spacer(
        modifier.drawWithCache {
            // 柱高按最大值缩放，与柱顶数值同口径（原型 bars 的 val/mx）
            val ceiling = maxValue?.takeIf { it > 0f }
            val pts = if (ceiling == null) normalizeByMax(values) else
                values.map { (it / ceiling).coerceIn(0f, 1f) }
            val padT = BAR_PAD_TOP.toPx()
            val plot = (size.height - padT).coerceAtLeast(1f)
            val gap = size.width * 0.02f
            val bw = if (pts.isEmpty()) 0f else (size.width - gap * (pts.size + 1)) / pts.size
            val corner = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            val valueGap = BAR_VALUE_OFFSET.toPx()
            // 数值文本的测量与落点在 build 块内一次算好，绘制期只 drawText（T3 性能要求）
            // 0 值柱不直标：一排「0」压在 X 轴日期上方，读起来像一串噪点而不是数据（真机实测）
            // peakOnly 取第一个最大值（与原型 99-app.js:748-749 的 `v[p] > v[pi]` 同一口径）
            val peakIndex = if (peakOnly) values.indices.maxByOrNull { values[it] } else null
            val labels = if (!showValues) {
                emptyList()
            } else {
                pts.mapIndexedNotNull { i, v ->
                    val value = values.getOrElse(i) { 0f }
                    if (!shouldLabelBarValue(value)) return@mapIndexedNotNull null
                    if (peakIndex != null && i != peakIndex) return@mapIndexedNotNull null
                    val layout = measurer.measure(
                        text = valueFormat?.invoke(value) ?: chartValueLabel(value),
                        style = valueStyle,
                    )
                    val top = size.height - plot * v - valueGap - layout.size.height
                    MeasuredText(layout, layout.centeredAt(gap + i * (bw + gap) + bw / 2f, top, size.width))
                }
            }
            onDrawBehind {
                // 网格线画在柱区（padT..height）：与柱顶最高处 + Y 轴刻度共线（审计 s04 #27）
                gridLines(border, gridRows, padT)
                if (pts.isEmpty()) return@onDrawBehind
                // 选中柱：先铺一条淡底（fg 7%）再画柱，柱色不变、位置一目了然
                val picked = selectedIndex
                if (picked != null && picked in pts.indices) {
                    drawRoundRect(
                        color = t.fg.copy(alpha = t.fg.alpha * 0.07f),
                        topLeft = Offset(gap + picked * (bw + gap) - gap / 2f, padT),
                        size = Size(bw + gap, size.height - padT),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    )
                }
                val p = anim.value
                pts.forEachIndexed { i, v ->
                    val per = ((p * pts.size) - i).coerceIn(0f, 1f)
                    val h = plot * v * per
                    drawRoundRect(
                        color = ramp[i % ramp.size],
                        topLeft = Offset(gap + i * (bw + gap), size.height - h),
                        size = Size(bw, h),
                        cornerRadius = corner,
                    )
                }
                labels.forEach { drawText(it.layout, topLeft = it.offset) }
            }
        },
    )
}

/** 热力条：24h 逐格淡入。色阶 = 原型 .h0..h5，越活跃越深（00-shell.html:496-501）。 */
@Composable
fun HeatBar(
    values: List<Float>,
    modifier: Modifier = Modifier,
    levels: Int = 6,
    animated: Boolean = rememberMotionEnabled(),
) {
    val t = LocalDesignTokens.current
    val ramp = t.heatRamp
    val anim = chartAnim(values, animated, t.durChartFast)
    Spacer(
        modifier.drawWithCache {
            if (values.isEmpty()) {
                onDrawBehind { }
            } else {
                val gap = 2.dp.toPx()
                val cw = (size.width - gap * (values.size - 1)) / values.size
                val max = values.max().takeIf { it > 0f } ?: 1f
                val steps = (levels - 1).coerceAtLeast(1)
                val last = (ramp.size - 1).coerceAtLeast(0)
                // 色阶与格宽只与数据和尺寸有关 → 缓存；每帧只乘淡入进度
                val cells = values.map { v ->
                    val level = ((v / max) * steps).toInt().coerceIn(0, steps)
                    ramp[(level * last) / steps]
                }
                val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                onDrawBehind {
                    val p = anim.value
                    cells.forEachIndexed { i, cell ->
                        val per = ((p * cells.size) - i).coerceIn(0f, 1f)
                        // per 必须乘到色阶自身的 alpha 上（用 copy(alpha = per) 会覆盖色阶：
                        // 动画结束 per=1 后每格都变成 fg 100% 不透明，h0..h5 全丢 → 24 格同色满柱）
                        drawRoundRect(
                            color = cell.copy(alpha = cell.alpha * per),
                            topLeft = Offset(i * (cw + gap), 0f),
                            size = Size(cw, size.height),
                            cornerRadius = corner,
                        )
                    }
                }
            }
        },
    )
}

/** 柱顶数值是否直标：0 值柱不标（一排 0 压着 X 轴像噪点），见真机实测。 */
internal fun shouldLabelBarValue(value: Float): Boolean = value > 0f