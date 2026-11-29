package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 第二轮（.open-design/src/screens/s07-统计分析.html:116-259）；
// 职责：五档装配的**公共壳** —— 顶部档位条、本月档月份条 / 其余档区间行、s07-pane-{unit} 容器。
// 每档的三张图与概况顺序见 FinanceStatsPaneContent.kt；锚点由这里的 testTag 字面量给。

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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.ui.components.ChartFullscreenState
import com.bsfeng.monitor.ui.components.Chip
import com.bsfeng.monitor.ui.components.SegmentedControl
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import java.time.LocalDate

/**
 * 顶部五档条（锚点 s07-periodbar + s07-period-{unit}）。
 *
 * 复用公共 [SegmentedControl]：键盘 ← → / Home / End、选中 pill、切换 LIGHT 触觉与选中态语义都已内建；
 * 这里是页面**局部**档位（rememberSaveable，默认本月），不复用 s04 的 vm.selectedPeriod。
 */
@Composable
internal fun FinanceStatsPeriodBar(
    selected: FinancePeriod,
    onSelect: (FinancePeriod) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    Column(Modifier.fillMaxWidth().padding(horizontal = t.space4)) {
        SegmentedControl(
            options = FINANCE_PERIOD_LABELS,
            selectedIndex = financePeriodIndexOf(selected),
            onSelect = { index -> onSelect(financePeriodAt(index)) },
            modifier = modifier,
            optionTags = S07_PERIOD_TAGS,
        )
    }
}

/** 「回到本月」按钮文案，也是它的可读名（锚点 s07-month-today 打在同一节点上）。 */
private const val S07_MONTH_TODAY_LABEL: String = "回到本月"

/**
 * 本月档的月份条（锚点 s07-monthbar / s07-prev / s07-next）：翻月只影响本月档。
 *
 * 条内 ← / → 等同 prev / next；副标题的分类数用当月**真实**分类总数（环与图例只画前 6 个）。
 *
 * [showToday] 只在浏览月 ≠ 当前月时为 true：月份条右侧出现「回到本月」（锚点 s07-month-today），
 * 点击回到当月并重取当月数据。当前月传 false —— 按钮不组合、不占位，月份条仍是满宽的 361。
 */
@Composable
internal fun FinanceStatsMonthBlock(
    monthText: String,
    categoryCount: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    previousModifier: Modifier = Modifier,
    nextModifier: Modifier = Modifier,
    showToday: Boolean = false,
    onToday: () -> Unit = {},
    todayModifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    Column(Modifier.fillMaxWidth().padding(top = t.space2)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FinanceMonthBar(
                monthText = monthText,
                onPrevious = onPrevious,
                onNext = onNext,
                anchorTag = "s07-monthbar",
                // 权重给月份条：有「回到本月」时让出按钮宽度，无按钮时仍是满宽 —— 隐藏即不占位
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = t.space2)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft -> {
                                onPrevious()
                                true
                            }
                            Key.DirectionRight -> {
                                onNext()
                                true
                            }
                            else -> false
                        }
                    },
                previousModifier = previousModifier,
                nextModifier = nextModifier,
            )
            if (showToday) {
                // 复用公共 Chip：pressFeedback + LIGHT 触觉 + 44dp 触达（tapMin）都在内部，
                // 调用点只给位置与锚点；文字「回到本月」同时是可读名。
                Chip(
                    label = S07_MONTH_TODAY_LABEL,
                    selected = false,
                    onClick = onToday,
                    modifier = todayModifier.padding(start = t.space2, end = t.space4),
                )
            }
        }
        Text(
            monthText + " · 共 " + categoryCount + " 个分类",
            style = MaterialTheme.typography.bodySmall,
            color = t.meta,
            modifier = Modifier.padding(horizontal = t.space4, vertical = t.space1),
        )
        Spacer(Modifier.height(t.space3))
    }
}

/**
 * 区间行（锚点 s07-rangehint）：本周 / 今年 / 全部档替代月份条，文案按档由 [s07RangeHint] 给。
 *
 * 首词加粗（原型 s07-rh b：--fg-2 + 600），其余走 muted。
 */
@Composable
internal fun FinanceStatsRangeHint(
    unit: FinancePeriod,
    stats: PeriodStats?,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val text = s07RangeHint(unit, stats, today)
    if (text.isEmpty()) return
    val head = s07RangeHead(unit)
    Column(Modifier.fillMaxWidth().padding(top = t.space2)) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = t.fg2, fontWeight = FontWeight.SemiBold)) { append(head) }
                append(text.removePrefix(head))
            },
            style = MaterialTheme.typography.bodySmall,
            color = t.muted,
            modifier = Modifier.padding(horizontal = t.space4).then(modifier).fillMaxWidth(),
        )
    }
}

