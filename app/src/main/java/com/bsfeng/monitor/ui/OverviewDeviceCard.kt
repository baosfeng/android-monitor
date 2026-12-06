package com.bsfeng.monitor.ui

// s01 概览「设备使用」摘要卡（原型 s01-今日概览 #s01-device 区块）：
// 今日屏幕时长 + 较昨日增减 + 近 7 日迷你走势 + 充电/流量/充电次数三格 + 进设备使用页入口。
//
// 取代了快捷区里那条「设备使用 · 今日屏幕 X」按钮（锚点 s01-quick-device 已退役）：
// 入口从一行文字升级成带数值的卡片，且把 s29 最有用的三个量提前到概览。

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.Badge
import com.bsfeng.monitor.ui.components.BadgeTone
import com.bsfeng.monitor.ui.components.Sparkline
import com.bsfeng.monitor.ui.device.formatDurationShort
import com.bsfeng.monitor.ui.device.formatTrafficSize
import com.bsfeng.monitor.ui.live.CardHead
import com.bsfeng.monitor.ui.live.MetaText
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.sparkHeight

/**
 * 设备使用摘要卡：今日屏幕时长（大数字）+ 较昨日 + 7 日走势 + 三格 + 入口。
 *
 * 数据在卡内自查（[loadDeviceCard]），不进概览 VM：概览 VM 的今日口径是事件量，
 * 掺进 8 天 APP_USAGE 与流量查询会让它的轮询变重，而这张卡的值一天只变几次。
 */
@Composable
internal fun OverviewDeviceCard(
    onOpenDevice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(DeviceCardState()) }
    LaunchedEffect(Unit) { state = loadDeviceCard(context) }
    OverviewDeviceCardContent(
        state = state,
        onOpenDevice = onOpenDevice,
        modifier = modifier,
    )
}

/** 纯渲染：状态由调用方给，方便在概览其它入口复用时不必再查一次库。 */
@Composable
internal fun OverviewDeviceCardContent(
    state: DeviceCardState,
    onOpenDevice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    AppCard(modifier.testTag("s01-device")) {
        CardHead("设备使用", "今日 · 屏幕时长")
        Spacer(Modifier.height(t.space3))
        if (!state.hasData) {
            MetaText(
                if (state.loaded) {
                    "今天还没有屏幕使用记录"
                } else {
                    "正在读取设备使用…"
                },
            )
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    text = formatDurationShort(state.todayScreenMs),
                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                    color = t.fg,
                    modifier = Modifier.weight(1f).testTag("s01-device-screen"),
                )
                Badge(
                    text = deltaLabel(state),
                    tone = if (state.deltaMinutes > 0) BadgeTone.Warn else BadgeTone.Neutral,
                    modifier = Modifier.testTag("s01-device-delta"),
                )
            }
            Spacer(Modifier.height(t.space3))
            MetaText("近 7 日每日屏幕时长")
            Spacer(Modifier.height(t.space1))
            Sparkline(
                values = state.weekScreenMs.map { it / 60_000f },
                modifier = Modifier.fillMaxWidth().height(t.sparkHeight).testTag("s01-device-trend"),
            )
            Spacer(Modifier.height(t.space3))
            Row(
                Modifier.fillMaxWidth().testTag("s01-device-kpis"),
                horizontalArrangement = Arrangement.spacedBy(t.space2),
            ) {
                DeviceStatCell("充电", formatDurationShort(state.chargeMsToday).ifBlank { "—" }, Modifier.weight(1f))
                DeviceStatCell(
                    "流量",
                    state.trafficBytes?.let { formatTrafficSize(it) } ?: "—",
                    Modifier.weight(1f),
                )
                DeviceStatCell(
                    "充电次数",
                    if (state.chargeCountToday > 0) state.chargeCountToday.toString() + " 次" else "—",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(t.space3))
            GhostTextButton(
                text = "查看设备使用 · 趋势与应用排行",
                modifier = Modifier.testTag("s01-device-open"),
                onClick = onOpenDevice,
            )
        }
    }
}

/** 三格之一：标签 + 等宽数值，底用 surface-warm 与卡片正文区分（原型 .kpi 档）。 */
@Composable
private fun DeviceStatCell(label: String, value: String, modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    Column(
        modifier
            .background(t.surfaceWarm, RoundedCornerShape(t.radiusMd))
            .padding(horizontal = t.space2, vertical = t.space2),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = t.muted,
        )
        Spacer(Modifier.height(t.space1))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = t.fg,
        )
    }
}

/** 「较昨日 +18 分」/「较昨日 −1 时 2 分」/「较昨日持平」；分钟级不显示秒。 */
internal fun deltaLabel(state: DeviceCardState): String {
    if (state.deltaMinutes == 0L) return "较昨日持平"
    val sign = if (state.deltaMinutes > 0) "+" else "−"
    val abs = kotlin.math.abs(state.deltaMinutes)
    val body = if (abs < 60) "$abs 分" else "${abs / 60} 时 ${abs % 60} 分"
    return "较昨日 $sign$body"
}