package com.bsfeng.monitor.ui.device

// s29 设备使用：充电与耗电卡，以及两张排行卡共用的小件（卡头 / 卡底说明 / 图例圆点）。
//
// 电池固定近 7 日口径：电是跨天连续量，按「今日」切会把整晚待机切成两半（见实施计划）。
// 区间由 CHARGING STARTED/STOPPED 配对；窗口内没等到 STOPPED 的区间被窗口末端截断（isOpen），
// 终点写「现在」而不是编一个不存在的时刻。

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import com.bsfeng.monitor.device.BatterySummary
import com.bsfeng.monitor.device.ChargeSession
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.monitorMonoMeta
import com.bsfeng.monitor.ui.theme.monitorMonoValue

/** 充电与耗电卡（固定近 7 日口径）。 */
@Composable
internal fun BatteryCard(battery: BatterySummary, now: Long, modifier: Modifier) {
    val t = LocalDesignTokens.current
    AppCard(modifier = modifier) {
        CardHeadRow(title = "充电与耗电", meta = "近 7 日")
        Spacer(Modifier.height(t.space2))
        Column(
            Modifier.fillMaxWidth().testTag("s29-charge-list"),
            verticalArrangement = Arrangement.spacedBy(t.space2),
        ) {
            if (battery.sessions.isEmpty()) {
                Text(
                    "近 7 日没有充电记录",
                    style = MaterialTheme.typography.bodySmall,
                    color = t.muted,
                )
            } else {
                battery.sessions.take(3).forEachIndexed { index, session ->
                    // 前三条各有固定锚点（原型 s29-charge-1..3）；更多区间照常展示但不占锚点
                    val rowModifier = when (index) {
                        0 -> Modifier.testTag("s29-charge-1")
                        1 -> Modifier.testTag("s29-charge-2")
                        else -> Modifier.testTag("s29-charge-3")
                    }
                    ChargeRow(session = session, now = now, modifier = rowModifier)
                }
            }
        }
        Spacer(Modifier.height(t.space3))
        DrainRow(label = "放电速率", value = formatRatePerHour(battery.dischargeRatePerHour))
        val lowest = battery.lowestLevel
        val lowestAt = battery.lowestAtMs
        if (lowest != null) {
            DrainRow(
                label = "最低电量",
                value = lowest.toString() + "%",
                trailing = lowestAt?.let { formatWeekdayClock(it) },
            )
        } else {
            DrainRow(label = "最低电量", value = "—")
        }
        Spacer(Modifier.height(t.space2))
        Note("区间由「开始充电 / 停止充电」事件配对得到；跨零点的一段不拆开，速率按实际时长折算。")
    }
}

/** 一段充电区间：左两行（起止 + 明细）、右侧速率。 */
@Composable
private fun ChargeRow(session: ChargeSession, now: Long, modifier: Modifier) {
    val t = LocalDesignTokens.current
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = t.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                formatChargeWhen(session),
                style = monitorMonoMeta,
                color = t.fg2,
                maxLines = 1,
            )
            Text(
                formatChargeSub(session, now),
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            formatChargeRate(session),
            style = monitorMonoMeta,
            color = t.fg2,
            maxLines = 1,
        )
    }
}

/** 耗电两行：左标签、右数值（可带一个时间尾巴）。 */
@Composable
private fun DrainRow(label: String, value: String, trailing: String? = null) {
    val t = LocalDesignTokens.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = t.space1),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(t.space3),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = t.muted,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = monitorMonoValue, color = t.fg)
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
    }
}

/** 卡头：左标题（原型 .h2）+ 右说明（原型 .meta）。 */
@Composable
internal fun CardHeadRow(title: String, meta: String) {
    val t = LocalDesignTokens.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            color = t.fg,
            modifier = Modifier.weight(1f),
        )
        Text(meta, style = MaterialTheme.typography.labelSmall, color = t.muted, maxLines = 1)
    }
}

/** 图例圆点（装饰：颜色含义由紧邻的文本说明）。 */
@Composable
internal fun LegendDot(color: Color) {
    val t = LocalDesignTokens.current
    Box(Modifier.size(t.space2).clip(CircleShape).background(color))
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
