package com.bsfeng.monitor.ui.components

// 分组柱：每组若干柱（series），按分类色板取色。补「逐组读数」：每组若有若干柱，数值由调用方
// 自己解释（基元只回组下标）。分组几何与既有实现一致，默认不挂手势 = 既有调用点零影响。

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.chartRamp

/** 组间距占整宽的比例（与绘制同源：命中换算必须与柱子几何一致）。 */
private const val GROUP_GAP_RATIO = 0.08f

/**
 * 组下标命中：与绘制共用 [GROUP_GAP_RATIO] 与组宽换算。
 *
 * 为什么要独立成纯函数：绘制在 `drawWithCache` 的 build 块里、命中在 `pointerInput` 里，
 * 两处各写一份组宽公式，改一处就会「点到的组」与「画出的组」错位半组（s07 本周双柱实测）。
 */
internal fun groupedBarGroupAt(x: Float, width: Float, groups: Int): Int? {
    if (groups <= 0 || width <= 0f) return null
    val groupGap = width * GROUP_GAP_RATIO
    val groupWidth = (width - groupGap * (groups + 1)) / groups
    if (groupWidth <= 0f) return null
    val local = (x - groupGap) / (groupWidth + groupGap)
    return local.toInt().coerceIn(0, groups - 1)
}

/**
 * 分组柱状图：每组若干柱（series），颜色按分类色板 chartRamp。
 * 适用于同一维度下多系列对比（如不同 provider 或不同访问类型）。
 *
 * @param onGroupTap 点某组（组下标）；null = 不响应点击（默认，既有调用点零影响）
 * @param onGroupDrag 横向拖动连续回调组下标；纵向拖动不接管，外层列表照常滚动
 * @param onGroupDragEnd 拖动结束（抬手）一次回调，做「按住看数、抬起收起」
 * @param selectedIndex 选中组（外面联动高亮）；null = 无选中（默认不改既有图形）
 */
@Composable
fun GroupedBarChart(
    groups: List<List<Float>>,
    modifier: Modifier = Modifier,
    animated: Boolean = rememberMotionEnabled(),
    onGroupTap: ((Int) -> Unit)? = null,
    onGroupDrag: ((Int) -> Unit)? = null,
    onGroupDragEnd: (() -> Unit)? = null,
    selectedIndex: Int? = null,
) {
    val t = LocalDesignTokens.current
    val anim = chartAnim(groups, animated, t.durChartFast)
    val gestures = Modifier.then(
        when {
            onGroupTap == null && onGroupDrag == null -> Modifier
            onGroupDrag == null -> Modifier.pointerInput(groups.size) {
                detectTapGestures { offset ->
                    onGroupTap?.let { tap ->
                        groupedBarGroupAt(offset.x, size.width.toFloat(), groups.size)?.let(tap)
                    }
                }
            }
            else -> Modifier.pointerInput(groups.size) {
                detectChartTapAndDrag(
                    groups.size,
                    onGroupTap,
                    onGroupDrag,
                    onDragEnd = onGroupDragEnd,
                    hitTest = { position ->
                        groupedBarGroupAt(position.x, size.width.toFloat(), groups.size)
                    },
                )
            }
        },
    )
    Spacer(
        modifier.then(gestures).drawWithCache {
            val all = groups.flatMap { it }
            val max = all.maxOrNull()?.takeIf { it > 0f } ?: 1f
            val groupGap = size.width * GROUP_GAP_RATIO
            val barGap = 2.dp.toPx()
            val groupWidth = (size.width - groupGap * (groups.size + 1)) / groups.size.coerceAtLeast(1)
            val seriesCount = groups.maxOfOrNull { it.size } ?: 0
            val barWidth = if (seriesCount == 0) 0f else (groupWidth - barGap * (seriesCount + 1)) / seriesCount
            onDrawBehind {
                gridLines(t.border, 4)
                if (groups.isEmpty()) return@onDrawBehind
                // 选中组：先铺一条淡底（fg 7%），柱色不变、位置一目了然（与 BarChart 同一口径）
                val picked = selectedIndex
                if (picked != null && picked in groups.indices) {
                    drawRoundRect(
                        color = t.fg.copy(alpha = t.fg.alpha * 0.07f),
                        topLeft = Offset(groupGap * (picked + 1) + groupWidth * picked - barGap, 0f),
                        size = Size(groupWidth + barGap * 2f, size.height),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    )
                }
                val p = anim.value
                groups.forEachIndexed { gi, series ->
                    val gx = groupGap * (gi + 1) + groupWidth * gi
                    series.forEachIndexed { si, value ->
                        val color = t.chartRamp.getOrElse(si) { t.chartSeq }
                        val h = size.height * ((value / max).coerceIn(0f, 1f)) * p
                        val x = gx + barGap * (si + 1) + barWidth * si
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(x, size.height - h),
                            size = Size(barWidth.coerceAtLeast(0f), h),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                    }
                }
            }
        },
    )
}