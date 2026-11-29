package com.bsfeng.monitor.finance.ui

// 来源：s07 第四轮「点柱 / 点节点展开该桶明细」；职责：明细的**取数与渲染** —— 选中桶 → 查该桶区间交易
// （最多 5 笔）、读数行下方的明细块（锚点 s07-detail-{unit}）。纯派生见 FinanceStatsBucketRange.kt。
// 口径：行不可点、不可导航；整块一个焦点停位；读数 1.6s 自动清除时选中桶归位，明细随之一并收起。

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.monitorMonoMeta
import java.time.LocalDate
import kotlinx.coroutines.CancellationException

/**
 * 明细槽：PaneContent 只在本档**主图卡**外层提供，[FinanceStatsMainCard] 在读数行下方渲染。
 *
 * 用 CompositionLocal 而不是给主图卡加参数：五档主图卡分处 PaneContent / Cards / YearCards 三个文件，
 * 明细是读数行的附属内容，按参数下发要同时改三张卡的签名与五个调用点。
 */
internal val LocalS07BucketDetail = compositionLocalOf<S07BucketDetail?> { null }

/**
 * 选中桶 → 明细。区间变化（换桶 / 读数清除 / 切档）时重建：读数清除时本组合直接返回 null，
 * 明细块随读数行一起消失。
 */
@Composable
internal fun rememberS07BucketDetail(
    unit: FinancePeriod,
    bucketIndex: Int,
    stats: PeriodStats?,
    yearMonth: String,
    today: LocalDate,
): S07BucketDetail? {
    val range = s07BucketDateRange(unit, bucketIndex, stats, yearMonth, today) ?: return null
    val owner = LocalContext.current as? ViewModelStoreOwner
    var detail by remember(range) { mutableStateOf(S07BucketDetail(unit)) }
    LaunchedEffect(range, owner) {
        detail = S07BucketDetail(unit)
        detail = try {
            S07BucketDetail(unit, s07RangeTransactions(owner, range.first, range.second))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            S07BucketDetail(unit, failed = true)
        }
    }
    return detail
}

/**
 * 取该桶区间的交易（最多 [S07_DETAIL_LIMIT] 笔）。
 *
 * ViewModel 在**第一次点开某桶**时才从宿主作用域取（与 FinanceStatsScreen 的 rememberFinanceViewModel
 * 同一份实例）：明细只在交互时查一次库，不在组合期解析 ViewModel。
 */
private suspend fun s07RangeTransactions(
    owner: ViewModelStoreOwner?,
    fromDate: String,
    toDate: String,
): List<Transaction> {
    val viewModel = owner?.let { ViewModelProvider(it)[FinanceViewModel::class.java] }
        ?: error("明细缺少 ViewModelStoreOwner")
    return viewModel.rangeTransactions(fromDate, toDate, S07_DETAIL_LIMIT)
}

/** 读数行下方的明细块（锚点 s07-detail-{unit}）：整块一个焦点停位，行不可点、不可导航。 */
@Composable
internal fun S07BucketDetailBlock(detail: S07BucketDetail, modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    val spoken = if (detail.failed) {
        S07_DETAIL_FAILED_TEXT
    } else {
        detail.rows.joinToString("，") { s07DetailRowText(it) }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .s07DetailAnchor(detail.unit)
            .focusable()
            .keyboardFocusRing(RoundedCornerShape(t.radiusSm))
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(t.space1),
    ) {
        if (detail.failed) {
            // 加载失败只补这一行：图表与读数照常可读，不清空已画出来的图
            Text(S07_DETAIL_FAILED_TEXT, style = MaterialTheme.typography.bodySmall, color = t.meta)
        } else {
            detail.rows.forEach { transaction -> S07BucketDetailRow(transaction) }
        }
    }
}

/** 明细一行：时间 · 分类 · 金额（金额颜色按收支方向，与记账列表同一套语义色）。 */
@Composable
private fun S07BucketDetailRow(transaction: Transaction) {
    val t = LocalDesignTokens.current
    val time = s07DetailTimeText(transaction.dateTime)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (time.isNotEmpty()) {
            Text(time, style = monitorMonoMeta, color = t.meta)
            Spacer(Modifier.width(t.space2))
        }
        Text(
            transaction.categoryName.ifBlank { S07_DETAIL_CATEGORY_FALLBACK },
            style = MaterialTheme.typography.bodySmall,
            color = t.fg2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(t.space2))
        Text(
            s07DetailAmountText(transaction),
            style = monitorMonoMeta,
            color = when {
                // 退款（负数支出）是钱回来：与收入同色
                transaction.amount < 0 -> t.incomeText
                transaction.isIncome -> t.incomeText
                transaction.isTransfer -> t.muted
                else -> t.expenseText
            },
        )
    }
}

/** 明细块锚点：五档各一个字面量（对账只认字面量或可追踪常量，同 s07StatsTagOf）。 */
private fun Modifier.s07DetailAnchor(unit: FinancePeriod): Modifier = when (unit) {
    FinancePeriod.DAY -> testTag("s07-detail-day")
    FinancePeriod.WEEK -> testTag("s07-detail-week")
    FinancePeriod.MONTH -> testTag("s07-detail-month")
    FinancePeriod.YEAR -> testTag("s07-detail-year")
    FinancePeriod.ALL -> testTag("s07-detail-all")
}
