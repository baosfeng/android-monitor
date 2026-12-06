package com.bsfeng.monitor.ui.device

// s29 设备使用：一档的完整内容（趋势卡 + 三格 KPI + 应用时长卡 + 分应用流量卡）。
//
// 三档共用同一套骨架，只有数字与图表粒度不同（见 DeviceUsageTrend.kt / DeviceUsageApps.kt）。
// 电池卡不在这里：它固定近 7 日，挂在页面尾（DeviceUsageBattery.kt）。
//
// 锚点：趋势 s29-trend-<period>、三格容器 s29-kpis-<period>、三格各自 s29-kpi-flow / -charge / -drain
// （原型只在今日档逐格挂锚点，其余档位共用容器锚点）、
// 卡片 s29-apps-<period> / s29-flow-<period>、热条 s29-apps-hours-<period>、
// 排行 s29-apps-rank-<period> / s29-flow-rank-<period>、「其余」行 s29-apps-more-<period>。
// testTag 一律写字面量（门禁做静态扫描）。

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade

/** 流量拆分条高度（原型 .s29-kpi-split 的 5px，带布局语义，不随间距档位变）。 */
private val SPLIT_BAR_H = 5.dp

/** WiFi 段的浅档（原型 color-mix(chart-2 42%, transparent)）。 */
private const val SPLIT_WIFI_ALPHA = 0.42f

/** 一档的完整内容：趋势 → 三格 → 应用时长 → 分应用流量。 */
@Composable
internal fun UsagePeriodPane(
    state: DeviceUsageUiState,
    modifier: Modifier,
    onGrantUsageAccess: (() -> Unit)? = null,
) {
    val t = LocalDesignTokens.current
    val period = state.period
    val trendTag = when (period) {
        UsagePeriod.DAY -> Modifier.testTag("s29-trend-day")
        UsagePeriod.WEEK -> Modifier.testTag("s29-trend-week")
        UsagePeriod.MONTH -> Modifier.testTag("s29-trend-month")
    }
    val kpisTag = when (period) {
        UsagePeriod.DAY -> Modifier.testTag("s29-kpis-day")
        UsagePeriod.WEEK -> Modifier.testTag("s29-kpis-week")
        UsagePeriod.MONTH -> Modifier.testTag("s29-kpis-month")
    }
    val appsTag = when (period) {
        UsagePeriod.DAY -> Modifier.testTag("s29-apps-day")
        UsagePeriod.WEEK -> Modifier.testTag("s29-apps-week")
        UsagePeriod.MONTH -> Modifier.testTag("s29-apps-month")
    }
    val appsHoursTag = when (period) {
        UsagePeriod.DAY -> Modifier.testTag("s29-apps-hours-day")
        UsagePeriod.WEEK -> Modifier.testTag("s29-apps-hours-week")
        UsagePeriod.MONTH -> Modifier.testTag("s29-apps-hours-month")
    }
    val appsRankTag = when (period) {
        UsagePeriod.DAY -> Modifier.testTag("s29-apps-rank-day")
        UsagePeriod.WEEK -> Modifier.testTag("s29-apps-rank-week")
        UsagePeriod.MONTH -> Modifier.testTag("s29-apps-rank-month")
    }
    val appsMoreTag = when (period) {
        UsagePeriod.DAY -> Modifier.testTag("s29-apps-more-day")
        UsagePeriod.WEEK -> Modifier.testTag("s29-apps-more-week")
        UsagePeriod.MONTH -> Modifier.testTag("s29-apps-more-month")
    }
    val flowTag = when (period) {
        UsagePeriod.DAY -> Modifier.testTag("s29-flow-day")
        UsagePeriod.WEEK -> Modifier.testTag("s29-flow-week")
        UsagePeriod.MONTH -> Modifier.testTag("s29-flow-month")
    }
    val flowRankTag = when (period) {
        UsagePeriod.DAY -> Modifier.testTag("s29-flow-rank-day")
        UsagePeriod.WEEK -> Modifier.testTag("s29-flow-rank-week")
        UsagePeriod.MONTH -> Modifier.testTag("s29-flow-rank-month")
    }
    // 今日档的三格各挂一个固定锚点（原型只在今日档挂），其余档位共用容器锚点
    val kpiFlowTag = if (period == UsagePeriod.DAY) Modifier.testTag("s29-kpi-flow") else Modifier
    val kpiChargeTag = if (period == UsagePeriod.DAY) Modifier.testTag("s29-kpi-charge") else Modifier
    val kpiDrainTag = if (period == UsagePeriod.DAY) Modifier.testTag("s29-kpi-drain") else Modifier

    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(t.space3),
    ) {
        TrendCard(state = state, modifier = trendTag)
        UsageKpis(
            state = state,
            modifier = kpisTag,
            flowModifier = kpiFlowTag,
            chargeModifier = kpiChargeTag,
            drainModifier = kpiDrainTag,
        )
        AppsCard(
            state = state,
            modifier = appsTag,
            hoursModifier = appsHoursTag,
            rankModifier = appsRankTag,
            moreModifier = appsMoreTag,
        )
        TrafficCard(
            state = state,
            modifier = flowTag,
            rankModifier = flowRankTag,
            onGrantUsageAccess = onGrantUsageAccess,
        )
    }
}

