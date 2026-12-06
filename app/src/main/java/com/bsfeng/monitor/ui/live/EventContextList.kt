package com.bsfeng.monitor.ui.live

// s02-ctx：抽屉里的「前后 5 分钟」上下文。
//
// 单条事件只是流水账；把 ±5 分钟内的事件按时间排出来，才能回答「这条之前刚发生了什么」。
// 锚点：s02-ctx / s02-ctx-head / s02-ctx-list / s02-ctx-N（行按序号拼，与 s28-notif 同法）。

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.eventColor
import com.bsfeng.monitor.ui.theme.fgFade

/** 上下文行的色点直径（原型 .s02-ctx 的 8px 圆点）。 */
private val CONTEXT_DOT_SIZE = 8.dp

/**
 * 「前后 5 分钟」列表。
 *
 * @param neighbors 已按时间升序排好的窗口内事件（含当前条）
 * @param currentId 当前条 id，命中后高亮
 * @param onSelect 点某条 → 抽屉切到那条（不关闭）
 * @param maxRows 最多展示条数；超出时尾部给一行「还有 N 条」。
 *   默认 5：抽屉本身不是滚动容器，上下文块再高会顶着底部按钮溢出屏幕
 */
@Composable
fun EventContextList(
    neighbors: List<Record>,
    currentId: String,
    onSelect: (Record) -> Unit,
    modifier: Modifier = Modifier,
    maxRows: Int = 5,
) {
    if (neighbors.size <= 1) return
    val t = LocalDesignTokens.current
    val shown = neighbors.take(maxRows)
    Column(modifier.fillMaxWidth().testTag("s02-ctx")) {
        Row(
            Modifier.fillMaxWidth().testTag("s02-ctx-head"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "前后 5 分钟",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = t.fg,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = neighbors.size.toString() + " 条 · " +
                    formatClockSec(neighbors.first().timestamp) + "–" +
                    formatClockSec(neighbors.last().timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
            )
        }
        Spacer(Modifier.height(t.space2))
        Column(Modifier.fillMaxWidth().testTag("s02-ctx-list")) {
            shown.forEachIndexed { index, row ->
                ContextRow(
                    record = row,
                    current = row.id == currentId,
                    testTag = "s02-ctx-" + (index + 1),
                    onClick = { onSelect(row) },
                )
            }
            val rest = neighbors.size - shown.size
            if (rest > 0) {
                Text(
                    text = "还有 " + rest + " 条在窗口内",
                    style = MaterialTheme.typography.labelSmall,
                    color = t.muted,
                    modifier = Modifier.padding(top = t.space1, bottom = t.space1),
                )
            }
        }
    }
}

@Composable
private fun ContextRow(
    record: Record,
    current: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val t = LocalDesignTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(t.tapMin)
            .background(if (current) t.fgFade(9) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = t.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        Text(
            text = formatClockSec(record.timestamp),
            style = MaterialTheme.typography.labelSmall,
            color = if (current) t.fg else t.muted,
        )
        Box(
            Modifier
                .size(CONTEXT_DOT_SIZE)
                .background(t.eventColor(record.type), CircleShape),
        )
        Spacer(Modifier.width(t.space1))
        Text(
            text = recordTitle(record) + if (current) " · 当前事件" else "",
            style = MaterialTheme.typography.bodySmall,
            color = if (current) t.fg else t.fg2,
            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
