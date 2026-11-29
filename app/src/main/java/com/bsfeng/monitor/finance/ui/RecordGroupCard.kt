package com.bsfeng.monitor.finance.ui

// 来源：订单合并；职责：编辑页「同一订单」卡 —— 组内成员逐笔可见、点一行切到那笔，以及合并 / 取消合并入口。

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.TransactionGrouping
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade

/** 「同一订单」标签列宽：四个 14sp 汉字约 56dp，沿用字段卡 44dp 会折行。 */
private val GROUP_LABEL_W = 56.dp

/** 「MM-dd / HH:mm」两列日期宽：两行都要装得下，44dp 会把「11-20」裁掉首字符。 */
private val GROUP_DATE_W = 52.dp

/**
 * 编辑页「同一订单」卡（锚点 s14a-group）。
 *
 * 已合并：列出整组每一笔（含其他月份），点一行切到那笔继续编辑；净额显示在卡头右侧。
 * 未合并：只留一行「合并」入口 —— 不给空卡摆一句「暂无」，那会让「单独一笔」看起来像缺数据。
 *
 * @param editing 当前编辑的交易；null（新增）时整卡不渲染：还没有任何笔可合并
 * @param mates 整组成员（含当前这笔）；空或只有 1 笔按「单独一笔」处理
 * @param busy 合并 / 取消合并进行中：按钮不可点，挡连点
 */
@Composable
internal fun RecordGroupCard(
    editing: Transaction?,
    mates: List<Transaction>,
    busy: Boolean,
    onMergeClick: () -> Unit,
    onUnmergeClick: () -> Unit,
    onMateClick: (Transaction) -> Unit,
) {
    if (editing == null) return
    val t = LocalDesignTokens.current
    val merged = mates.size > 1
    val net = TransactionGrouping.netAmountOf(mates.sumOf { it.signedAmount })
    AddTransactionFormSection("s14a-group") {
        AppCard(padding = 0.dp) {
            Column(
                Modifier.padding(
                    horizontal = t.space4 + CARD_BORDER,
                    vertical = t.space3,
                ),
            ) {
                Row(
                    modifier = Modifier.heightIn(min = FIELD_ROW_MIN_H),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(t.space3),
                ) {
                    Text(
                        "同一订单",
                        style = MaterialTheme.typography.bodySmall,
                        color = t.muted,
                        // 四个字比字段卡的「分类 / 账户 / 时间」宽：固定 44dp 会折成两行
                        modifier = Modifier.width(GROUP_LABEL_W),
                    )
                    if (merged) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${mates.size} 笔 · 净额 ",
                            style = MaterialTheme.typography.bodySmall,
                            color = t.muted,
                        )
                        Text(
                            net.text,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = when (net.direction) {
                                -1 -> t.expenseText
                                1 -> t.incomeText
                                else -> t.muted
                            },
                            modifier = Modifier.testTag("s14a-group-net"),
                        )
                    } else {
                        Text(
                            "单独一笔",
                            style = MaterialTheme.typography.bodySmall,
                            color = t.muted,
                        )
                    }
                }
                if (merged) {
                    mates.forEach { mate ->
                        FieldDivider()
                        GroupMateRow(
                            mate = mate,
                            current = mate.id == editing.id,
                            onClick = { onMateClick(mate) },
                        )
                    }
                }
                FieldDivider()
                FieldRow(
                    label = "合并",
                    value = if (merged) "再加一笔到同一订单" else "合并到其他交易",
                    onClick = onMergeClick,
                    modifier = Modifier.testTag("s14a-group-merge"),
                )
                if (merged) {
                    FieldDivider()
                    // 整宽描边按钮（原型 .btn-ghost）：与卡内其它可点行区分开，避免误触到「合并」
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = t.space2)
                            .clip(RoundedCornerShape(t.radiusMd))
                            .border(1.dp, t.border, RoundedCornerShape(t.radiusMd))
                            .testTag("s14a-group-unmerge")
                            .clickable(enabled = !busy) { onUnmergeClick() }
                            .padding(vertical = t.space3),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "取消合并",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (busy) t.muted else t.fg,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

/// 组内一行的日期两段："2026-11-28" + "2026-11-28 18:02:00" → ("11-28", "18:02")；解析不出时退回原日期与空串。
internal fun groupMateDateParts(date: String, dateTime: String): Pair<String, String> {
    val day = if (date.length >= 10) date.substring(5) else date
    val time = dateTime.substringAfterLast(' ', "").take(5)
    return day to time
}

/** 组内一笔：左侧日期两行、中间标题 + 副标题、右侧金额 + ›；当前编辑的那笔不可再点。 */
@Composable
private fun GroupMateRow(mate: Transaction, current: Boolean, onClick: () -> Unit) {
    val t = LocalDesignTokens.current
    val positive = !mate.isExpense || mate.isRefundEntry
    val title = when {
        mate.isTransfer -> RecordForm.transferTitle(mate)
        mate.categoryName.isNotBlank() -> mate.categoryName
        else -> "未分类"
    }
    val sub = RecordForm.subtitle(mate)
    val (day, time) = groupMateDateParts(mate.date, mate.dateTime)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = FIELD_ROW_MIN_H)
            .clip(RoundedCornerShape(t.radiusMd))
            .background(if (current) t.fgFade(4) else Color.Transparent)
            .then(if (current) Modifier else Modifier.clickable { onClick() })
            .padding(vertical = t.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(GROUP_DATE_W)) {
            Text(
                day,
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
                maxLines = 1,
            )
            if (time.isNotEmpty()) {
                Text(
                    time,
                    style = MaterialTheme.typography.labelSmall,
                    color = t.muted,
                    maxLines = 1,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodySmall,
                color = t.fg,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (current) "编辑中" else sub.ifBlank { mate.accountName },
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            if (mate.isTransfer) "¥" + mate.displayAmount
            else (if (positive) "+" else "-") + "¥" + mate.displayAmount,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = when {
                mate.isTransfer -> t.muted
                positive -> t.incomeText
                else -> t.expenseText
            },
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = t.muted,
            modifier = Modifier.size(t.iconSize),
        )
    }
}
