package com.bsfeng.monitor.ui

// s03 档位化后的共用件：趋势卡全屏面板 + 「方式构成」环卡 + 加载更早按钮。
// 从 AdScreen.kt 拆出：那块已接近 800 行，再往里塞环与全屏会继续长。

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartFullscreenHost
import com.bsfeng.monitor.ui.components.ChartFullscreenState
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.live.CardHead
import com.bsfeng.monitor.ui.live.MetaText
import com.bsfeng.monitor.ui.overview.OverviewRingCard
import com.bsfeng.monitor.ui.theme.LocalDesignTokens

/**
 * 趋势卡全屏面板（锚点 s03-fullscreen / 关闭键 s03-fullscreen-close）。
 *
 * 三档共用同一个面板（原型只有 #s03-fullscreen 一个），按档的按钮锚点由调用点给。
 */
@Composable
internal fun AdTrendFullscreen(
    state: ChartFullscreenState,
    title: String,
    values: List<Float>,
    labels: List<String>,
    xTickStep: Int? = null,
) {
    var selected by remember(values.size) { mutableIntStateOf(-1) }
    ChartFullscreenHost(
        state = state,
        title = title,
        closeTag = "s03-fullscreen-close",
        panelTag = "s03-fullscreen",
    ) {
        Column(Modifier.fillMaxWidth().weight(1f)) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                ChartFrame(
                    values = values,
                    xLabels = labels,
                    kind = ChartFrameKind.Bars,
                    title = "",
                    unit = "单位 次",
                    xTickStep = xTickStep,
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
 * 近 7 / 30 天的「方式构成」环卡（锚点 s03-method7d / s03-method30d + 图例 s03-legend7d / -30d）。
 *
 * 方式只有三类（规则 / 坐标兜底 / 无障碍），与顶部 chip 同源：点图例或分片即筛该方式，
 * 再点一次同项回到「全部」。
 */
@Composable
internal fun AdMethodRingCard(
    title: String,
    caption: String,
    legendTag: String,
    readoutTag: String,
    counts: Map<SkipMethod, Int>,
    selectedMethod: SkipMethod,
    onPickMethod: (SkipMethod) -> Unit,
    modifier: Modifier = Modifier,
    /** 卡容器锚点（s03-method7d / s03-method30d）：挂在满宽外层，卡片在内层吃 16。 */
    containerTag: String = "",
) {
    val t = LocalDesignTokens.current
    // 环只画有数据的方式（0 次的分片会在环上留一段莫名其妙的空白）
    val slices = SkipMethod.entries
        .filter { it != SkipMethod.ALL }
        .map { it to (counts[it] ?: 0) }
        .filter { it.second > 0 }
    val selectedLabel = if (selectedMethod == SkipMethod.ALL) null else selectedMethod.label
    Box(
        modifier.fillMaxWidth().then(
            if (containerTag.isEmpty()) Modifier else Modifier.testTag(containerTag),
        ),
    ) {
        Box(Modifier.padding(horizontal = t.space4)) {
            if (slices.isEmpty()) {
                AppCard {
                    CardHead(title, caption)
                    Spacer(Modifier.height(t.space3))
                    MetaText("本档还没有方式数据")
                }
            } else {
                OverviewRingCard(
                    title = title,
                    caption = caption,
                    slices = slices.map { TypeSlice(it.first.label, it.second) },
                    ringTag = "s03-method-ring",
                    legendTag = legendTag,
                    readoutTag = readoutTag,
                    selectedCategory = selectedLabel,
                    onSelectCategory = { label: String? ->
                        val next = if (label == null) {
                            SkipMethod.ALL
                        } else {
                            SkipMethod.entries.firstOrNull { it.label == label } ?: SkipMethod.ALL
                        }
                        onPickMethod(next)
                    },
                )
            }
        }
    }
}

/** 「加载更早」按钮（锚点 s03-loadmore7d / s03-loadmore30d）：真实分页，按 [step] 追加。 */
@Composable
internal fun AdLoadMore(
    anchorTag: String,
    remaining: Int,
    step: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    Column(
        modifier.fillMaxWidth().padding(horizontal = t.space4, vertical = t.space3),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GhostTextButton(
            text = if (remaining > 0) {
                "加载更早的 " + minOf(step, remaining) + " 条（还有 " + remaining + " 条）"
            } else {
                "已加载全部"
            },
            modifier = Modifier.testTag(anchorTag),
            onClick = onClick,
        )
    }
}