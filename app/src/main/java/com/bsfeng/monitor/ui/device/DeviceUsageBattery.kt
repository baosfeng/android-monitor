package com.bsfeng.monitor.ui.device

// s29 设备使用：「充电与耗电」卡（固定近 7 日，不随档位变）。
//
// 为什么固定 7 日：电是跨天连续量，按「今日」切会把整晚待机劈成两半 —— 夜里 23:40 拔电、
// 早上 7:10 再拔一次，两边各记半段，读出来的速率全是噪声。
//
// 三块：
//   ① 三值（7 日合计 / 放电速率 / 最低电量）；
//   ② 7 根充电柱（按自然日切开，今天的柱子实色）；
//   ③ 「最近充电段」时间轴：最近 3 段按真实时长比例排开，进行中的那段用实色。
//
// 充电段由 CHARGING STARTED/STOPPED 配对（BatterySessionStats）；窗口内没等到 STOPPED 的
// 区间被窗口末端截断，时间轴终点写「至今」而不是编一个不存在的时刻。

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.device.BatterySummary
import com.bsfeng.monitor.device.MIN_DRAIN_RATE_PER_HOUR
import kotlin.math.abs
import com.bsfeng.monitor.device.ChargeSession
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade
import java.time.Instant
import java.time.ZoneId

/** 充电柱区高度（原型 .s29-charge-bars：calc(var(--space-8) * 2 - var(--space-1)) = 60）。 */
private val CHARGE_BARS_H = 60.dp

/** 未选中充电柱的透明度（原型 color-mix(chart-4 30%, transparent)）。 */
private const val CHARGE_BAR_IDLE_ALPHA = 0.30f

/** 已闭合充电段的透明度（原型 color-mix(chart-4 45%, transparent)）。 */
private const val CHARGE_SEG_ALPHA = 0.45f

/** 时间轴最小段宽（占全长的比例）：1 分钟的一段在 12 小时跨度里会细成 0.1%，看不见。 */
private const val MIN_SEG_FRACTION = 0.02f

/** 时间轴最多画最近几段（原型四块 = 三段充电 + 中间的空档）。 */
private const val TIMELINE_WINDOW_MS = 24L * 60L * 60L * 1000L

/** 时间轴分段色调。 */
private enum class SegTone { Charged, Idle, Open }

/** 时间轴上的一段（[weight] 是相对长度，不是百分比——Row 的 weight 只比较相对值）。 */
private data class ChargeSeg(val weight: Float, val tone: SegTone)

/** 充电与耗电卡（固定近 7 日口径）。 */
@Composable
internal fun BatteryCard(
    battery: BatterySummary,
    dailyMs: List<Long>,
    totalMs: Long,
    now: Long,
    modifier: Modifier,
    barsModifier: Modifier,
    segModifier: Modifier,
) {
    val t = LocalDesignTokens.current
    AppCard(modifier = modifier) {
        CardHead(title = "充电与耗电", icon = Icons.Outlined.BatteryChargingFull, meta = "近 7 日")
        Spacer(Modifier.height(t.space2))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.space5)) {
            BattStat("7 日合计", formatDurationShort(totalMs))
            BattStat(
                "放电速率",
                formatRatePerHour(
                    battery.dischargeRatePerHour?.takeIf { abs(it) >= MIN_DRAIN_RATE_PER_HOUR },
                ),
            )
            BattStat("最低电量", formatLevel(battery.lowestLevel))
        }
        val sessions = battery.sessions
        if (sessions.isEmpty()) {
            Spacer(Modifier.height(t.space2))
            Text(
                "近 7 日没有充电记录",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
            )
            return@AppCard
        }
        Spacer(Modifier.height(t.space3))
        ChargeBars(dailyMs, barsModifier)
        Spacer(Modifier.height(t.space1))
        WeekdayAxis(now)
        Spacer(Modifier.height(t.space3))
        Row(
            Modifier.fillMaxWidth().heightIn(min = t.tapMin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "最近 24 小时",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
                modifier = Modifier.weight(1f),
            )
            val open = sessions.count { it.isOpen }
            Text(
                "近 7 日 " + sessions.size + " 段" + if (open > 0) " · " + open + " 段进行中" else "",
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
                maxLines = 1,
            )
        }
        ChargeTimeline(sessions = sessions, now = now, modifier = segModifier)
    }
}

/** 三值之一：标签（12sp muted）+ 数值（17sp/600）。 */
@Composable
private fun BattStat(label: String, value: String) {
    val t = LocalDesignTokens.current
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = t.muted, maxLines = 1)
        Spacer(Modifier.height(t.space1 / 2))
        Text(value, style = MaterialTheme.typography.titleMedium, color = t.fg, maxLines = 1)
    }
}

