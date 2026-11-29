package com.bsfeng.monitor.ui.overview

// 从 OverviewPeriodCards.kt 拆出：概览可复用小件 —— 图例行、「只看 X」筛选 chip、图表全屏载体
// （按面板剩余高度撑满）。卡片外壳留在 Cards 里，这里只放「行与浮层」这一层。

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartFullscreenHost
import com.bsfeng.monitor.ui.components.ChartFullscreenState
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.overview.period.PeriodSeries
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade
import com.bsfeng.monitor.ui.theme.monitorMonoBadge

/** 「只看 X」筛选 chip（整颗可点 = 清除）。 */
@Composable
internal fun PeriodFilterChip(
    category: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    chipTag: String = "",
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val shape = RoundedCornerShape(t.radiusPill)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .height(t.tapMin)
                .clip(shape)
                .background(t.fgFade(7))
                .border(1.dp, t.fgFade(24), shape)
                .then(if (chipTag.isEmpty()) Modifier else Modifier.testTag(chipTag))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    haptic(HapticTone.LIGHT)
                    onClear()
                }
                .padding(horizontal = t.space3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.space1),
        ) {
            Text("只看 " + category, style = MaterialTheme.typography.labelMedium, color = t.fg, maxLines = 1)
            Icon(
                Icons.Filled.Close,
                contentDescription = "清除「只看" + category + "」筛选",
                tint = t.fg2,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * 概览图表全屏（与 s07 同一载体）：图形按面板剩余高度撑满。
 *
 * 为什么按约束高而不是固定 2×chartH：真机实测过 s07 的「面板变大、图没变」，
 * 全屏语义就是「把图看大」，高度必须由面板给。
 */
@Composable
internal fun OverviewChartFullscreen(
    state: ChartFullscreenState,
    title: String,
    series: PeriodSeries,
    kind: ChartFrameKind,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val t = LocalDesignTokens.current
    ChartFullscreenHost(
        state = state,
        title = title,
        closeTag = "s01-fullscreen-close",
        panelTag = "s01-fullscreen",
    ) {
        Column(Modifier.fillMaxWidth().weight(1f)) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                ChartFrame(
                    values = series.values(),
                    xLabels = series.buckets.map { it.label },
                    kind = kind,
                    title = "",
                    unit = "单位 " + periodUnitOf(series.metric),
                    valueLabels = ChartValueLabels.Peak,
                    compactAxis = true,
                    height = maxHeight,
                    onIndexTap = onSelect,
                    onIndexDrag = onSelect,
                    selectedIndex = selected.takeIf { it >= 0 },
                )
            }
            if (selected >= 0) {
                Text(
                    periodReadoutOf(series, selected),
                    style = MaterialTheme.typography.bodySmall,
                    color = t.fg,
                    modifier = Modifier.fillMaxWidth().padding(top = t.space2),
                )
            }
        }
    }
}

/**
 * 主图读数行的存活口径（1.6s）：与 s07 一致，三档共用。
 *
 * 实际清除由调用点用 LaunchedEffect(selected) + delay 完成 —— 状态机留在 pane，
 * 这里只给时长常量，避免两头各写一个数字。
 */
internal const val S01_CHART_READOUT_HOLD_MS: Long = 1_600
/** 记录类型 → 中文标签（与实时页同一口径；集中一处，别在环 / 图例里各写一份）。 */
internal fun recordTypeLabelOf(type: com.bsfeng.monitor.domain.model.RecordType): String =
    com.bsfeng.monitor.ui.live.recordTypeLabel(type)
