package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 五档重排的本年档与全部档（.open-design/src/screens/s07-统计分析.html:264-330）；
// 职责：本年收支双线卡、Top 5 分类卡（含「其余 N 个分类合计」余量行）。
// 数据一律来自 ViewModel 侧的 periodStatsOf / periodBreakdown，本文件只做「怎么摆 / 怎么念」。

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.YEAR_TOP_CATEGORY_LIMIT
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.yearBucketsOf
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.DualLineChartFrame
import com.bsfeng.monitor.ui.theme.LocalDesignTokens

/** 年度趋势绘图区高：整图 150 − 单位行 18 − X 轴行 19（原型 svg 显示高 150）。 */
private val YEAR_TREND_PLOT_H = 150.dp - 37.dp

/**
 * 本年「收支走势」双线卡（锚点 s07-chart-year）。
 *
 * 同一坐标系画 12 个月的支出 / 收入：两条线的对比（收入够不够覆盖支出），单序列面积表达不了。
 * 数据缺（还没取到 / 该年没有账）时补 12 个 0 桶——图表消失比空图更像故障。
 *
 * X 轴 1..12 全标：原型本年档把 12 个月全写在轴上（旧口径只标 1/3/5/7/9/12 六个点，已废止）。
 */
@Composable
internal fun FinanceStatsYearTrendCard(
    stats: PeriodStats?,
    title: String,
    meta: String,
    note: String,
    a11yLabel: String,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val buckets = yearBucketsOf(stats)
    FinanceStatsMainCard(title = title, meta = meta, note = note, modifier = modifier) {
        StatsChartBox(label = a11yLabel) {
            DualLineChartFrame(
                primary = buckets.map { it.expense.toFloat() },
                secondary = buckets.map { it.income.toFloat() },
                xLabels = buckets.map { it.label },
                xTickIndices = if (buckets.size == 12) buckets.indices.toList() else null,
                primaryColor = t.expenseText,
                secondaryColor = t.incomeText,
                // 原型 svg 显示高 150（viewBox 340×156 × 327/340）**含**轴标签；
                // 实现的轴标签是 canvas 外的两行（单位行 18 + X 轴行 19），绘图区要扣掉它们。
                height = YEAR_TREND_PLOT_H,
            )
        }
    }
}

/**
 * Top 5 分类卡（锚点 s07-top-year / s07-top-all）：一级分类按金额降序最多 5 行，
 * 色点走 [categoryColorOf]（与环、交易行同源），卡底是「其余 N 个分类合计 ¥X」余量行。
 *
 * 空数据仍显示卡片与一行说明：整块消失会让用户分不清「这一档没怎么花钱」与「统计坏了」。
 */
@Composable
internal fun FinanceStatsTopCategoriesCard(
    categories: List<CategoryAmount>,
    title: String,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val shown = categories.take(YEAR_TOP_CATEGORY_LIMIT)
    val restText = s07TopRestText(categories)
    // 锚点 = 原型 .pad.mt-3 容器（宽 393、盒顶 = 卡片顶）：tag 在纵向间距之内、横向内边距之外
    Box(
        Modifier
            .padding(top = t.space3)
            .then(modifier)
            .fillMaxWidth(),
    ) {
        AppCard(modifier = Modifier.padding(horizontal = t.space4), padding = t.space4 + 1.dp) {
            StatsCardTitleRow(title, "累计")
            Spacer(Modifier.height(t.space2))
            if (shown.isEmpty()) {
                Text(
                    "本档还没有可统计的支出分类",
                    style = MaterialTheme.typography.bodySmall,
                    color = t.muted,
                )
            } else {
                val spoken = title + "，共 " + shown.size + " 个：" +
                    shown.joinToString("，") { it.name + " " + yen(it.amount, 0) }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) { contentDescription = spoken },
                    verticalArrangement = Arrangement.spacedBy(LEGEND_ROW_GAP),
                ) {
                    shown.forEach { item -> TopCategoryRow(item) }
                }
            }
            if (restText != null) {
                Spacer(Modifier.height(t.space3))
                Text(restText, style = MaterialTheme.typography.bodySmall, color = t.meta)
            }
        }
    }
}

/** 一行 Top 分类：色点（分类身份色）+ 分类名（超长省略）+ 金额。 */
@Composable
private fun TopCategoryRow(item: CategoryAmount) {
    val t = LocalDesignTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().height(20.6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 色点与分类环 / 交易行同源（categoryColorOf），同一分类在三处同色
        LegendDot(categoryColorOf(item.name))
        Spacer(Modifier.width(t.space2))
        Text(
            item.name,
            style = MaterialTheme.typography.bodySmall,
            color = t.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(t.space2))
        Text(yen(item.amount, 0), style = MaterialTheme.typography.bodySmall, color = t.meta)
    }
}