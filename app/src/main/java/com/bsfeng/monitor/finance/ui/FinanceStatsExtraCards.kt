package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 第二轮（.open-design/src/screens/s07-统计分析.html 的 s07-chart-*-extra / s07-rank-*）；
// 职责：图 2「累计折线卡」（累计支出 / 累计净值，可点读数）与「分类排行卡」（横向条 Top5，可点选中）。
// 两者都只吃本档分桶与分类金额：不换算到别的维度、不展开交易明细。

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade
import com.bsfeng.monitor.ui.theme.monitorMonoMeta

/** 排行条一行的高度：可点行取触达下限 --tap-min(44)。 */
private val RANK_ROW_H = 44.dp

/** 排行条的轨道高（原型 .s07-rank-track height:8px）。 */
private val RANK_TRACK_H = 8.dp

/** 排行条分类名列的最大宽（原型 max-width:104px，超长省略）。 */
private val RANK_CAT_MAX_W = 104.dp

/**
 * 图 2：累计折线卡（本周 / 本月 / 本年累计支出，全部档是累计净值）。
 *
 * 交互：点折线 → 卡底换成该点读数（「至 18 日 · 累计支出 ¥2,468」），1.6s 自动清除；
 * ← → 移动选中点。Y 轴按原型的 0 / ½ / 上限三档标（ChartFrame 的 yTicks = 2）。
 *
 * @param net true = 累计净值（累计收入 − 支出，全部档）
 * @param modifier 卡片锚点（s07-chart-{unit}-extra）
 */
@Composable
internal fun FinanceStatsCumulativeCard(
    unit: FinancePeriod,
    stats: PeriodStats?,
    net: Boolean,
    a11yBase: String,
    /** 与主图共享的选中桶（-1 = 无）：两张图同一桶一起高亮、一起出读数。 */
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val labels = stats?.labels.orEmpty()
    val values = if (net) {
        s07CumulativeNet(stats?.incomeValues.orEmpty(), stats?.expenseValues.orEmpty())
    } else {
        s07Cumulative(stats?.expenseValues.orEmpty())
    }
    val readout = labels.getOrNull(selectedIndex)?.let { label ->
        s07CumulativeReadout(unit, label, values.getOrNull(selectedIndex) ?: 0f, net)
    }
    val a11y = if (readout != null) a11yBase + "，" + readout else a11yBase
    // 没有正值可画时给说明行，不留一条贴着基线的 0 线（与主图卡同一兜底）
    val note = if (!net && values.none { it > 0f }) s07EmptyChartNote(stats) else s07CumulativeHint(net)
    FinanceStatsMainCard(
        title = s07ExtraTitle(unit),
        note = note,
        modifier = modifier,
        meta = s07ExtraMeta(unit),
        readout = readout,
    ) {
        StatsChartBox(
            label = a11y,
            modifier = Modifier.chartKeyNav(selectedIndex, values.size, onSelectIndex),
        ) {
            ChartFrame(
                values = values,
                xLabels = labels,
                kind = ChartFrameKind.Line,
                title = "",
                unit = "",
                // 原型累计折线是 3 条网格 + 0 / ½ / 上限三个刻度
                yTicks = 2,
                yLabelRows = 2,
                valueLabels = com.bsfeng.monitor.ui.components.ChartValueLabels.None,
                // 累计折线也要能拖动连续读数（横向跨桶），纵向仍交给列表滚动
                onIndexTap = { index ->
                    haptic(HapticTone.LIGHT)
                    onSelectIndex(index)
                },
                onIndexDrag = { index -> onSelectIndex(index) },
                selectedIndex = selectedIndex.takeIf { it >= 0 },
            )
        }
    }
}

/**
 * 分类排行卡（今日 / 本月）：金额降序 Top5，横向条按本组最大值归一。
 *
 * 交互：点某行 → 该行留底（fg 7%）且卡底换成「购物 · 支出 ¥862 · 占比 35%」，再点同一行恢复；
 * 行高 44dp（触达下限），条形只表达相对大小、不承担点击语义。
 */
@Composable
internal fun FinanceStatsRankCard(
    title: String,
    meta: String,
    rows: List<S07RankRow>,
    totalExpense: Double,
    /** 与环图例 / Top5 共享的选中分类（PaneContent 持有）。 */
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    modifier: Modifier = Modifier,
    listModifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val selected = selectedCategory
    val readout = rows.firstOrNull { it.name == selected }?.let { s07RankReadout(it.name, it.amount, totalExpense) }
    AppCard(
        modifier = Modifier.padding(top = t.space3).padding(horizontal = t.space4).then(modifier),
        padding = t.space4 + 1.dp,
    ) {
        StatsCardTitleRow(title, meta)
        Spacer(Modifier.height(t.space2))
        if (rows.isEmpty()) {
            Text("本档还没有可统计的分类", style = MaterialTheme.typography.bodySmall, color = t.muted)
        } else {
            Column(listModifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LEGEND_ROW_GAP)) {
                rows.forEach { row ->
                    RankRow(
                        row = row,
                        selected = row.name == selected,
                        onClick = { onSelectCategory(if (row.name == selected) null else row.name) },
                    )
                }
            }
            Spacer(Modifier.height(t.space2))
            Text(
                readout ?: s07RankHint(),
                style = MaterialTheme.typography.bodySmall,
                color = if (readout != null) t.fg else t.meta,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 排行条一行：色点 + 分类名 + 条形 + 金额（整行可点，选中留底）。 */
@Composable
private fun RankRow(row: S07RankRow, selected: Boolean, onClick: () -> Unit) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val shape = RoundedCornerShape(t.radiusMd)
    val color = categoryColorOf(row.name)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(RANK_ROW_H)
            .clip(shape)
            .background(if (selected) t.fgFade(7) else t.fgFade(0))
            .testTag("rank.row")
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                haptic(HapticTone.LIGHT)
                onClick()
            }
            .padding(horizontal = t.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        Row(
            Modifier.width(RANK_CAT_MAX_W),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.space2),
        ) {
            LegendDot(color)
            Text(
                row.name,
                style = MaterialTheme.typography.bodySmall,
                color = t.fg2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .weight(1f)
                .height(RANK_TRACK_H)
                .clip(RoundedCornerShape(t.radiusPill))
                .background(t.fgFade(8)),
        ) {
            // 条宽按本组最大值归一（fraction = 1 的那根拉满）
            Box(
                Modifier
                    .fillMaxWidth(row.fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(t.radiusPill))
                    .background(color),
            )
        }
        Text(
            yen(row.amount, 0),
            style = monitorMonoMeta,
            color = if (selected) t.fg else t.fg2,
        )
    }
}