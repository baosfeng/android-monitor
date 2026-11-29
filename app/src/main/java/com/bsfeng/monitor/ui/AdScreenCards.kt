package com.bsfeng.monitor.ui

// 从 ui/AdScreen.kt 拆出：广告跳过页的单条记录详情面板。只接收渲染所需的值与回调，不持有状态。
// 摘要条 / 记录列表 / 趋势卡的实现留在 AdScreen.kt 内（页面结构与数据派生强耦合，拆出去反而要多传参数）。

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.bsfeng.monitor.ui.components.Badge
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.live.DetailRow
import com.bsfeng.monitor.ui.live.PLACEHOLDER
import com.bsfeng.monitor.ui.live.formatClockSec
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFullscreenHost
import com.bsfeng.monitor.ui.components.ChartValueLabels
import kotlinx.coroutines.delay

/** 单条跳过记录的详情面板内容（放在 BottomSheet 里，遮罩由 BottomSheet 承担）。 */
@Composable
internal fun AdRecordDetailContent(
    record: SkipRecord,
    onClose: () -> Unit,
    onCopySelector: () -> Unit,
) {
    val t = LocalDesignTokens.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = record.displayName + " · 跳过成功",
            style = MaterialTheme.typography.titleSmall,
            color = t.fg,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Badge(record.method.label + "匹配")
    }
    Spacer(Modifier.height(t.space3))
    DetailRow("发生时间", formatClockSec(record.timestampMs), first = true)
    DetailRow("命中规则", record.selector.ifBlank { PLACEHOLDER })
    DetailRow("响应耗时", record.costMs?.let { it.toString() + " ms" } ?: PLACEHOLDER)
    DetailRow(
        "结果",
        when (record.confirmed) {
            true -> "已进入正片 · 未误触"
            false -> "点击后广告仍在（未确认）"
            null -> "未复核"
        },
    )
    DetailRow("包名", record.packageName.ifBlank { PLACEHOLDER })
    Spacer(Modifier.height(t.space4))
    // 点击区 ≥44dp（M3 Button 默认最小高 40dp，不够）· 焦点环 2dp · 触感 LIGHT（口径「普通按钮 LIGHT」）
    val shape = RoundedCornerShape(t.radiusPill)
    val haptic = rememberHaptic()
    Row(horizontalArrangement = Arrangement.spacedBy(t.space3)) {
        OutlinedButton(
            onClick = {
                haptic(HapticTone.LIGHT)
                onClose()
            },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = t.tapMin)
                .keyboardFocusRing(shape),
            shape = shape,
        ) { Text("关闭", style = MaterialTheme.typography.labelLarge) }
        Button(
            onClick = {
                haptic(HapticTone.LIGHT)
                onCopySelector()
            },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = t.tapMin)
                .keyboardFocusRing(shape),
            shape = shape,
        ) { Text("复制选择器", style = MaterialTheme.typography.labelLarge) }
    }
}

/**
 * 今日逐时跳过柱（锚点 s03-chart24h / 全屏 s03-chart24h-fs）。
 *
 * 24 桶、6 格抽稀刻度（与原型 data-chart-tick="6" 一致）；点柱 / 横向拖动读数，松手 1.6s 后回落成合计。
 */
@Composable
internal fun AdHourlyChartCard(
    /** 逐时跳过次数（24 桶，0–23 时）。 */
    values: List<Float>,
    /** 桶标签（与 values 同长；今日是 "00".."23"）。 */
    labels: List<String>,
    fullscreen: com.bsfeng.monitor.ui.components.ChartFullscreenState? = null,
    onOpenRules: () -> Unit,
) {
    val t = LocalDesignTokens.current
    var selected by remember(values.size) { mutableIntStateOf(-1) }
    val total = values.sum().toInt()
    val title = "今日逐时跳过"
    LaunchedEffect(selected) {
        if (selected < 0) return@LaunchedEffect
        delay(AD_READOUT_HOLD_MS)
        selected = -1
    }
    AppCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = t.fg, maxLines = 1)
                Text(
                    "0–23 时 · 单位 次 · 横向拖动可跨桶读数",
                    style = MaterialTheme.typography.labelSmall,
                    color = t.muted,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            if (fullscreen != null) {
                com.bsfeng.monitor.ui.overview.PeriodIconAction(
                    contentDescription = title + "全屏",
                    modifier = Modifier.testTag("s03-chart24h-fs"),
                    onClick = fullscreen::open,
                )
            }
        }
        Spacer(Modifier.height(t.space3))
        ChartFrame(
            values = values,
            xLabels = labels,
            kind = com.bsfeng.monitor.ui.components.ChartFrameKind.Bars,
            title = "",
            unit = "单位 次",
            xTickStep = 6,
            valueLabels = com.bsfeng.monitor.ui.components.ChartValueLabels.Peak,
            compactAxis = true,
            onIndexTap = { selected = it },
            onIndexDrag = { selected = it },
            selectedIndex = selected.takeIf { it >= 0 },
        )
        Spacer(Modifier.height(t.space2))
        Text(
            if (selected >= 0) {
                labels.getOrNull(selected)?.let { label ->
                    label + " 时 · 跳过 " + (values.getOrNull(selected)?.toInt() ?: 0) +
                        " 次 · 本日合计 " + total + " 次"
                } ?: ""
            } else {
                "本日合计 " + total + " 次"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (selected >= 0) t.fg else t.meta,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (fullscreen != null) {
        ChartFullscreenHost(
            state = fullscreen,
            title = title,
            closeTag = "s03-fullscreen-close",
            panelTag = "s03-fullscreen",
        ) {
            Column(Modifier.fillMaxWidth().weight(1f)) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    ChartFrame(
                        values = values,
                        xLabels = labels,
                        kind = com.bsfeng.monitor.ui.components.ChartFrameKind.Bars,
                        title = "",
                        unit = "单位 次",
                        xTickStep = 6,
                        valueLabels = com.bsfeng.monitor.ui.components.ChartValueLabels.Peak,
                        compactAxis = true,
                        height = maxHeight,
                    )
                }
            }
        }
    }
}

/** 读数的保持时长（与 s01 / s07 同一手感）。 */
private const val AD_READOUT_HOLD_MS = 1_600L