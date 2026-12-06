package com.bsfeng.monitor.ui.device

// s29 设备使用：「分应用流量」卡（图例 + 4 行双色堆叠条 + 未授权态 + 脚注）。
//
// 一条流量 = 移动 + WiFi 两段，叠在同一根里（移动实色、WiFi 同色 42% 浅档），按最大应用归一：
// 拆成两根条时「这个应用总量多少」要用户自己做加法，而总量恰恰是这张图要回答的问题。
//
// 未授权态与图例 / 排行互斥：没有「使用情况访问」时系统读不到按 uid 的流量，
// 写「合计 0 MB」是假数字，改给一条说明 + 一个直达系统设置页的入口。

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import com.bsfeng.monitor.device.AppTraffic
import com.bsfeng.monitor.ui.AppButton
import com.bsfeng.monitor.ui.AppButtonVariant
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade

/** WiFi 段的浅档（原型 color-mix(chart-2 42%, transparent)）。 */
private const val WIFI_ALPHA = 0.42f

/** 分应用流量卡。 */
@Composable
internal fun TrafficCard(
    state: DeviceUsageUiState,
    modifier: Modifier,
    rankModifier: Modifier,
    onGrantUsageAccess: (() -> Unit)? = null,
) {
    val t = LocalDesignTokens.current
    val mobile = state.trafficMobileBytes
    val wifi = state.trafficWifiBytes
    val granted = state.hasUsageAccess
    // 原型 .s29-flow-wifi：同一数据色的浅档，不引入第二种色
    val wifiColor = t.chart2.copy(alpha = WIFI_ALPHA)
    AppCard(modifier = modifier) {
        // 未授权时「合计 0 MB」是假数字，改记「待授权」
        CardHead(
            title = "分应用流量",
            icon = Icons.Outlined.BarChart,
            meta = if (granted) "合计 " + formatTrafficSize(mobile + wifi) else "待授权",
        )
        if (granted) {
            Spacer(Modifier.height(t.space1))
            TrafficLegend(mobile = mobile, wifi = wifi, wifiColor = wifiColor)
        }
        Spacer(Modifier.height(t.space2))
        when {
            !granted -> GrantBlock(onGrantUsageAccess)
            state.traffic.isEmpty() -> Text(
                "窗口内没有流量记录。",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
            )

            else -> TrafficRank(state = state, wifiColor = wifiColor, modifier = rankModifier)
        }
        Spacer(Modifier.height(t.space2))
        Note("条形按最大应用归一 · 含后台流量；移动与 WiFi 分开计、不互相抵减。")
    }
}

/** 卡底说明（原型 .s29-note）：口径一句话，弱化色。 */
@Composable
internal fun Note(text: String) {
    val t = LocalDesignTokens.current
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = t.muted,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 图例：移动（实色）/ WiFi（浅档）+ 各自数值。 */
@Composable
private fun TrafficLegend(mobile: Long, wifi: Long, wifiColor: Color) {
    val t = LocalDesignTokens.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space3),
    ) {
        LegendItem(t.chart2, "移动 " + formatTrafficSize(mobile))
        LegendItem(wifiColor, "WiFi " + formatTrafficSize(wifi))
    }
}

/** 图例一项：圆点（装饰）+ 文本。 */
@Composable
private fun LegendItem(color: Color, text: String) {
    val t = LocalDesignTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space1),
    ) {
        Box(Modifier.size(t.space2).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelSmall, color = t.muted, maxLines = 1)
    }
}

/** 未授权态：一句说明 + 「去授权」（跳系统「使用情况访问」页，返回后由页面刷新）。 */
@Composable
private fun GrantBlock(onGrantUsageAccess: (() -> Unit)?) {
    val t = LocalDesignTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(t.space2)) {
        Text(
            "需要「使用情况访问」授权后才能按应用拆分流量。",
            style = MaterialTheme.typography.bodySmall,
            color = t.muted,
        )
        if (onGrantUsageAccess != null) {
            AppButton(
                text = "去授权",
                onClick = onGrantUsageAccess,
                variant = AppButtonVariant.Ghost,
                modifier = Modifier.testTag("s29-flow-grant"),
            )
        }
    }
}

/** 4 行流量排行：名称 96dp / 双段条 / 合计 64dp。 */
@Composable
private fun TrafficRank(state: DeviceUsageUiState, wifiColor: Color, modifier: Modifier) {
    val maxTotal = state.traffic.firstOrNull()?.totalBytes ?: 0L
    Column(Modifier.fillMaxWidth().then(modifier)) {
        state.traffic.forEachIndexed { index, traffic ->
            TrafficRankRow(
                traffic = traffic,
                maxTotalBytes = maxTotal,
                wifiColor = wifiColor,
                modifier = Modifier.testTag("s29-flow-rank-" + state.period.key + "-" + index),
            )
        }
    }
}

/** 流量排行一行。 */
@Composable
private fun TrafficRankRow(
    traffic: AppTraffic,
    maxTotalBytes: Long,
    wifiColor: Color,
    modifier: Modifier,
) {
    val t = LocalDesignTokens.current
    val (mobileFraction, wifiFraction) = trafficFractions(traffic, maxTotalBytes)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = t.tapMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        RankNameCell(packageName = traffic.packageName, appName = traffic.appName, width = RANK_NAME_W)
        Box(
            Modifier
                .weight(1f)
                .height(t.space2)
                .clip(RoundedCornerShape(t.radiusPill))
                .background(t.fgFade(8)),
        ) {
            Row(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth((mobileFraction + wifiFraction).coerceIn(0f, 1f))
                    .clip(RoundedCornerShape(t.radiusPill)),
            ) {
                if (traffic.mobileBytes > 0L) {
                    Box(
                        Modifier
                            .weight(traffic.mobileBytes.toFloat())
                            .fillMaxHeight()
                            .background(t.chart2),
                    )
                }
                if (traffic.wifiBytes > 0L) {
                    Box(
                        Modifier
                            .weight(traffic.wifiBytes.toFloat())
                            .fillMaxHeight()
                            .background(wifiColor),
                    )
                }
            }
        }
        RankValueCell(formatTrafficSize(traffic.totalBytes), RANK_VALUE_W)
    }
}
