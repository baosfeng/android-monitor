package com.bsfeng.monitor.ui.components

// 从 ui/components/Charts.kt 拆出：占比类图表 —— RingChart（环形）、PieChart（实心扇形）、RingProgress（圆环进度）。负责「整体中各部分占比」的扇形绘制。

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.chartRamp

/**
 * 图表基元（原 ui/components/Charts.kt 的文件级约定，随拆分保留）：
 * 全部自绘 Canvas，零第三方图表/动画库（交互口径 §6）；绘制时长走 --dur-chart / --dur-chart-fast，
 * 只动几何与 opacity。
 *
 * 热路径（J4）：动画值 `Animatable` 只在 **绘制期** 读（drawWithCache 的 build 块在
 * observeReads 作用域内执行，状态失效只触发重绘、不触发重组）；Path / dashPathEffect 这类
 * 每帧重建的对象放进缓存块，仅 values 或 size 变化时重建。
 */

/** 选中分片的描边加重量（原型 li.is-on 的环分片 stroke-width 20 vs 默认）。 */
private val RING_HIGHLIGHT_EXTRA = 4.dp

/** 环形图：从 -90° 逐段扫出，段间错峰；可按分片点选（[onSegmentTap]）并加粗选中片（[highlightIndex]）。 */
@Composable
fun RingChart(
    segments: List<Float>,
    modifier: Modifier = Modifier,
    colors: List<Color>? = null,
    strokeWidth: Dp? = null,
    /** 环直径；默认 128.dp = token ring-size（128px→128dp），默认行为与改动前一致。 */
    size: Dp = 128.dp,
    centerLabel: String? = null,
    animated: Boolean = rememberMotionEnabled(),
    /**
     * 分片端点样式。默认 [StrokeCap.Round]（既有调用点不变）；厚环 + 占比很小的分片时改
     * [StrokeCap.Butt]：圆头端帽会让 9.5% 的一片看起来像 20%，端帽的圆弧在环内外两侧鼓出，
     * 读起来「不是同心环」（s07 分类构成实测）。
     */
    cap: StrokeCap = StrokeCap.Round,
    /**
     * 点分片回调（片下标）。默认 null = 不可点（既有调用点零影响）。
     *
     * 命中判定用 atan2 + 半径区间：只有落在环带（radius ± 半个环宽）上才算点到分片，
     * 点到中心空洞或环外不触发 —— 否则整张卡都变成了分片按钮。
     */
    onSegmentTap: ((Int) -> Unit)? = null,
    /** 选中分片：同一片再画一道加粗弧（描边加重），其余分片的淡化由 colors 在调用方处理。 */
    highlightIndex: Int? = null,
    /**
     * 按环拖动连续取分片（与 [onSegmentTap] 同一条命中口径：只认环带那一圈）。
     * 拖动期间每帧回调；纵向拖动不接管，外层列表照常滚动。null = 不响应拖动（默认零影响）。
     */
    onSegmentDrag: ((Int) -> Unit)? = null,
    /** 拖动结束（抬手）一次回调；配合 [onSegmentDrag] 做「按住看数、抬起收起」。 */
    onSegmentDragEnd: (() -> Unit)? = null,
) {
    val t = LocalDesignTokens.current
    val ramp = colors ?: t.chartRamp
    val sw = strokeWidth ?: 14.dp
    val track = t.borderSoft
    val anim = chartAnim(segments, animated, t.durChart)
    Box(modifier, contentAlignment = Alignment.Center) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(size)
                .then(
                    when {
                        // 拖动：命中口径与绘制同源（[ringIndexAt]），环带以外不抢事件、纵向放行给外层滚动
                        onSegmentDrag != null -> Modifier.pointerInput(segments, sw) {
                            val strokePx = sw.toPx()
                            detectChartTapAndDrag(
                                // 环上没有「桶」：count 只作占位，命中一律交给 hitTest
                                count = 1,
                                onTap = onSegmentTap,
                                onDrag = onSegmentDrag,
                                onDragEnd = onSegmentDragEnd,
                                hitTest = { position ->
                                    ringIndexAt(
                                        position.x, position.y,
                                        this.size.width.toFloat(), this.size.height.toFloat(),
                                        strokePx, segments,
                                    )
                                },
                            )
                        }
                        // 只点不拖：沿用 detectTapGestures（既有调用点行为不变）
                        onSegmentTap == null -> Modifier
                        else -> Modifier.pointerInput(segments, sw) {
                            detectTapGestures { offset ->
                                ringIndexAt(
                                    offset.x, offset.y,
                                    this.size.width.toFloat(), this.size.height.toFloat(),
                                    sw.toPx(), segments,
                                )?.let(onSegmentTap)
                            }
                        }
                    },
                )
                .drawWithCache {
                val strokePx = sw.toPx()
                val total = segments.sum().takeIf { it > 0f } ?: 1f
                // 段宽与取色只与数据有关，逐帧不变 → 缓存；每帧只按进度扫出
                val sweeps = segments.map { 360f * (it / total) }
                val starts = sweeps.runningFold(-90f) { acc, sweep -> acc + sweep }
                val plan = segments.mapIndexed { i, v ->
                    Triple(i, sweeps[i], ramp[i % ramp.size])
                }
                onDrawBehind {
                    val radius = (this.size.minDimension - strokePx) / 2f
                    val center = Offset(this.size.width / 2f, this.size.height / 2f)
                    drawCircle(track, radius = radius, center = center, style = Stroke(width = strokePx))
                    val p = anim.value
                    var start = -90f
                    plan.forEach { (i, sweep, color) ->
                        val per = ((p * plan.size) - i).coerceIn(0f, 1f)
                        if (per > 0f) {
                            drawArc(
                                color = color,
                                startAngle = start,
                                sweepAngle = sweep * per,
                                useCenter = false,
                                topLeft = Offset(center.x - radius, center.y - radius),
                                size = Size(radius * 2f, radius * 2f),
                                style = Stroke(width = strokePx, cap = cap),
                            )
                        }
                        start += sweep
                    }
                    // 选中分片：同角度再画一道加粗弧（描边加重，不改变其它分片）
                    val picked = highlightIndex
                    if (picked != null && picked in plan.indices && plan[picked].second > 0f) {
                        drawArc(
                            color = plan[picked].third,
                            startAngle = starts[picked],
                            sweepAngle = plan[picked].second,
                            useCenter = false,
                            topLeft = Offset(center.x - radius, center.y - radius),
                            size = Size(radius * 2f, radius * 2f),
                            style = Stroke(width = strokePx + RING_HIGHLIGHT_EXTRA.toPx(), cap = cap),
                        )
                    }
                }
            },
        )
        if (centerLabel != null) {
            Text(centerLabel, style = MaterialTheme.typography.titleMedium, color = t.fg)
        }
    }
}

