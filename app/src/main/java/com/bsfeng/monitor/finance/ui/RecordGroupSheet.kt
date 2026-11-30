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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade

/** 候选列表最多占屏高的比例：与分类网格同一套「按屏高比例」口径，不写死像素。 */
private const val MERGE_LIST_MAX_SCREEN_RATIO = 0.42f

/**
 * 合并选择抽屉（锚点 s14a-group-sheet）。
 *
 * 交互口径：**当前这笔固定在顶部**（不可取消），勾选要并进来的其他笔 —— 也就是「把这笔
 * 合并过去」。多选仍然允许（一笔订单拆成三份时一次挑完），但不再要求用户先凑两笔。
 *
 * @param self 当前编辑的这笔；为 null（理论上不会）时退化为纯多选
 * @param onConfirm 选中 ≥1 笔后回调选中的 id 集合（当前这笔由调用方自己带上）
 */
@Composable
internal fun BoxScope.MergeSheet(
    visible: Boolean,
    candidates: List<Transaction>,
    self: Transaction?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>) -> Unit,
) {
    if (!visible) return
    val t = LocalDesignTokens.current
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val pool = remember(candidates, self) { candidates.filter { it.id != self?.id } }
    // 用窗口容器高度而不是 Configuration.screenHeightDp：后者的 insets 语义随 targetSdk 变、
    // 还会四舍五入到整 dp，浮层按它算高度的表现和真实可用窗口对不上。
    val windowHeightDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val maxHeight = windowHeightDp * MERGE_LIST_MAX_SCREEN_RATIO

    SheetShell(title = "合并到同一订单", onDismiss = onDismiss) {
        Box(Modifier.fillMaxWidth().testTag("s14a-group-sheet")) {
            Column {
                Text(
                    "选定后与当前这笔折叠成一行，按净额显示（支出 - 退款）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = t.muted,
                )
                Spacer(Modifier.height(t.space3))
                if (self != null) {
                    // 当前这笔：固定项，去掉勾选框 —— 它是合并的基准，不能把自己取消掉
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(t.radiusMd))
                            .background(t.fgFade(4)),
                    ) {
                        MergeCandidateRow(
                            transaction = self,
                            selected = true,
                            current = true,
                            onToggle = {},
                        )
                    }
                    Spacer(Modifier.height(t.space2))
                }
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
                            val selfKey = self?.groupKey.orEmpty()
                            val inThisGroup = selfKey.isNotEmpty() && tx.groupKey == selfKey
                            MergeCandidateRow(
                                transaction = tx,
                                // 已在这单的候选按「已勾选」渲染：禁用的空框会读成「还没选」
                                selected = tx.id in selected || inThisGroup,
                                onToggle = {
                                    selected = if (tx.id in selected) selected - tx.id else selected + tx.id
                                },
                                note = when {
                                    inThisGroup -> "已在这单"
                                    tx.groupKey.isNotEmpty() -> "已合并"
                                    else -> null
                                },
                                selectable = !inThisGroup,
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
                    text = when {
                        selected.isEmpty() -> "选一笔要合并的"
                        selected.size == 1 -> "合并到这笔"
                        else -> "合并这 ${selected.size} 笔"
                    },
                    enabled = selected.isNotEmpty() && !busy,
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
    /** true = 当前这笔（合并基准）：不显示勾选框、不可点，右侧标「这笔」 */
    current: Boolean = false,
    /** 金额左侧的小字提示（「已在这单 / 已合并」）；null 不显示 */
    note: String? = null,
    /** false = 不可勾选（已在当前组里，再勾一次没有意义） */
    selectable: Boolean = true,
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
            .then(
                if (current) Modifier
                else Modifier.toggleable(
                    value = selected,
                    enabled = selectable,
                    role = Role.Checkbox,
                    onValueChange = { onToggle() },
                )
            )
            .padding(vertical = t.space2, horizontal = if (current) t.space3 else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space3),
    ) {
        if (!current) MergeCheckBox(checked = selected)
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
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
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
        if (current) {
            Text(
                "这笔",
                style = MaterialTheme.typography.labelSmall,
                color = t.accentText,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(t.accent.copy(alpha = 0.12f))
                    .padding(horizontal = t.space2, vertical = 1.dp),
            )
        }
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
