package com.bsfeng.monitor.ui.device

// s29 设备使用：三格 KPI / 应用时长排行 / 分应用流量排行（电池卡见 DeviceUsageBattery.kt）。
//
// 排行条是新基元（原型 .s29-rank / .s29-flow-track）：轨道 + 填充，单色 token（chart-1）；
// 流量条在同一根里叠两段（移动实色 + WiFi 42% 浅色），因为「谁总量更大」要一眼读出来，
// 拆成两根条反而读不出总量。
//
// 锚点：KPI 容器 s29-kpis-<period>、卡片 s29-apps-<period> / s29-flow-<period>、
// 排行列表 s29-apps-rank-<period> / s29-flow-rank-<period>。testTag 一律写字面量（门禁做静态扫描）。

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.device.AppTraffic
import com.bsfeng.monitor.device.AppUsage
import com.bsfeng.monitor.ui.AppButton
import com.bsfeng.monitor.ui.AppButtonVariant
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.EdgeState
import com.bsfeng.monitor.ui.formatBytes
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade
import com.bsfeng.monitor.ui.theme.monitorMonoMeta
import com.bsfeng.monitor.ui.theme.monitorMonoValue

/** 原型 .s29-rank > li 的最小行高（--tap-min 44）：行不可点，但保持 44 的扫读节奏。 */
private val RANK_ROW_MIN_H = 44.dp

/** 原型 .s29-rank-name 的 max-width:112px。有布局语义的字面量，不随间距档位变。 */
private val RANK_NAME_MAX_W = 112.dp

/** 原型 .s29-rank-track / .s29-flow-track 的 height: var(--space-2) = 8。 */
private val TRACK_H = 8.dp

/** 一档的三格 KPI + 两张排行卡（电池卡不随档位变，挂在页面尾）。 */
@Composable
internal fun UsagePeriodPane(
    state: DeviceUsageUiState,
    modifier: Modifier,
    onGrantUsageAccess: (() -> Unit)? = null,
) {
    val t = LocalDesignTokens.current
    val period = state.period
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
    val appsRankTag = when (period) {
        UsagePeriod.DAY -> Modifier.testTag("s29-apps-rank-day")
        UsagePeriod.WEEK -> Modifier.testTag("s29-apps-rank-week")
        UsagePeriod.MONTH -> Modifier.testTag("s29-apps-rank-month")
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
    // 当日 KPI 的三个格子各有一个固定锚点（原型只在「今日」档挂），其余档位共用容器锚点
    val kpiScreenTag = if (period == UsagePeriod.DAY) Modifier.testTag("s29-kpi-screen") else Modifier
    val kpiFlowTag = if (period == UsagePeriod.DAY) Modifier.testTag("s29-kpi-flow") else Modifier
    val kpiChargeTag = if (period == UsagePeriod.DAY) Modifier.testTag("s29-kpi-charge") else Modifier

    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(t.space3),
    ) {
        UsageKpis(
            state = state,
            modifier = kpisTag,
            screenModifier = kpiScreenTag,
            flowModifier = kpiFlowTag,
            chargeModifier = kpiChargeTag,
        )
        UsageRankCard(state = state, modifier = appsTag, rankModifier = appsRankTag)
        TrafficRankCard(
            state = state,
            modifier = flowTag,
            rankModifier = flowRankTag,
            onGrantUsageAccess = onGrantUsageAccess,
        )
    }
}

/** 三格 KPI：屏幕时间 / 流量 / 充电。 */
@Composable
private fun UsageKpis(
    state: DeviceUsageUiState,
    modifier: Modifier,
    screenModifier: Modifier,
    flowModifier: Modifier,
    chargeModifier: Modifier,
) {
    val t = LocalDesignTokens.current
    val days = when (state.period) {
        UsagePeriod.DAY -> 1
        UsagePeriod.WEEK -> 7
        UsagePeriod.MONTH -> 30
    }
    // 近 7 / 30 日档给「日均」，今日档给总量 —— 与原型 s29 三档的 KPI 口径一致
    val screenMs = if (days == 1) state.totalUsageMs else state.totalUsageMs / days
    val screenLabel = if (days == 1) "屏幕时间" else "日均屏幕"
    // 档位条已经写明是 7 日还是 30 日，说明里不再重复前缀，只留「共 …」
    val screenSub = when (state.period) {
        UsagePeriod.DAY -> "前台停留累计"
        // 精确到分：折成「天」后 136 时 55 分与 136 时 30 分会同屏显示成「5 天 16 时」，读着像重复
        UsagePeriod.WEEK, UsagePeriod.MONTH -> "共 " + formatUsageCompact(state.totalUsageMs)
    }
    val trafficTotal = state.trafficMobileBytes + state.trafficWifiBytes
    val trafficValue = if (trafficTotal > 0L) formatBytes(trafficTotal) else "—"
    val trafficSub = when {
        trafficTotal > 0L -> "移动 " + formatBytes(state.trafficMobileBytes)
        state.hasUsageAccess -> "窗口内没有流量记录"
        else -> "需要「使用情况访问」授权"
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        UsageKpi(
            label = screenLabel,
            value = formatDurationShort(screenMs),
            sub = screenSub,
            modifier = Modifier.weight(1f).then(screenModifier),
        )
        UsageKpi(
            label = "流量",
            value = trafficValue,
            sub = trafficSub,
            modifier = Modifier.weight(1f).then(flowModifier),
        )
        UsageKpi(
            label = "充电",
            value = formatDurationShort(state.chargeDurationMs),
            // 真机 KPI 格内可用宽约 268px（≈97dp），「12 次 · 1 段进行中」会被 ellipsis 吃掉；
            // 同一时刻最多只有一段充电在进行，省掉数量不丢信息
            sub = if (state.chargeOpenCount > 0) {
                state.chargeCount.toString() + " 次 · 进行中"
            } else {
                state.chargeCount.toString() + " 次"
            },
            modifier = Modifier.weight(1f).then(chargeModifier),
        )
    }
}

