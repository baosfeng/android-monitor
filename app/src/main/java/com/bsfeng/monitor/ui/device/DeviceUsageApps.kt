package com.bsfeng.monitor.ui.device

// s29 设备使用：「应用时长」卡（24 格热条 + 三段汇总 + Top5 排行 + 其余 N 个 + 展开）。
//
// 三块共用一份数据（本档窗口内的 APP_USAGE）：
//   热条 = 按小时聚合成 24 格（透明度表示强度，0 值不是空白而是 8% —— 空白会被读成「没画」）；
//   三段 = 上午 6–11 / 下午 12–17 / 晚上 18–23（凌晨只进「共 X」，不单列）；
//   排行 = 前 5 名，其余收进「其余 N 个应用 · X 分」，点「展开」摊到数据侧上限（20 名）。
//
// 名称列固定 96dp、数值列固定 64dp（原型 .s29-rank 的三列栅格）：数值列等宽，位数变化时条形
// 长度不会跟着漂；名称列固定宽度保证同一屏里所有条形的起点对齐。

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.device.AppUsage
import com.bsfeng.monitor.ui.AppButton
import com.bsfeng.monitor.ui.AppButtonVariant
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade
import com.bsfeng.monitor.ui.theme.monitorMonoBadge

/** 名称列宽（原型 .s29-rank 的 96px）。有布局语义，不随间距档位变。 */
internal val RANK_NAME_W = 96.dp

/** 数值列宽（原型 .s29-rank 的 64px）：等宽列，位数变化时条形不漂。 */
internal val RANK_VALUE_W = 64.dp

/** 热条高度（原型 .s29-heat：calc(var(--space-8) - 2px) = 30px）。 */
private val HEAT_H = 30.dp

/** 热条最低透明度（0 值 = 8%，见原型 .s29-heat 的 --a:8）。 */
private const val HEAT_MIN_ALPHA = 0.08f

/** 透明度的满值（峰值 = 100%）。 */
private const val HEAT_FULL_ALPHA = 1f

/** 应用时长卡。 */
@Composable
internal fun AppsCard(
    state: DeviceUsageUiState,
    modifier: Modifier,
    hoursModifier: Modifier,
    rankModifier: Modifier,
    moreModifier: Modifier,
) {
    val t = LocalDesignTokens.current
    var expanded by remember { mutableStateOf(false) }
    AppCard(modifier = modifier) {
        CardHead(
            title = "应用时长",
            icon = Icons.Outlined.GridView,
            meta = "共 " + formatDurationShort(state.totalUsageMs),
        )
        if (state.usage.isEmpty()) {
            Spacer(Modifier.height(t.space2))
            // 没有无障碍授权时流量与电池可能仍有数据：这一块单独说明，不让页面整体判空
            Text(
                "还没有应用时长记录，开启「实时监控」后开始累计。",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
            )
            return@AppCard
        }
        Spacer(Modifier.height(t.space1))
        Text(
            heatNote(state.period),
            style = MaterialTheme.typography.labelSmall,
            color = t.muted,
        )
        Spacer(Modifier.height(t.space2))
        HeatBar(state, hoursModifier)
        Spacer(Modifier.height(t.space2))
        PartSummary(state)
        Spacer(Modifier.height(t.space2))
        val visible = if (expanded) state.usage else state.usage.take(APP_RANK_COLLAPSED)
        val max = state.usage.firstOrNull()?.durationMs ?: 0L
        Column(Modifier.fillMaxWidth().then(rankModifier)) {
            visible.forEachIndexed { index, app ->
                UsageRankRow(
                    app = app,
                    maxDurationMs = max,
                    modifier = Modifier.testTag("s29-apps-rank-" + state.period.key + "-" + index),
                )
            }
        }
        val restCount = (state.usageDistinctCount - visible.size).coerceAtLeast(0)
        val restMs = (state.totalUsageMs - visible.sumOf { it.durationMs }).coerceAtLeast(0L)
        val expandable = state.usage.size > APP_RANK_COLLAPSED
        if (expandable || restCount > 0) {
            UsageMoreRow(
                restCount = restCount,
                restMs = restMs,
                expanded = expanded,
                expandable = expandable,
                onToggle = { expanded = !expanded },
                modifier = moreModifier,
            )
        }
    }
}

/** 热条口径说明（原型三档各自的 note）。 */
private fun heatNote(period: UsagePeriod): String = when (period) {
    UsagePeriod.DAY -> "按小时分布 · 每格 1 小时"
    UsagePeriod.WEEK -> "按小时分布 · 每格 1 小时（7 日累计）"
    UsagePeriod.MONTH -> "按小时分布 · 每格 1 小时（30 日累计）"
}

