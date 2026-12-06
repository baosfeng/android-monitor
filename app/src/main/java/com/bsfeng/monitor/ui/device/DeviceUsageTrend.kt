package com.bsfeng.monitor.ui.device

// s29 设备使用：主卡「趋势」（三档共用骨架，只换数字与柱子粒度）。
//
// 骨架（原型 .s29-trend-top / .s29-bars / .s29-bars-x）：
//   左上 = 口径标签 + 28sp 大数字（时 / 分用小一号字）
//   右上 = 徽标（今日档是与 7 日均值的差，7 / 30 日档是窗口合计）+ 一行 meta（峰值 / 最高）
//   下方 = 24 根（今日）/ 7 根（近 7 日）/ 30 根（近 30 日）柱，峰值或「今天」那根实色，其余 30% 透明
//
// 为什么柱高按本档最大值归一而不是按固定 24 小时：三个档位的量级差 30 倍（今日几小时、
// 近 30 日上百小时），固定刻度会让今日档的柱子全趴在地板上。

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.theme.DesignTokens
import com.bsfeng.monitor.ui.theme.LocalDesignTokens

/** 柱区高度（原型 .s29-bars：calc(var(--space-8) * 3 - var(--space-2)) = 88）。 */
private fun DesignTokens.trendBarsHeight() = space8 * 3 - space2

/** 柱 / 格之间的微距（原型 gap:3px，归到 2dp 这一档）。 */
private fun DesignTokens.trendGap() = space1 / 2

/** 未选中柱的透明度（原型 color-mix(chart-1 30%, transparent)）。 */
private const val BAR_IDLE_ALPHA = 0.30f

/** 徽标底色透明度（原型 color-mix(chart-1 14%, transparent)）。 */
private const val BADGE_FILL_ALPHA = 0.14f

/** 趋势主卡。 */
@Composable
internal fun TrendCard(state: DeviceUsageUiState, modifier: Modifier) {
    val t = LocalDesignTokens.current
    val period = state.period
    val headlineMs = if (period.days == 1) state.totalUsageMs else state.totalUsageMs / period.days
    AppCard(modifier = modifier) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.space3),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (period.days == 1) "屏幕时间" else "日均屏幕",
                    style = MaterialTheme.typography.labelSmall,
                    color = t.muted,
                )
                Spacer(Modifier.height(t.space1))
                BigDuration(headlineMs)
            }
            Column(horizontalAlignment = Alignment.End) {
                TrendBadge(state)
                TrendMeta(state)?.let { meta ->
                    Spacer(Modifier.height(t.space1))
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = t.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(t.space3))
        TrendBars(state)
        Spacer(Modifier.height(t.space1))
        TrendAxis(state)
    }
}

/** 大数字：数值 28sp/600，单位 14sp/500 走 fg-2（原型 .s29-big > small）。 */
@Composable
private fun BigDuration(ms: Long) {
    val t = LocalDesignTokens.current
    // 24 小时以上折成「X 天 Y 时」：日均口径下 30 日档不会到 24 小时，但今日档跨零点补录时会
    Row(verticalAlignment = Alignment.Bottom) {
        BigDurationParts(ms).forEach { (value, unit) ->
            Text(
                value,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = t.textXl,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = t.fg,
                maxLines = 1,
            )
            if (unit != null) {
                Text(
                    unit,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = t.textSm),
                    color = t.fg2,
                    maxLines = 1,
                    modifier = Modifier.padding(start = t.space1 / 4, end = t.space1 / 2),
                )
            }
        }
    }
}

/** 「5 时 0 分」拆成 (值, 单位) 序列；≥24 小时折成 (天, 时)，与 [formatDurationShort] 同口径。 */
private fun BigDurationParts(ms: Long): List<Pair<String, String?>> {
    val totalMinutes = ms.coerceAtLeast(0L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    if (hours >= 24L) {
        return listOf((hours / 24L).toString() to "天", (hours % 24L).toString() to "时")
    }
    return if (hours > 0L) {
        listOf(hours.toString() to "时", minutes.toString() to "分")
    } else {
        listOf(minutes.toString() to "分")
    }
}

/** 右上徽标：今日档给「较 7 日均值 +58 分」，7 / 30 日档给「共 28 时 15 分」。 */
@Composable
private fun TrendBadge(state: DeviceUsageUiState) {
    val t = LocalDesignTokens.current
    // 7 日窗口里只有今天有数据时，均值就是今天本身，差值恒为 0 —— 写「较 7 日均值 0 分」
    // 会被读成「和上週一样」，而实际上是没有对比基数，此时整个徽标不渲染
    val text = when (state.period) {
        UsagePeriod.DAY -> state.dayDeltaVsWeekAverageMs
            ?.takeIf { state.hasWeekHistory }
            ?.let { "较 7 日均值 " + formatSignedMinutes(it) }

        // 精确到分：折成天会让 28 时 15 分与 28 时 30 分都显示成「1 天 4 时」
        UsagePeriod.WEEK, UsagePeriod.MONTH -> "共 " + formatUsageExact(state.totalUsageMs)
    } ?: return
    Box(
        Modifier
            .clip(RoundedCornerShape(t.radiusPill))
            .background(t.chart1.copy(alpha = BADGE_FILL_ALPHA))
            .padding(horizontal = t.space2, vertical = t.space1 / 2),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = t.chart1Ink,
            maxLines = 1,
        )
    }
}