/** 原型 .s29-kpi：surface 底 + 1px border-soft + radius-md + space-3 内边距。 */
@Composable
private fun UsageKpi(label: String, value: String, sub: String, modifier: Modifier) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(t.radiusMd)
    Column(
        modifier = modifier
            .clip(shape)
            .background(t.surface)
            .border(1.dp, t.borderSoft, shape)
            .padding(t.space3),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = t.muted, maxLines = 1)
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = t.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            sub,
            style = MaterialTheme.typography.labelSmall,
            color = t.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 应用时长排行（原型 s29「应用时长」卡）。 */
@Composable
private fun UsageRankCard(state: DeviceUsageUiState, modifier: Modifier, rankModifier: Modifier) {
    val t = LocalDesignTokens.current
    val longest = longestAppName(state.usage)
    AppCard(modifier = modifier) {
        CardHeadRow(
            title = "应用时长",
            meta = "Top " + state.usage.size + " · 共 " + formatUsageClock(state.totalUsageMs),
        )
        Spacer(Modifier.height(t.space2))
        if (state.usage.isEmpty()) {
            // 没有无障碍授权时流量与电池可能仍有数据：这一块单独说明，不让页面整体判空
            Text(
                "还没有应用时长记录，开启「实时监控」后开始累计。",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
            )
        } else {
            Column(
                Modifier.fillMaxWidth().then(rankModifier),
                verticalArrangement = Arrangement.spacedBy(t.space1),
            ) {
                val max = state.usage.firstOrNull()?.durationMs ?: 0L
                state.usage.forEachIndexed { index, app ->
                    UsageRankRow(
                        app = app,
                        maxDurationMs = max,
                        modifier = Modifier.testTag("s29-apps-rank-" + state.period.key + "-" + index),
                    )
                }
            }
            // 边界态：真实数据里出现超长应用名时给出说明；没有就不渲染（不占位、不造假数据）
            if (longest != null) {
                Spacer(Modifier.height(t.space2))
                EdgeState(
                    text = "超长应用名按行截断，数值与条形不裁切",
                    content = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                longest.appName,
                                style = MaterialTheme.typography.bodySmall,
                                color = t.fg2,
                                maxLines = 2,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(t.space3))
                            Text(
                                formatUsageCompact(longest.durationMs),
                                style = monitorMonoValue,
                                color = t.fg,
                            )
                        }
                    },
                )
            }
            Spacer(Modifier.height(t.space2))
            // 没有「其余」应用时整句不渲染：Top N 已覆盖全部，还写「其余 0 个合计 0 分」是噪声
            val restText = if (state.usageRestCount > 0) {
                "其余 " + state.usageRestCount + " 个应用合计 " + formatUsageCompact(state.usageRestMs) + "。"
            } else {
                ""
            }
            Note(restText + "时长按前台停留累计，同一 App 息屏后重新计时。")
        }
    }
}