/** 24 格热条：透明度表示强度，峰值满色，0 值留 8% 的空槽而不是不画。 */
@Composable
private fun HeatBar(state: DeviceUsageUiState, modifier: Modifier) {
    val t = LocalDesignTokens.current
    val values = state.hourlyMs
    val max = values.maxOrNull() ?: 0L
    Row(
        modifier
            .fillMaxWidth()
            .height(HEAT_H),
        horizontalArrangement = Arrangement.spacedBy(t.space1 / 2),
    ) {
        values.forEach { value ->
            val fraction = if (max <= 0L) 0f else (value.toFloat() / max).coerceIn(0f, 1f)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(t.radiusSm))
                    .background(
                        t.chart1.copy(
                            alpha = (HEAT_MIN_ALPHA + (HEAT_FULL_ALPHA - HEAT_MIN_ALPHA) * fraction)
                                .coerceIn(HEAT_MIN_ALPHA, HEAT_FULL_ALPHA),
                        ),
                    ),
            )
        }
    }
}

/** 三段汇总：上午 / 下午 / 晚上（凌晨只进「共 X」，所以三段之和可能小于合计）。 */
@Composable
private fun PartSummary(state: DeviceUsageUiState) {
    val t = LocalDesignTokens.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(
            "上午" to state.partTotals.morningMs,
            "下午" to state.partTotals.afternoonMs,
            "晚上" to state.partTotals.eveningMs,
        ).forEach { (label, ms) ->
            Text(
                label + " " + formatDurationShort(ms),
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
                maxLines = 1,
            )
        }
    }
}

/** 排行一行：图标 + 名称（96dp）/ 条 / 数值（64dp 右对齐），行高不少于 tapMin。 */
@Composable
private fun UsageRankRow(app: AppUsage, maxDurationMs: Long, modifier: Modifier) {
    val t = LocalDesignTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = t.tapMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        RankNameCell(packageName = app.packageName, appName = app.appName, width = RANK_NAME_W)
        Box(
            Modifier
                .weight(1f)
                .height(t.space2)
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
        RankValueCell(formatUsageCompact(app.durationMs), RANK_VALUE_W)
    }
}

/** 排行行的名称格（96dp）：身份色图标 + 应用名，超长截断不换行。 */
@Composable
internal fun RankNameCell(packageName: String?, appName: String, width: Dp) {
    val t = LocalDesignTokens.current
    Row(
        Modifier.width(width),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        DeviceAppIcon(packageName = packageName, appName = appName)
        Text(
            appName,
            style = MaterialTheme.typography.bodySmall,
            color = t.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 排行行的数值格（64dp 右对齐、等宽数字）：位数变化时不牵动条形长度。 */
@Composable
internal fun RankValueCell(text: String, width: Dp) {
    val t = LocalDesignTokens.current
    Text(
        text,
        style = monitorMonoBadge,
        color = t.fg2,
        textAlign = TextAlign.End,
        maxLines = 1,
        modifier = Modifier.width(width),
    )
}

/** 「其余 15 个应用 · 43 分」+ 展开 / 收起（按钮触达由 AppButton 的 btnH 保证 ≥ tapMin）。 */
@Composable
private fun UsageMoreRow(
    restCount: Int,
    restMs: Long,
    expanded: Boolean,
    expandable: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier,
) {
    val t = LocalDesignTokens.current
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = t.tapMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        Text(
            if (restCount > 0) "其余 $restCount 个应用 · " + formatDurationShort(restMs) else "已展开全部",
            style = MaterialTheme.typography.bodySmall,
            color = t.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (expandable) {
            AppButton(
                text = if (expanded) "收起" else "展开",
                onClick = onToggle,
                variant = AppButtonVariant.Ghost,
            )
        }
    }
}

/** 卡头：图标 + 标题（左）+ 一句合计（右）。 */
@Composable
internal fun CardHead(title: String, icon: ImageVector, meta: String, iconSize: Dp? = null) {
    val t = LocalDesignTokens.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null, // decorative：标题文字紧随其后，重复播报只是噪音
            tint = t.fg,
            modifier = Modifier.size(iconSize ?: t.space4),
        )
        Spacer(Modifier.width(t.space2))
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            color = t.fg,
            modifier = Modifier.weight(1f),
        )
        Text(meta, style = MaterialTheme.typography.labelSmall, color = t.muted, maxLines = 1)
    }
}
