package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 五档重排（.open-design/src/screens/s07-统计分析.html:154-335）；
// 职责：每一档共用的三种卡 —— 主图卡（标题 + 图表 + 口径图注）、分类构成卡（环 + 图例）、概况卡（三行 kv），
// 以及图表区的共用焦点壳（StatsChartBox：整块一个焦点停位 + 一句读屏名，沿用 s07 既有图表聚焦口径）。
// 锚点全部由调用点传 Modifier.testTag 字面量（s07-chart-* / s07-ring-* / s07-stats-*），本文件不自带 tag。

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.CHART_X_TICKS_MAX
import com.bsfeng.monitor.ui.components.ChartFrame
import com.bsfeng.monitor.ui.components.ChartFrameKind
import com.bsfeng.monitor.ui.components.ChartValueLabels
import com.bsfeng.monitor.ui.components.GlassCard
import com.bsfeng.monitor.ui.components.RingChart
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.monitorMonoValue

/** 概况卡行间距（原型 .s07-statrows 的 gap = --space-2）。 */
private val OVERVIEW_ROW_GAP = 8.dp

/**
 * 概况卡行盒：原型 .s07-srow 的行高 = 17px × normal(1.47) ≈ 25。
 *
 * 钉死而不是让 Text 自己撑：等宽数字 17sp 的自然行盒只有 22dp，三行累计少 9dp，
 * 整卡高 146.3 vs 原型 155（与设计规范 §5 的「固定盒 + 居中」同一解法）。
 */
private val OVERVIEW_ROW_H = 25.dp

/**
 * 主图卡外壳：卡片 + 标题行（h2 + 右上口径）+ 图表 + 图注。
 *
 * 锚点落在卡本体（原型 .card 宽 361、x 16）：左右 16 的间距必须在 tag 之外，
 * 所以 [modifier] 在 padding 之后接上（同一节点上的 padding 会被语义盒吃掉，量到 361 才是原型值）。
 */