/** 徽标下方一行说明：今日档「峰值 16:00 · 46 分」，7 / 30 日档「最高 今天 · 5 时 0 分」。 */
private fun TrendMeta(state: DeviceUsageUiState): String? = when (state.period) {
    UsagePeriod.DAY -> state.peakHourIndex?.let { hour ->
        "峰值 " + formatHourLabel(hour) + " · " + formatDurationShort(state.hourlyMs.getOrElse(hour) { 0L })
    }

    UsagePeriod.WEEK, UsagePeriod.MONTH -> {
        val peak = state.dailyMs.maxByOrNull { it.durationMs }?.takeIf { it.durationMs > 0L }
        peak?.let {
            val day = if (state.period == UsagePeriod.WEEK) {
                if (dayLabel(it.startMs, state.loadedAt) == "今天") "今天" else formatWeekdayLong(it.startMs)
            } else {
                dayLabel(it.startMs, state.loadedAt)
            }
            "最高 " + day + " · " + formatDurationShort(it.durationMs)
        }
    }
}

/** 柱图：今日 24 根 / 近 7 日 7 根 / 近 30 日 30 根。 */
@Composable
private fun TrendBars(state: DeviceUsageUiState) {
    val t = LocalDesignTokens.current
    val values = state.periodValues()
    val active = state.activeBarIndex()
    val max = values.maxOrNull() ?: 0L
    Row(
        Modifier
            .fillMaxWidth()
            .height(t.trendBarsHeight()),
        horizontalArrangement = Arrangement.spacedBy(t.trendGap()),
        verticalAlignment = Alignment.Bottom,
    ) {
        values.forEachIndexed { index, value ->
            val fraction = if (max <= 0L) 0f else (value.toFloat() / max).coerceIn(0f, 1f)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(fraction)
                        .clip(RoundedCornerShape(topStart = t.radiusSm, topEnd = t.radiusSm))
                        .background(if (index == active) t.chart1 else t.chart1.copy(alpha = BAR_IDLE_ALPHA)),
                )
            }
        }
    }
}

/** 横轴：今日 00/06/12/18/23，近 7 日单字星期（末位「今天」），近 30 日首 / 中 / 末。 */
@Composable
private fun TrendAxis(state: DeviceUsageUiState) {
    val t = LocalDesignTokens.current
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = t.chartAxisFs)
    when (state.period) {
        UsagePeriod.DAY -> Row(
            Modifier.fillMaxWidth().padding(top = t.space1),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            DAY_TICKS.forEach { Text(it, style = labelStyle, color = t.muted) }
        }

        UsagePeriod.WEEK -> Row(Modifier.fillMaxWidth().padding(top = t.space1)) {
            state.dailyMs.forEachIndexed { index, day ->
                Text(
                    formatWeekdayInitial(day.startMs, state.loadedAt, index == state.dailyMs.lastIndex),
                    style = labelStyle,
                    color = t.muted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        UsagePeriod.MONTH -> Row(
            Modifier.fillMaxWidth().padding(top = t.space1),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOfNotNull(
                state.dailyMs.firstOrNull(),
                state.dailyMs.getOrNull((state.dailyMs.size - 1) / 2),
                state.dailyMs.lastOrNull(),
            ).distinctBy { it.startMs }.forEach { day ->
                Text(formatSlashDate(day.startMs), style = labelStyle, color = t.muted)
            }
        }
    }
}

/** 本档用来画柱的数值序列。 */
private fun DeviceUsageUiState.periodValues(): List<Long> = when (period) {
    UsagePeriod.DAY -> hourlyMs
    UsagePeriod.WEEK, UsagePeriod.MONTH -> dailyMs.map { it.durationMs }
}

/**
 * 实色柱的位置：今日档是峰值小时（原型用「今天 16:00」那一根），7 / 30 日档是最后一根（今天）。
 *
 * 今日档没有记录时返回 -1（没有哪根柱子该被强调）。
 */
private fun DeviceUsageUiState.activeBarIndex(): Int {
    val values = periodValues()
    if (values.isEmpty()) return -1
    return when (period) {
        UsagePeriod.DAY -> peakHourIndex ?: -1
        UsagePeriod.WEEK, UsagePeriod.MONTH -> values.lastIndex
    }
}

/** 供其它卡片复用的柱形（充电柱同款：底对齐、顶部圆角、实色 / 透明两态）。 */
@Composable
internal fun MiniBar(
    fraction: Float,
    active: Boolean,
    activeColor: Color,
    idleAlpha: Float,
    modifier: Modifier,
) {
    val t = LocalDesignTokens.current
    Box(
        modifier
            .fillMaxWidth()
            .fillMaxHeight(fraction.coerceIn(0f, 1f))
            .clip(RoundedCornerShape(topStart = t.radiusSm, topEnd = t.radiusSm))
            .background(if (active) activeColor else activeColor.copy(alpha = idleAlpha)),
    )
}