/** 排行一行：应用名 + 轨道 + 时长。条宽按本组最大值归一（第一名拉满）。 */
@Composable
private fun UsageRankRow(app: AppUsage, maxDurationMs: Long, modifier: Modifier) {
    val t = LocalDesignTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RANK_ROW_MIN_H)
            .padding(horizontal = t.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        Row(
            Modifier.widthIn(max = RANK_NAME_MAX_W),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.space2),
        ) {
            // 装饰圆点：说明条形用哪个数据色，颜色本身不是信息
            Box(Modifier.size(t.space2).clip(CircleShape).background(t.chart1))
            Text(
                app.appName,
                style = MaterialTheme.typography.bodySmall,
                color = t.fg2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .weight(1f)
                .height(TRACK_H)
                .clip(RoundedCornerShape(t.radiusPill))
                .background(t.fgFade(8)),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(rankFraction(app.durationMs, maxDurationMs))
                    .clip(RoundedCornerShape(t.radiusPill))
                    .background(t.chart1),
            )
        }
        Text(
            formatUsageCompact(app.durationMs),
            style = monitorMonoMeta,
            color = t.fg2,
            maxLines = 1,
        )
    }
}

/** 分应用流量排行（原型 s29「分应用流量」卡）：同一根条里叠移动 + WiFi。 */
@Composable
private fun TrafficRankCard(
    state: DeviceUsageUiState,
    modifier: Modifier,
    rankModifier: Modifier,
    onGrantUsageAccess: (() -> Unit)? = null,
) {
    val t = LocalDesignTokens.current
    val mobile = state.trafficMobileBytes
    val wifi = state.trafficWifiBytes
    val granted = state.hasUsageAccess
    // 原型 .s29-flow-wifi: color-mix(chart-1 42%, transparent) —— 同一数据色的浅档，不引入第二种色
    val wifiColor = t.chart1.copy(alpha = 0.42f)
    AppCard(modifier = modifier) {
        // 未授权时「合计 0 B」是假数字，改记「待授权」；图例同理不出（0 B 的图例读不出东西）
        CardHeadRow(
            title = "分应用流量",
            meta = if (granted) "合计 " + formatBytes(mobile + wifi) else "待授权",
        )
        if (granted) {
            Spacer(Modifier.height(t.space1))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(t.space2),
            ) {
                LegendDot(t.chart1)
                Text(
                    "移动 " + formatBytes(mobile),
                    style = MaterialTheme.typography.labelSmall,
                    color = t.muted,
                )
                Spacer(Modifier.width(t.space2))
                LegendDot(wifiColor)
                Text(
                    "WiFi " + formatBytes(wifi),
                    style = MaterialTheme.typography.labelSmall,
                    color = t.muted,
                )
            }
        }
        Spacer(Modifier.height(t.space2))
        if (!granted) {
            // 授权入口下沉到卡内：整页空态只在「一条记录都没有」时出现，
            // 有使用记录却没授权时原先整页看不到任何可点的入口（真机复现）。
            Text(
                "需要「使用情况访问」授权后才能按应用拆分流量。",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
            )
            if (onGrantUsageAccess != null) {
                Spacer(Modifier.height(t.space2))
                AppButton(
                    text = "去授权",
                    onClick = onGrantUsageAccess,
                    variant = AppButtonVariant.Ghost,
                    modifier = Modifier.testTag("s29-flow-grant"),
                )
            }
        } else if (state.traffic.isEmpty()) {
            Text(
                "窗口内没有流量记录。",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
            )
        } else {
            Column(
                Modifier.fillMaxWidth().then(rankModifier),
                verticalArrangement = Arrangement.spacedBy(t.space1),
            ) {
                val maxTotal = state.traffic.firstOrNull()?.totalBytes ?: 0L
                state.traffic.forEachIndexed { index, traffic ->
                    TrafficRankRow(
                        traffic = traffic,
                        maxTotalBytes = maxTotal,
                        wifiColor = wifiColor,
                        modifier = Modifier.testTag("s29-flow-rank-" + state.period.key + "-" + index),
                    )
                }
            }
            Spacer(Modifier.height(t.space2))
            Note("按系统流量统计读取，含后台流量；移动数据与 WiFi 分开计、不互相抵减。")
        }
    }
}

/** 流量排行一行：应用名 + 双段条 + 合计。 */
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
            .heightIn(min = RANK_ROW_MIN_H)
            .padding(horizontal = t.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        Text(
            traffic.appName,
            style = MaterialTheme.typography.bodySmall,
            color = t.fg2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = RANK_NAME_MAX_W),
        )
        Box(
            Modifier
                .weight(1f)
                .height(TRACK_H)
                .clip(RoundedCornerShape(t.radiusPill))
                .background(t.fgFade(8)),
        ) {
            Row(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth((mobileFraction + wifiFraction).coerceAtMost(1f))
                    .clip(RoundedCornerShape(t.radiusPill)),
            ) {
                if (traffic.mobileBytes > 0L) {
                    Box(
                        Modifier
                            .weight(traffic.mobileBytes.toFloat())
                            .fillMaxHeight()
                            .background(t.chart1),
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
        Text(
            formatTrafficCompact(traffic.totalBytes),
            style = monitorMonoMeta,
            color = t.fg2,
            maxLines = 1,
        )
    }
}