@Composable
internal fun FinanceStatsMainCard(
    title: String,
    meta: String,
    note: String,
    modifier: Modifier = Modifier,
    chart: @Composable () -> Unit,
) {
    val t = LocalDesignTokens.current
    AppCard(
        modifier = Modifier
            .padding(top = t.space3)
            .padding(horizontal = t.space4)
            .then(modifier),
        padding = t.space4 + 1.dp,
    ) {
        StatsCardTitleRow(title, meta)
        Spacer(Modifier.height(t.space2))
        chart()
        if (note.isNotEmpty()) {
            Spacer(Modifier.height(t.space2))
            Text(note, style = MaterialTheme.typography.bodySmall, color = t.meta, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * 图表区的焦点壳：整块可聚焦 + 键盘焦点环 + 一句读屏名（原型 svg 的 aria-label）。
 *
 * 纯绘制的图在读屏里只有「图片」，读屏名必须由调用点给出；交互（点 / 拖 / 方向键）
 * 仍由 [modifier] 注入，本壳只统一焦点与语义。
 */
@Composable
internal fun StatsChartBox(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val t = LocalDesignTokens.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .focusable()
            .keyboardFocusRing(RoundedCornerShape(t.radiusMd))
            .semantics(mergeDescendants = true) { contentDescription = label },
        content = content,
    )
}

/**
 * 柱状主图卡（今日 24 小时 / 本月逐日 / 历年逐年共用）。
 *
 * X 轴抽稀与直标口径由调用点按原型给：今日 0/6/12/18/23、本月每 5 天、全部逐年全标。
 */
@Composable
internal fun FinanceStatsBarChartCard(
    title: String,
    meta: String,
    note: String,
    a11yLabel: String,
    values: List<Float>,
    xLabels: List<String>,
    modifier: Modifier = Modifier,
    xTickStep: Int? = null,
    xLabelMax: Int = CHART_X_TICKS_MAX,
    /** 没有可画的支出时的一句话（退款抵扣 / 只有收入）：空绘图区和「图表坏了」长得一样。 */
    emptyNote: String? = null,
) {
    FinanceStatsMainCard(title = title, meta = meta, note = note, modifier = modifier) {
        if (values.none { it > 0f } && emptyNote != null) {
            Text(
                emptyNote,
                style = MaterialTheme.typography.bodySmall,
                color = LocalDesignTokens.current.muted,
                modifier = Modifier.fillMaxWidth().padding(vertical = LocalDesignTokens.current.space3),
            )
        } else {
            StatsChartBox(label = a11yLabel) {
                ChartFrame(
                    values = values,
                    xLabels = xLabels,
                    kind = ChartFrameKind.Bars,
                    // 不传 title / unit：卡头已经有「标题 + 右上单位口径」，原型 svg 里也没有第二行图内标题
                    title = "",
                    unit = "",
                    // 原型三张柱图都写 data-chart-vlabels="peak"：只标最大那根
                    valueLabels = ChartValueLabels.Peak,
                    xTickStep = xTickStep,
                    xLabelMax = xLabelMax,
                )
            }
        }
    }
}

/**
 * 分类构成卡（今日 / 本周 / 本月）：环形图 + 环心总额 + 图例（最多 [CATEGORY_LIMIT] 行）。
 *
 * 分片色与图例同源（categoryColorOf），不用基元默认的下标取色 —— 同一分类在环、图例、
 * 交易行三处必须同色。整卡一个焦点停位并整体朗读。
 */
@Composable
internal fun FinanceStatsRingCard(
    title: String,
    totalExpense: Double,
    categories: List<CategoryAmount>,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val shown = categories.take(CATEGORY_LIMIT)
    val colors = shown.map { categoryColorOf(it.name) }
    val spoken = title + "，共 " + shown.size + " 个分类，总支出 " + yen(totalExpense, 0) + " 元"
    Box(
        Modifier
            .padding(top = t.space3)
            .padding(horizontal = t.space4)
            .then(modifier)
            .focusable()
            .keyboardFocusRing(RoundedCornerShape(t.radiusLg))
            .semantics(mergeDescendants = true) { contentDescription = spoken },
    ) {
        GlassCard(padding = t.space4 + 1.dp) {
            StatsCardTitleRow(title, "占比")
            if (shown.isEmpty()) {
                Text(
                    "本档还没有可统计的分类支出",
                    style = MaterialTheme.typography.bodySmall,
                    color = t.muted,
                )
            } else {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    RingChart(
                        segments = shown.map { it.amount.toFloat() },
                        colors = colors,
                        size = STATS_RING_DIAMETER,
                        strokeWidth = STATS_RING_STROKE,
                        // 平头端点：9.5% 的小分片用圆头会鼓成「非同心」的一块（原型是硬边扇形）
                        cap = StrokeCap.Butt,
                    )
                    // 环心：¥总额（--text-lg 21px/700）+ 总支出（--text-sm 14px muted）
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(STATS_RING_CENTER_GAP),
                    ) {
                        Text(yen(totalExpense, 0), style = MaterialTheme.typography.headlineSmall, color = t.fg)
                        Text("总支出", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    }
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LEGEND_ROW_GAP)) {
                    shown.forEachIndexed { index, item ->
                        FinanceLegendRow(label = item.name, value = yen(item.amount, 0), color = colors[index])
                    }
                }
            }
        }
    }
}

/**
 * 概况卡（今日 / 本周 / 本月 / 本年 / 全部）：标题 + 三行「标签 … 数值」。
 *
 * 行内容由 [s07StatsRows] 决定（每档只放本档口径的数）；数值用等宽数字族，
 * 支出类数值走 expense-text（原型 .s07-kv.is-exp）。
 */
@Composable
internal fun FinanceStatsOverviewCard(
    title: String,
    rows: List<S07StatsRow>,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    Box(
        Modifier
            .padding(top = t.space3)
            .then(modifier)
            .fillMaxWidth()
            .focusable()
            .keyboardFocusRing(RoundedCornerShape(t.radiusLg))
            .semantics(mergeDescendants = true) {
                contentDescription = title + "，" + rows.joinToString("，") { it.label + " " + it.value }
            },
    ) {
        AppCard(modifier = Modifier.padding(horizontal = t.space4), padding = t.space4 + 1.dp) {
            StatsCardTitleRow(title, "支出口径")
            Spacer(Modifier.height(t.space2))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OVERVIEW_ROW_GAP)) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(OVERVIEW_ROW_H),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            row.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = t.meta,
                            maxLines = 1,
                        )
                        Text(
                            row.value,
                            style = monitorMonoValue,
                            color = if (row.expense) t.expenseText else t.fg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}