/**
 * 扇形图（占比）：**实心**扇形，角度从 -90°（12 点方向）起算、顺时针，逐片错峰扫出。
 * 分片之间用卡片底色 [DesignTokens.surface] 描 2dp 缝隙（原型 .chart-pie .pie-slice 配方），
 * 因此相邻分片不会糊成一团。分片取色默认走**分类色板** [DesignTokens.chartRamp]
 * （跨主题固定，切主题时同一分类保持同色）——不要与序列色混用。
 *
 * 与 [RingChart] 的区别：这是实心饼、无中心文字（原型的扇形图数值放在外部图例里）；
 * 需要环形进度用 [RingProgress]。
 */
@Composable
fun PieChart(
    segments: List<Float>,
    modifier: Modifier = Modifier,
    colors: List<Color>? = null,
    /** 扇形直径；默认 128.dp = token ring-size，与 [RingChart] 一致。 */
    size: Dp = 128.dp,
    animated: Boolean = rememberMotionEnabled(),
) {
    val t = LocalDesignTokens.current
    val ramp = colors ?: t.chartRamp
    val seam = t.surface
    val anim = chartAnim(segments, animated, t.durChart)
    Spacer(
        modifier.fillMaxWidth().height(size).drawWithCache {
            val seamPx = PIE_SEAM.toPx()
            val total = segments.sum().takeIf { it > 0f } ?: 1f
            // 分片角度与取色只与数据有关 → 缓存；每帧只按进度扫出
            val plan = segments.mapIndexed { i, v ->
                Triple(i, 360f * (v.coerceAtLeast(0f) / total), ramp[i % ramp.size])
            }
            onDrawBehind {
                val radius = this.size.minDimension / 2f
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val topLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(radius * 2f, radius * 2f)
                val p = anim.value
                var start = -90f
                plan.forEach { (i, sweep, color) ->
                    val per = ((p * plan.size) - i).coerceIn(0f, 1f)
                    val sw = sweep * per
                    if (sw > 0f) {
                        drawArc(
                            color = color,
                            startAngle = start,
                            sweepAngle = sw,
                            useCenter = true,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Fill,
                        )
                        // 缝隙：再用卡片底色描 2dp 边（相邻两片各描一次，交界处即 2dp 缝）
                        drawArc(
                            color = seam,
                            startAngle = start,
                            sweepAngle = sw,
                            useCenter = true,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = seamPx),
                        )
                    }
                    start += sweep
                }
            }
        },
    )
}

/**
 * 圆环进度（预算使用率）：单弧 + 轨道。
 *
 * @param strokeWidth 环宽；null 取 [RingChart] 默认 14dp。小直径仪表（记账预算环 104dp，
 *   原型环宽 ≈8.7px）必须显式给小值，否则 14dp 会占掉近三成直径、孔径被压没。
 */
@Composable
fun RingProgress(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color? = null,
    centerLabel: String? = null,
    animated: Boolean = rememberMotionEnabled(),
    strokeWidth: Dp? = null,
) {
    RingChart(
        segments = listOf(fraction.coerceIn(0f, 1f), (1f - fraction).coerceIn(0f, 1f)),
        modifier = modifier,
        colors = listOf(color ?: LocalDesignTokens.current.accent, LocalDesignTokens.current.borderSoft),
        strokeWidth = strokeWidth,
        centerLabel = centerLabel,
        animated = animated,
    )
}