/**
 * 一档的整块内容（锚点 s07-pane-{unit}）：主图 → 图 2 → 分类构成 / Top 5 → 概况。
 *
 * 三块同属一个档位容器（原型 .s07-pane 是一个 div）：这里合成一个 Column 而不是四个列表项，
 * 锚点才能落在「这一档的全部内容」上，且切档时整块一起换。
 *
 * @param stats 本档统计（本月档传 monthStats：浏览月整月区间 + 逐日桶）
 * @param breakdown 本档一级分类金额（降序全量；本月档传 monthBreakdown）
 * @param modifier 外层修饰（切档入场动画落在这一层，锚点 testTag 仍在本函数内给）
 */
@Composable
internal fun FinanceStatsPeriodPane(
    unit: FinancePeriod,
    stats: PeriodStats?,
    breakdown: List<CategoryAmount>,
    today: LocalDate,
    yearMonth: String,
    transactions: List<Transaction>,
    selectedCategory: String? = null,
    onSelectCategory: (String?) -> Unit = {},
    selectedBucket: Int = -1,
    onSelectBucket: (Int) -> Unit = {},
    metric: S07Metric = S07Metric.EXPENSE,
    onMetricChange: (S07Metric) -> Unit = {},
    modifier: Modifier = Modifier,
    /** 全屏浮窗状态（页面级，五档共用）。 */
    fullscreen: ChartFullscreenState? = null,
    /** 分类下钻的趋势桶（null = 未筛选）。 */
    categoryTrend: List<PeriodBucket>? = null,
    categoryTrendLoading: Boolean = false,
    /** 上月同期（仅本月档）。 */
    previousMonth: PeriodStats? = null,
) {
    when (unit) {
        FinancePeriod.DAY -> PaneColumn(modifier.testTag("s07-pane-day")) {
            PaneContent(
                unit, stats, breakdown, today, yearMonth, transactions,
                selectedCategory, onSelectCategory, selectedBucket, onSelectBucket, metric, onMetricChange,
                fullscreen = fullscreen,
                categoryTrend = categoryTrend,
                categoryTrendLoading = categoryTrendLoading,
                previousMonth = previousMonth,
            )
        }
        FinancePeriod.WEEK -> PaneColumn(modifier.testTag("s07-pane-week")) {
            PaneContent(
                unit, stats, breakdown, today, yearMonth, transactions,
                selectedCategory, onSelectCategory, selectedBucket, onSelectBucket, metric, onMetricChange,
                fullscreen = fullscreen,
                categoryTrend = categoryTrend,
                categoryTrendLoading = categoryTrendLoading,
                previousMonth = previousMonth,
            )
        }
        FinancePeriod.MONTH -> PaneColumn(modifier.testTag("s07-pane-month")) {
            PaneContent(
                unit, stats, breakdown, today, yearMonth, transactions,
                selectedCategory, onSelectCategory, selectedBucket, onSelectBucket, metric, onMetricChange,
                fullscreen = fullscreen,
                categoryTrend = categoryTrend,
                categoryTrendLoading = categoryTrendLoading,
                previousMonth = previousMonth,
            )
        }
        FinancePeriod.YEAR -> PaneColumn(modifier.testTag("s07-pane-year")) {
            PaneContent(
                unit, stats, breakdown, today, yearMonth, transactions,
                selectedCategory, onSelectCategory, selectedBucket, onSelectBucket, metric, onMetricChange,
                fullscreen = fullscreen,
                categoryTrend = categoryTrend,
                categoryTrendLoading = categoryTrendLoading,
                previousMonth = previousMonth,
            )
        }
        FinancePeriod.ALL -> PaneColumn(modifier.testTag("s07-pane-all")) {
            PaneContent(
                unit, stats, breakdown, today, yearMonth, transactions,
                selectedCategory, onSelectCategory, selectedBucket, onSelectBucket, metric, onMetricChange,
                fullscreen = fullscreen,
                categoryTrend = categoryTrend,
                categoryTrendLoading = categoryTrendLoading,
                previousMonth = previousMonth,
            )
        }
    }
}

/** 档位内容容器：锚点在调用点（s07-pane-*），这里只负责整宽纵向排布。 */
@Composable
private fun PaneColumn(modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth()) { content() }
}