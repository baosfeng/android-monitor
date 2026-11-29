package com.bsfeng.monitor.finance.ui

// 来源：订单合并；职责：合并候选抽屉 —— 勾选近半年任意笔，确认后由 ViewModel 统一写同一个组键。

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.ui.theme.LocalDesignTokens

/** 候选列表最多占屏高的比例：与分类网格同一套「按屏高比例」口径，不写死像素。 */
private const val MERGE_LIST_MAX_SCREEN_RATIO = 0.42f

/**
 * 合并选择抽屉（锚点 s14a-group-sheet）。
 *
 * 候选来自 [FinanceViewModel.mergeCandidates]（近 180 天），当前编辑的这笔由调用方传入的
 * [selfId] 排除 —— 不把「自己和自己在同一组」这种无意义组合递给确认按钮。
 *
 * @param onConfirm 选中 ≥2 笔后回调选中的 id 集合（顺序即勾选顺序，写库不关心）
 */
@Composable
internal fun BoxScope.MergeSheet(
    visible: Boolean,
    candidates: List<Transaction>,
    selfId: Long,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>) -> Unit,
) {
    if (!visible) return
    val t = LocalDesignTokens.current
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val pool = remember(candidates, selfId) { candidates.filter { it.id != selfId } }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * MERGE_LIST_MAX_SCREEN_RATIO).dp

    SheetShell(title = "选择要合并的交易", onDismiss = onDismiss) {
        Box(Modifier.fillMaxWidth().testTag("s14a-group-sheet")) {
            Column {
                Text(
                    "同一笔支付拆成的多笔、或带退款的那笔，勾选后列表折叠成一行显示净额。",
                    style = MaterialTheme.typography.bodySmall,
                    color = t.muted,
                )
                Spacer(Modifier.height(t.space3))
                if (pool.isEmpty()) {
                    Text(
                        "近半年没有可合并的交易",
                        style = MaterialTheme.typography.bodySmall,
                        color = t.muted,
                        modifier = Modifier.padding(vertical = t.space4),
                    )
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = maxHeight)) {
                        items(pool, key = { it.id }) { tx ->
                            MergeCandidateRow(
                                transaction = tx,
                                selected = tx.id in selected,
                                onToggle = {
                                    selected = if (tx.id in selected) selected - tx.id else selected + tx.id
                                },
                            )
                            if (tx.id != pool.last().id) {
                                HorizontalDivider(
                                    thickness = DividerDefaults.Thickness,
                                    color = t.borderSoft,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(t.space3))
                SheetPrimaryButton(
                    text = if (selected.size >= 2) "合并 ${selected.size} 笔" else "至少选 2 笔",
                    enabled = selected.size >= 2 && !busy,
                    onClick = { onConfirm(selected.toList()) },
                )
            }
        }
    }
}

/** 一行候选：复选框 + 标题/副标题 + 金额；整行可点（不是只有那个小方框可点）。 */
@Composable
private fun MergeCandidateRow(
    transaction: Transaction,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    val t = LocalDesignTokens.current
    val positive = !transaction.isExpense || transaction.isRefundEntry
    val title = when {
        transaction.isTransfer -> RecordForm.transferTitle(transaction)
        transaction.categoryName.isNotBlank() -> transaction.categoryName
        else -> "未分类"
    }
    val sub = RecordForm.subtitle(transaction)
    val shape = RoundedCornerShape(t.radiusMd)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = t.rowMinH)
            .clip(shape)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(vertical = t.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space3),
    ) {
        MergeCheckBox(checked = selected)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = t.fg,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (sub.isBlank()) transaction.date else "${transaction.date} · $sub",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            if (transaction.isTransfer) "¥" + transaction.displayAmount
            else (if (positive) "+" else "-") + "¥" + transaction.displayAmount,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = when {
                transaction.isTransfer -> t.muted
                positive -> t.incomeText
                else -> t.expenseText
            },
        )
    }
}

/** 20dp 方框：选中填 accent + 白勾；未选中留 1px 描边（不靠颜色深浅区分状态）。 */
@Composable
private fun MergeCheckBox(checked: Boolean) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(shape)
            .background(if (checked) t.accent else Color.Transparent)
            .border(1.dp, if (checked) t.accent else t.border, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = t.accentOn,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
