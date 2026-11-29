package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 第二轮（.open-design/src/screens/s07-统计分析.html 的 s07-ring-* + s07-legend-*）；
// 职责：分类构成卡 —— 环形图 + 可点图例（点某类高亮：该类不降透明，其余分片降到 40%）+ 读数行。
// 交互状态在图例内 remember；环图分片色沿用 categoryColorOf（同一分类在环 / 图例 / 排行同色）。

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.ui.components.GlassCard
import com.bsfeng.monitor.ui.components.RingChart
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.theme.LocalDesignTokens

/** 未选中分片的不透明度（原型 .chart-arc{opacity:.4}）。 */
internal const val S07_DIMMED_SLICE_ALPHA: Float = 0.4f

/**
 * 分类构成卡（今日 / 本周 / 本月）：环形图 + 环心总额 + 可点图例 + 读数行。
 *
 * 点图例某一行 → 该类在环上保持原色、其余分片降到 40%，卡底换成「已高亮 购物 ¥862（35%）…」；
 * 再点同一行恢复。图例只做高亮，不做导航。
 *
 * @param modifier 卡片锚点（s07-ring-{unit}，落在 361 宽的卡本体上）
 * @param legendModifier 图例锚点（s07-legend-{unit}，落在图例列表上）
 */
@Composable
internal fun FinanceStatsRingCard(
    title: String,
    totalExpense: Double,
    categories: List<CategoryAmount>,
    /** 与排行 / Top5 / 环分片共享的选中分类（PaneContent 持有，切档重置）。 */
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    modifier: Modifier = Modifier,
    legendModifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val shown = categories.take(CATEGORY_LIMIT)
    val selected = selectedCategory
    val baseColors = shown.map { categoryColorOf(it.name) }
    val pickedIndex = shown.indexOfFirst { it.name == selected }.takeIf { it >= 0 }
    // 选中某类时其余分片降 alpha（RingChart 逐片取色，不改基元）
    val sliceColors = if (pickedIndex == null) {
        baseColors
    } else {
        shown.mapIndexed { index, item ->
            if (index == pickedIndex) baseColors[index] else baseColors[index].copy(alpha = S07_DIMMED_SLICE_ALPHA)
        }
    }
    val picked = shown.getOrNull(pickedIndex ?: -1)
    val readout = picked?.let { s07RingReadout(it.name, it.amount, totalExpense) }
    val spoken = title + "，共 " + shown.size + " 个分类，总支出 " + yen(totalExpense, 0) + " 元"
    Box(
        Modifier
            .padding(top = t.space3)
            .padding(horizontal = t.space4)
            .then(modifier)
            .focusable()
            .keyboardFocusRing(RoundedCornerShape(t.radiusLg))
            .semantics(mergeDescendants = true) {
                contentDescription = if (readout != null) spoken + "，" + readout else spoken
            },
    ) {
        GlassCard(padding = t.space4 + 1.dp) {
            StatsCardTitleRow(title, "占比")
            if (shown.isEmpty()) {
                Text("本档还没有可统计的分类支出", style = MaterialTheme.typography.bodySmall, color = t.muted)
            } else {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    RingChart(
                        segments = shown.map { it.amount.toFloat() },
                        colors = sliceColors,
                        size = STATS_RING_DIAMETER,
                        strokeWidth = STATS_RING_STROKE,
                        // 平头端点：小分片用圆头会鼓成「非同心」的一块（原型是硬边扇形）
                        cap = StrokeCap.Butt,
                        // 点环上分片 = 点该分类图例（命中判定在 RingChart 内：环带以内才算）
                        onSegmentTap = { index ->
                            val item = shown.getOrNull(index)
                            if (item != null) {
                                haptic(HapticTone.LIGHT)
                                onSelectCategory(if (item.name == selected) null else item.name)
                            }
                        },
                        highlightIndex = pickedIndex,
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(STATS_RING_CENTER_GAP),
                    ) {
                        Text(yen(totalExpense, 0), style = MaterialTheme.typography.headlineSmall, color = t.fg)
                        Text("总支出", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    }
                }
                // 图例两列（6 类 → 3 行）：行高仍是 44dp 触达下限，环卡高度收回到接近原型
                Column(
                    legendModifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(LEGEND_ROW_GAP),
                ) {
                    shown.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LEGEND_ROW_GAP)) {
                            pair.forEach { item ->
                                val index = shown.indexOf(item)
                                Box(Modifier.weight(1f)) {
                                    FinanceLegendRow(
                                        label = item.name,
                                        value = yen(item.amount, 0),
                                        color = baseColors[index],
                                        selected = item.name == selected,
                                        onClick = { onSelectCategory(if (item.name == selected) null else item.name) },
                                    )
                                }
                            }
                            // 奇数个时最后一格留空，两列宽度不塌
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                Spacer(Modifier.height(t.space2))
                Text(
                    readout ?: s07RingHint(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (readout != null) t.fg else t.meta,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}