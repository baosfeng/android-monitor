package com.bsfeng.monitor.finance.ui

// 统计汇总「本月」档的预算卡（原型 s04-stats-budget）：左环 + 右四行。
//
// 只在本月档出现：预算按自然月设，其它档（今日/本周/本年/全部）谈「本月已用」会自相矛盾。
// 数据来自 viewModel.budgets（本浏览月的分类预算列表）——总预算取各项之和，
// 与预算页同源；没有预算时卡内给一句引导，不画 0% 的假环。

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.bsfeng.monitor.finance.model.Budget
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import java.time.LocalDate

/**
 * 本月预算卡：[budgets] 是本浏览月各分类的预算；[now] 用来算「日均可用」。
 *
 * 分母取本月剩余天数（含今天）：月中进来时日均可用才有意义。
 */
@Composable
internal fun FinanceStatsBudgetCard(
    budgets: List<Budget>,
    now: LocalDate,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val total = budgets.sumOf { it.budgetAmount }
    val spent = budgets.sumOf { it.spentAmount }
    AppCard(modifier.testTag("s04-stats-budget")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("本月预算", style = MaterialTheme.typography.titleMedium, color = t.fg, modifier = Modifier.weight(1f))
            Text(
                if (total > 0) "总预算 " + yen(total) else "未设置",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
            )
        }
        if (total <= 0) {
            Spacer(Modifier.height(t.space2))
            Text(
                "还没有设置本月预算，可在右上角「记账设置 › 预算设置」里加",
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
            )
            return@AppCard
        }
        val fraction = (spent / total).toFloat()
        val left = (total - spent).coerceAtLeast(0.0)
        val daysLeft = (now.lengthOfMonth() - now.dayOfMonth + 1).coerceAtLeast(1)
        Row(
            Modifier.fillMaxWidth().padding(top = t.space3),
            horizontalArrangement = Arrangement.spacedBy(t.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FinanceRingGauge(
                fraction = fraction,
                big = (fraction * 100).toInt().toString() + "%",
                small = "已用",
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(t.space1)) {
                BudgetRow("已用", yen(spent), t.expenseText)
                BudgetRow("预算", yen(total), t.fg)
                BudgetRow("剩余", yen(left), t.fg)
                BudgetRow("日均可用", yen(left / daysLeft), t.muted)
            }
        }
    }
}

/** 预算卡的读数行：左标签右等宽数值（与 KPI 行同一口径）。 */
@Composable
private fun BudgetRow(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    val t = LocalDesignTokens.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = color,
        )
    }
}
