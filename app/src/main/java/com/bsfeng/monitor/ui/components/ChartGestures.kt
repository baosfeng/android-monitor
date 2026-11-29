package com.bsfeng.monitor.ui.components

// 从 ui/components/ChartFrame.kt 拆出：图表手势与命中口径 —— 均分命中 chartIndexAt、点击/拖动判定
// detectChartTapAndDrag（含环图自定义命中与抬手回调）。负责「点这根柱 / 按住横向拖动看数」。
// 为什么单独成文件：ChartFrame 已到行数上限，且 DualLineChartFrame / 环形图共用这套判定；
// 放在外壳文件里会让两条无关的图种互相牵动。

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * 环形 / 扇形图的命中：位置 → 分片下标；落在中心空洞、环带以外或空数据时返回 null。
 *
 * 与均分的 [chartIndexAt] 不同，环上没有「桶」而是按**角度**分段，且只认环带那一圈：
 * 否则整张卡片（含中心数字与四周留白）都成了分片按钮，误触把读数刷成别的分类。
 *
 * @param strokePx 环宽（像素）：命中带 = 半径 ± 半个环宽
 * @param segments 分片数值（与绘制同一份顺序与总和口径）
 */
internal fun ringIndexAt(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    strokePx: Float,
    segments: List<Float>,
): Int? {
    if (segments.isEmpty() || width <= 0f || height <= 0f) return null
    val radius = (minOf(width, height) - strokePx) / 2f
    val centerX = width / 2f
    val centerY = height / 2f
    val distance = hypot(x - centerX, y - centerY)
    if (distance < radius - strokePx / 2f || distance > radius + strokePx / 2f) return null
    // 12 点方向为 0°，顺时针累加（与绘制起点 startAngle = -90° 同一口径）
    val degrees = Math.toDegrees(atan2((y - centerY).toDouble(), (x - centerX).toDouble()))
    val angle = ((degrees + 90.0) % 360.0 + 360.0) % 360.0
    val total = segments.sum().takeIf { it > 0f } ?: return null
    var cursor = 0.0
    segments.forEachIndexed { index, value ->
        cursor += 360.0 * value / total
        if (angle < cursor) return index
    }
    // 浮点累加可能差最后一个分片的尾巴（angle ≈ 360 时）：归到最后一片，不吞掉这次点击
    return segments.lastIndex
}

/**
 * 绘图区 x → 桶下标：点击与拖动共用这一条均分口径（[DualLineChartFrame] 同用）。
 *
 * 两条手势路径各写一份的话，拖到绘图区边缘时点击与拖动会指向不同柱（一边 floor、一边 round）；
 * 这里只有一处换算，柱 / 折线 / 面积的落点口径因此一致。
 */
internal fun chartIndexAt(x: Float, width: Int, count: Int): Int {
    if (count <= 0 || width <= 0) return 0
    return (x / width * count).toInt().coerceIn(0, count - 1)
}

/**
 * 图表手势：横向拖动连续回调桶下标，原地轻点回调一次。
 *
 * **为什么不直接用 detectDragGestures**：它过了触摸阈值就 consume 后续全部事件，图表放在
 * 竖向滚动列表里时整段拖动会把列表锁死（列表滑不动）。这里先「只看不消费」累计位移：
 * 横向超过阈值且大于纵向才接管并 consume；纵向先到阈值就整个放弃，一个事件都不消费。
 *
 * **为什么横向接管后外层滚动不会跟着动**：Compose 指针事件的 Main pass 由内向外派发，图表（子节点）
 * 先于外层 scrollable 收到 change 并标记已消费；外层拖动检测的 `isConsumed` 检查随即取消，
 * 于是纵向滚动只在「纵向先动」时生效，两者互不抢。
 *
 * 判定细节：方向在过阈值那一刻锁定（之后上下漂移不改判，避免拖到一半读数跳走，与系统
 * ScrollView 的方向锁定同口径）；拖动期间每帧回调，读数连续跟手；抬起后不再补一次点击。
 */
internal suspend fun PointerInputScope.detectChartTapAndDrag(
    count: Int,
    onTap: ((Int) -> Unit)?,
    onDrag: ((Int) -> Unit)?,
    /**
     * 拖动结束回调（抬手那一刻一次）。给「按住看数、抬起收起」的读数行用；
     * null = 不通知，既有调用点行为不变。
     */
    onDragEnd: (() -> Unit)? = null,
    /**
     * 命中口径：位置 → 桶下标。null 走横向均分 [chartIndexAt]（柱 / 折线 / 面积同一口径）；
     * 环图这类非均分图形传自定义实现，返回 null 表示没落在可分区域（读数保持不动）。
     */
    hitTest: ((Offset) -> Int?)? = null,
) {
    // 均分命中下 count 就是可点桶数；自定义命中（环图）由 hitTest 自己判空，不靠 count 短路
    if (count <= 0 && hitTest == null) return
    /**
     * 点击与拖动共用这一处换算：两条路径各写一份会指向不同桶（见 [chartIndexAt] 注释）。
     * 自定义命中（环图）落空时返回 null —— 此时读数保持不动，也不能补一次点击。
     */
    fun indexAt(position: Offset): Int? = if (hitTest != null) {
        hitTest.invoke(position)
    } else {
        chartIndexAt(position.x, size.width, count)
    }
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        var dx = 0f
        var dy = 0f
        var dragging = false
        var released = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id }
            // 指针被上层或系统接管（change 消失 / 已被消费）：本次手势让给别的消费方
            if (change == null || change.isConsumed) {
                released = true
                break
            }
            if (!change.pressed) {
                // 拖动结束：吃掉这次抬起，避免外层把「拖完松手」再判成一次点击
                if (dragging) {
                    change.consume()
                    onDragEnd?.invoke()
                }
                break
            }
            dx += change.position.x - change.previousPosition.x
            dy += change.position.y - change.previousPosition.y
            if (!dragging) {
                when {
                    abs(dx) > slop && abs(dx) > abs(dy) -> dragging = true
                    abs(dy) > slop -> {
                        released = true
                        break
                    }
                }
            }
            if (dragging) {
                change.consume()
                indexAt(change.position)?.let { index -> onDrag?.invoke(index) }
            }
        }
        if (!dragging && !released) {
            indexAt(down.position)?.let { index -> onTap?.invoke(index) }
        }
    }
}