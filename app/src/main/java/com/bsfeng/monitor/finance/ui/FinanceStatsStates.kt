package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 的加载 / 空 / 错 / 边界四态块（.open-design/src/screens/s07-统计分析.html:337-378）；
// 职责：s07 的五态内容块 —— 加载骨架、空态卡（标题按档）、边界态区，以及空态图标的线描路径。
// 错态卡 / 错误条与五态控件沿用共享基元（ErrorState / FinanceInlineErrorBar / FinanceStateBar）。

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.EmptyState
import com.bsfeng.monitor.ui.components.StateSkeleton
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.monitorMonoKpi

/**
 * 空态卡（锚点 s07-empty / s07-empty-add）：标题按当前档变（原型 s07:349-355 逐字）。
 *
 * 整库为空与「只有当前档为空」共用同一张卡：两者都是「这一档没有可统计的支出」，
 * 区别只在五档条是否可见（由 FinanceStatsScreen 的 globalEmpty 决定）。
 */
@Composable
internal fun StatsEmptyState(
    unit: FinancePeriod,
    onAddClick: (() -> Unit)?,
    titleFocus: FocusRequester,
    addFocus: FocusRequester,
) {
    val t = LocalDesignTokens.current
    EmptyState(
        text = S07_EMPTY_DESC,
        title = s07PeriodEmptyTitle(unit),
        icon = S07_EMPTY_ICON,
        actionLabel = if (onAddClick != null) "新增一笔" else null,
        onAction = onAddClick,
        modifier = Modifier
            .testTag("s07-empty")
            .focusRequester(titleFocus)
            .padding(horizontal = t.space4)
            .keyboardFocusRing(RoundedCornerShape(t.radiusLg))
            .focusable(),
        actionModifier = Modifier.testTag("s07-empty-add").focusRequester(addFocus),
    )
}

/** 加载骨架：三格 KPI + 150dp 圆环 + 两张卡（锚点 s07-loading）。 */
@Composable
internal fun StatsSkeleton(modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(t.space3)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.space3)) {
            repeat(3) { Box(Modifier.weight(1f)) { StateSkeleton(rows = 2) } }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(STATS_RING_DIAMETER)) { StateSkeleton(rows = 3) }
        }
        AppCard { StateSkeleton(rows = 3) }
        AppCard { StateSkeleton(rows = 3) }
    }
}

/** 边界数据区（锚点 s07-edge）：超长分类名 + 7 位以上金额 + 分类总数角标 + 缺失分类占位。 */
@Composable
internal fun FinanceStatsEdgeSection(modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    Column(modifier) {
        AppCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    EDGE_CATEGORY_NAME,
                    style = MaterialTheme.typography.bodySmall,
                    color = t.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(t.space2))
                Text(
                    formatCount(EDGE_CATEGORY_COUNT),
                    style = MaterialTheme.typography.labelSmall,
                    color = t.accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(t.space2))
            // 超 7 位金额：等宽单行不换行（不缩字号）
            Text(yen(EDGE_AMOUNT, 2), style = monitorMonoKpi, color = t.fg, maxLines = 1)
            Spacer(Modifier.height(t.space2))
            Text("未分类（缺失分类字段） " + yen(0.0, 2), style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Spacer(Modifier.height(t.space2))
        Text(
            "边界态：分类 " + formatCount(EDGE_CATEGORY_COUNT) + " 个 / 环与图例只取金额最高的 " + CATEGORY_LIMIT + " 个",
            style = MaterialTheme.typography.labelSmall,
            color = t.meta,
        )
    }
}

/**
 * s07 空态描述（原型 s07:356 逐字）。
 *
 * 原型写「从熊猫记账导入历史数据」，而本仓库确有这条通道：finance/PandaImporter +
 * FinanceViewModel.importFromPanda，导入页 ImportStepsCard 也写明支持熊猫记账 .db。
 */
internal const val S07_EMPTY_DESC = "记一笔账或从熊猫记账导入历史数据后，这里会生成分类占比与趋势"

/** 空态线描柱图线宽：原型 .st-icon svg 的 stroke-width 1.7（20-base.html:419）。 */
internal const val S07_EMPTY_ICON_STROKE = 1.7f

/** s07 空态图标：24×24 线描柱图（原型 s07 的 .st-icon svg：基线 + 三根竖柱）。 */
internal val S07_EMPTY_ICON: ImageVector = ImageVector.Builder(
    name = "s07_empty_bars",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    // 只描边不填充：Icon 的 tint 会作用到 stroke（StateColumn 里按 fg-2 着色）
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = S07_EMPTY_ICON_STROKE,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        // 基线（原型 path d="M4 19.5h16"）
        moveTo(4f, 19.5f)
        lineTo(20f, 19.5f)
        // 三根竖柱，底端都在 y=16（M7.5 16V9.5 / M12 16V4.5 / M16.5 16V12）
        moveTo(7.5f, 16f)
        lineTo(7.5f, 9.5f)
        moveTo(12f, 16f)
        lineTo(12f, 4.5f)
        moveTo(16.5f, 16f)
        lineTo(16.5f, 12f)
    }
}.build()

/** 边界态占位数据（锚点 s07-edge 写死；不读库，避免真实账目进代码）。 */
internal const val EDGE_CATEGORY_NAME = "人情往来 · 红白喜事与节日红包"
internal const val EDGE_CATEGORY_COUNT = 128_430
internal const val EDGE_AMOUNT = 12_345_678.90