/** 7 根充电柱：今天的柱子实色（原型 .s29-charge-bars > i.is-now）。 */
@Composable
private fun ChargeBars(dailyMs: List<Long>, modifier: Modifier) {
    val t = LocalDesignTokens.current
    val max = dailyMs.maxOrNull() ?: 0L
    Row(
        modifier
            .fillMaxWidth()
            .height(CHARGE_BARS_H),
        horizontalArrangement = Arrangement.spacedBy(t.space2),
        verticalAlignment = Alignment.Bottom,
    ) {
        dailyMs.forEachIndexed { index, ms ->
            val fraction = if (max <= 0L) 0f else (ms.toFloat() / max).coerceIn(0f, 1f)
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                MiniBar(
                    fraction = fraction,
                    active = index == dailyMs.lastIndex,
                    activeColor = t.chart4,
                    idleAlpha = CHARGE_BAR_IDLE_ALPHA,
                    modifier = Modifier,
                )
            }
        }
    }
}

/** 充电柱横轴：一 … 六 今天（单字，末位写「今天」），与 7 根柱子一一对齐。 */
@Composable
private fun WeekdayAxis(now: Long) {
    val t = LocalDesignTokens.current
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    Row(Modifier.fillMaxWidth()) {
        List(7) { offset -> today.minusDays((6 - offset).toLong()) }.forEachIndexed { index, day ->
            val dayStartMs = day.atStartOfDay(zone).toInstant().toEpochMilli()
            Text(
                formatWeekdayInitial(dayStartMs, now, index == 6),
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * 「最近充电段」时间轴：**最近 24 小时**窗口内的充电块与空档，进行中那段用实色。
 *
 * 不用「最近 3 段」：真机上有一段插了 6 天的充电（没等到 STOPPED），按段取会把整条轴吃掉，
 * 其它段被压到最小宽度；按时间窗切则窗口内每段都按真实时长占位。
 */
@Composable
private fun ChargeTimeline(sessions: List<ChargeSession>, now: Long, modifier: Modifier) {
    val t = LocalDesignTokens.current
    val windowStart = now - TIMELINE_WINDOW_MS
    val recent = sessions.mapNotNull { session ->
        val start = maxOf(session.startMs, windowStart)
        val end = minOf(session.endMs, now)
        if (end <= start) null else session.copy(startMs = start, endMs = end)
    }.sortedBy { it.startMs }
    if (recent.isEmpty()) return
    val span = now - windowStart
    if (span <= 0L) return
    val chunks = timelineChunks(recent, span)
    Row(
        modifier
            .fillMaxWidth()
            .height(t.space4),
        horizontalArrangement = Arrangement.spacedBy(t.space1),
    ) {
        chunks.forEach { chunk ->
            Box(
                Modifier
                    .weight(chunk.weight)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(t.radiusSm))
                    .background(
                        when (chunk.tone) {
                            SegTone.Charged -> t.chart4.copy(alpha = CHARGE_SEG_ALPHA)
                            SegTone.Idle -> t.fgFade(6)
                            SegTone.Open -> t.chart4
                        },
                    ),
            )
        }
    }
    Spacer(Modifier.height(t.space1))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            formatHmClock(windowStart),
            style = MaterialTheme.typography.labelSmall,
            color = t.muted,
        )
        val last = recent.last()
        Text(
            if (last.isOpen) formatHmClock(last.startMs) + " 至今" else formatHmClock(last.endMs),
            style = MaterialTheme.typography.labelSmall,
            color = t.muted,
        )
    }
}

/** 把最近几段充电摊成时间轴块：每段一块，段与段之间的空档各一块（空档才是「没充电」）。 */
private fun timelineChunks(recent: List<ChargeSession>, span: Long): List<ChargeSeg> {
    val chunks = mutableListOf<ChargeSeg>()
    recent.forEachIndexed { index, session ->
        if (index > 0) {
            val gap = session.startMs - recent[index - 1].endMs
            if (gap > 0L) chunks += ChargeSeg(fractionOf(gap, span), SegTone.Idle)
        }
        chunks += ChargeSeg(
            fractionOf(session.durationMs.coerceAtLeast(0L), span),
            if (session.isOpen) SegTone.Open else SegTone.Charged,
        )
    }
    return chunks
}

/** 相对长度：小于 [MIN_SEG_FRACTION] 的段抬到最小值，否则细到看不见。 */
private fun fractionOf(ms: Long, span: Long): Float {
    if (span <= 0L) return MIN_SEG_FRACTION
    return (ms.toFloat() / span).coerceIn(MIN_SEG_FRACTION, 1f)
}