/** 三格：流量 / 充电 / 放电（等宽 3 列，卡片 18 圆角 + 1px 描边 + 12 内边距）。 */
@Composable
private fun UsageKpis(
    state: DeviceUsageUiState,
    modifier: Modifier,
    flowModifier: Modifier,
    chargeModifier: Modifier,
    drainModifier: Modifier,
) {
    val t = LocalDesignTokens.current
    // 三格等高：每格都保留拆分条那一槽（没有拆分条的格用等高空白占位），
    // 于是三格的标签 / 数值 / 副行落在同一基线上，不需要再去量高度
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        FlowKpiTile(state, Modifier.weight(1f).then(flowModifier))
        KpiTile(
            label = "充电",
            icon = Icons.Outlined.Bolt,
            ink = t.chart4Ink,
            value = formatDurationShort(state.chargeDurationMs),
            sub = chargeSub(state),
            modifier = Modifier.weight(1f).then(chargeModifier),
        )
        KpiTile(
            label = "放电",
            icon = Icons.Outlined.Speed,
            ink = t.chart6Ink,
            value = formatRatePerHour(state.drainRatePerHour),
            // 最低电量只报本档窗口内的值：近 7 日的 29% 不能拿来当「今日最低」
            sub = lowestLabel(state.period) + "最低 " + formatLevel(state.lowestLevel),
            modifier = Modifier.weight(1f).then(drainModifier),
        )
    }
}

/** 「今日 / 7 日 / 30 日」：放电格与趋势卡的档位前缀。 */
private fun lowestLabel(period: UsagePeriod): String = when (period) {
    UsagePeriod.DAY -> "今日"
    UsagePeriod.WEEK -> "7 日"
    UsagePeriod.MONTH -> "30 日"
}

/** 充电格的副行：次数 + 是否进行中；一次都没有时直说，不写「0 次」。 */
private fun chargeSub(state: DeviceUsageUiState): String = when {
    state.chargeCount == 0 -> "窗口内无充电"
    state.chargeOpenCount > 0 -> state.chargeCount.toString() + " 次 · 进行中"
    else -> state.chargeCount.toString() + " 次"
}

/** 流量格：值 + 移动 / WiFi 双色小条 + 「移动 X」副行。 */
@Composable
private fun FlowKpiTile(state: DeviceUsageUiState, modifier: Modifier) {
    val t = LocalDesignTokens.current
    val mobile = state.trafficMobileBytes
    val wifi = state.trafficWifiBytes
    val total = mobile + wifi
    KpiTile(
        label = "流量",
        icon = Icons.Outlined.BarChart,
        ink = t.chart2Ink,
        // 没授权时系统读不到任何 uid 流量，写「0 MB」会被读成「确实没用流量」，与放电格的「—」同口径
        value = if (state.hasUsageAccess) formatTrafficSize(total) else "—",
        sub = if (state.hasUsageAccess) "移动 " + formatTrafficSize(mobile) else "移动 —",
        modifier = modifier,
        split = { SplitBar(mobile = mobile, wifi = wifi, total = total, wifiColor = t.chart2.copy(alpha = SPLIT_WIFI_ALPHA)) },
    )
}

/** 移动 / WiFi 双色小条：移动实色、WiFi 浅档，按各自占比分宽（合计为 0 时只剩轨道）。 */
@Composable
private fun SplitBar(mobile: Long, wifi: Long, total: Long, wifiColor: Color) {
    val t = LocalDesignTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(SPLIT_BAR_H)
            .clip(RoundedCornerShape(t.radiusPill))
            .background(t.fgFade(8)),
    ) {
        if (total > 0L && mobile > 0L) {
            Box(Modifier.weight(mobile.toFloat()).fillMaxHeight().background(t.chart2))
        }
        if (total > 0L && wifi > 0L) {
            Box(Modifier.weight(wifi.toFloat()).fillMaxHeight().background(wifiColor))
        }
    }
}

/** 一格 KPI 的外壳：标题行（图标 + 标签，彩色压暗档）+ 值 + 可选拆分条 + 副行。 */
@Composable
private fun KpiTile(
    label: String,
    icon: ImageVector,
    ink: Color,
    value: String,
    sub: String,
    modifier: Modifier,
    split: (@Composable () -> Unit)? = null,
) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(t.radiusLg)
    Column(
        modifier = modifier
            .clip(shape)
            .background(t.surface)
            .border(1.dp, t.borderSoft, shape)
            .padding(t.space3),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.space1),
        ) {
            // decorative：标签文字就在图标右侧，同一行不重复播报
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(ICON_IN_TILE))
            Text(label, style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
        }
        Spacer(Modifier.height(t.space1))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = t.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(t.space1))
        if (split != null) split() else Spacer(Modifier.height(SPLIT_BAR_H))
        Spacer(Modifier.height(t.space1 / 2))
        Text(
            sub,
            style = MaterialTheme.typography.labelSmall,
            color = t.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 卡内图标的边长（原型 .s29-kpi-k 的 svg 14px / 卡头 16px，归到 14 这一档）。 */
private val ICON_IN_TILE: Dp = 14.dp
