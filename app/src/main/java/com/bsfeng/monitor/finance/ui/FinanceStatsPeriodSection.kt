package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 五档重排（.open-design/src/screens/s07-统计分析.html:88-335）；
// 职责：五档装配 —— 顶部档位条、本月档月份条 / 其余档区间行、以及 s07-pane-{unit} 的三块内容
// （主图 / 分类构成或 Top 5 / 概况卡）。数据源由调用点从 ViewModel 取，本文件不拼 SQL、不算金额。
// 锚点一律写成调用点的 testTag 字面量（s07-chart-* / s07-ring-* / s07-top-* / s07-stats-*）。

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.ui.components.SegmentedControl
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import java.time.LocalDate

/** 今日档 24 个小时的 X 轴文案：0..23（原型刻度 0/6/12/18/23，末位保留 23）。 */
private val DAY_HOUR_LABELS: List<String> = (0 until HOURS).map { it.toString() }

/** 本月档的日号文案：1..31（本月统计还没取到时也要保留完整的空网格）。 */
private val MONTH_DAY_LABELS: List<String> = (1..31).map { it.toString() }

/** 今日档的 X 轴抽稀步长：6 → 0 / 6 / 12 / 18 + 末位 23（原型只有这 5 个刻度）。 */
private const val DAY_X_TICK_STEP = 6

/** 本月档的 X 轴抽稀步长：5 → 1 / 6 / 11 / 16 / 21 / 26 / 31（原型 data-chart-tick="5"）。 */
private const val MONTH_X_TICK_STEP = 5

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

/**
 * 本月档的月份条（锚点 s07-monthbar / s07-prev / s07-next）：翻月只影响本月档。
 *
 * 条内 ← / → 等同 prev / next；副标题的分类数用当月**真实**分类总数（环与图例只画前 6 个）。
 */
@Composable
internal fun FinanceStatsMonthBlock(
    monthText: String,
    categoryCount: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    previousModifier: Modifier = Modifier,
    nextModifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    Column(Modifier.fillMaxWidth().padding(top = t.space2)) {
        FinanceMonthBar(
            monthText = monthText,
            onPrevious = onPrevious,
            onNext = onNext,
            anchorTag = "s07-monthbar",
            modifier = Modifier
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
 * 一档的整块内容（锚点 s07-pane-{unit}）：主图卡 → 分类构成 / Top 5 → 概况卡。
 *
 * 三块同属一个档位容器（原型 .s07-pane 是一个 div）：这里合成一个 Column 而不是三个列表项，
 * 锚点才能落在「这一档的全部内容」上，且切档时整块一起换。
 *
 * @param stats 本档统计（本月档传 monthStats：浏览月整月区间 + 逐日桶）
 * @param breakdown 本档一级分类金额（降序全量；本月档传 monthBreakdown）
 */
@Composable
internal fun FinanceStatsPeriodPane(
    unit: FinancePeriod,
    stats: PeriodStats?,
    breakdown: List<CategoryAmount>,
    today: LocalDate,
    yearMonth: String,
    transactions: List<Transaction>,
) {
    when (unit) {
        FinancePeriod.DAY -> PaneColumn(Modifier.testTag("s07-pane-day")) {
            PaneContent(unit, stats, breakdown, today, yearMonth, transactions)
        }
        FinancePeriod.WEEK -> PaneColumn(Modifier.testTag("s07-pane-week")) {
            PaneContent(unit, stats, breakdown, today, yearMonth, transactions)
        }
        FinancePeriod.MONTH -> PaneColumn(Modifier.testTag("s07-pane-month")) {
            PaneContent(unit, stats, breakdown, today, yearMonth, transactions)
        }
        FinancePeriod.YEAR -> PaneColumn(Modifier.testTag("s07-pane-year")) {
            PaneContent(unit, stats, breakdown, today, yearMonth, transactions)
        }
        FinancePeriod.ALL -> PaneColumn(Modifier.testTag("s07-pane-all")) {
            PaneContent(unit, stats, breakdown, today, yearMonth, transactions)
        }
    }
}

/** 档位内容容器：锚点在调用点（s07-pane-*），这里只负责整宽纵向排布。 */
@Composable
private fun PaneColumn(modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth()) { content() }
}

/** 三块内容本体：主图 / 分类构成（或 Top 5）/ 概况。 */
@Composable
private fun PaneContent(
    unit: FinancePeriod,
    stats: PeriodStats?,
    breakdown: List<CategoryAmount>,
    today: LocalDate,
    yearMonth: String,
    transactions: List<Transaction>,
) {
    PaneMainChart(unit, stats, today, transactions)
    PaneComposition(unit, stats, breakdown)
    PaneOverview(unit, stats, today, yearMonth, transactions)
}

/** 主图卡（今日 24h 柱 / 本周分组柱 / 本月逐日柱 / 本年双线 / 历年柱）。 */
@Composable
private fun PaneMainChart(
    unit: FinancePeriod,
    stats: PeriodStats?,
    today: LocalDate,
    transactions: List<Transaction>,
) {
    val title = s07MainTitle(unit)
    val meta = s07MainMeta(unit, stats, today)
    val note = s07MainNote(unit, stats, today, transactions)
    val a11y = s07MainA11y(unit, stats, today)
    // 全负（只有退款）/ 全零时不给空绘图区：柱只画正值，空白图会被读成「图表坏了」
    val emptyNote = s07EmptyChartNote(stats)
    when (unit) {
        FinancePeriod.DAY -> FinanceStatsBarChartCard(
            title, meta, note, a11y, stats?.expenseValues ?: List(HOURS) { 0f }, DAY_HOUR_LABELS,
            Modifier.testTag("s07-chart-day"), DAY_X_TICK_STEP, emptyNote = emptyNote,
        )
        FinancePeriod.WEEK -> FinanceStatsWeekCard(
            s07WeekValues(stats), title, meta, note, a11y, Modifier.testTag("s07-chart-week"),
            emptyNote = emptyNote,
        )
        FinancePeriod.MONTH -> FinanceStatsBarChartCard(
            title, meta, note, a11y,
            stats?.expenseValues ?: List(MONTH_DAY_LABELS.size) { 0f },
            stats?.labels?.takeIf { it.isNotEmpty() } ?: MONTH_DAY_LABELS,
            Modifier.testTag("s07-chart-month"), MONTH_X_TICK_STEP, emptyNote = emptyNote,
        )
        FinancePeriod.YEAR -> FinanceStatsYearTrendCard(
            stats, title, meta, note, a11y, Modifier.testTag("s07-chart-year"),
        )
        FinancePeriod.ALL -> FinanceStatsBarChartCard(
            title, meta, note, a11y, stats?.expenseValues.orEmpty(), stats?.labels.orEmpty(),
            // 4 位年份标签短 → 放宽刻度数，9 个年份全标
            Modifier.testTag("s07-chart-all"), xLabelMax = PERIOD_ALL_X_LABEL_MAX, emptyNote = emptyNote,
        )
    }
}

/** 分类构成：今日 / 本周 / 本月是环形图；本年 / 全部是 Top 5 列表（原型不给这两档画环）。 */
@Composable
private fun PaneComposition(unit: FinancePeriod, stats: PeriodStats?, breakdown: List<CategoryAmount>) {
    val total = stats?.totalExpense ?: 0.0
    when (unit) {
        FinancePeriod.DAY -> FinanceStatsRingCard(
            s07RingTitle(unit), total, breakdown, Modifier.testTag("s07-ring-day"),
        )
        FinancePeriod.WEEK -> FinanceStatsRingCard(
            s07RingTitle(unit), total, breakdown, Modifier.testTag("s07-ring-week"),
        )
        FinancePeriod.MONTH -> FinanceStatsRingCard(
            s07RingTitle(unit), total, breakdown, Modifier.testTag("s07-ring-month"),
        )
        FinancePeriod.YEAR -> FinanceStatsTopCategoriesCard(
            breakdown, s07TopTitle(unit), Modifier.testTag("s07-top-year"),
        )
        FinancePeriod.ALL -> FinanceStatsTopCategoriesCard(
            breakdown, s07TopTitle(unit), Modifier.testTag("s07-top-all"),
        )
    }
}

/** 概况卡：三行内容由 [s07StatsRows] 决定（每档只放本档口径的数）。 */
@Composable
private fun PaneOverview(
    unit: FinancePeriod,
    stats: PeriodStats?,
    today: LocalDate,
    yearMonth: String,
    transactions: List<Transaction>,
) {
    val title = s07StatsTitle(unit)
    val rows = s07StatsRows(unit, stats, today, yearMonth, transactions)
    when (unit) {
        FinancePeriod.DAY -> FinanceStatsOverviewCard(title, rows, Modifier.testTag("s07-stats-day"))
        FinancePeriod.WEEK -> FinanceStatsOverviewCard(title, rows, Modifier.testTag("s07-stats-week"))
        FinancePeriod.MONTH -> FinanceStatsOverviewCard(title, rows, Modifier.testTag("s07-stats-month"))
        FinancePeriod.YEAR -> FinanceStatsOverviewCard(title, rows, Modifier.testTag("s07-stats-year"))
        FinancePeriod.ALL -> FinanceStatsOverviewCard(title, rows, Modifier.testTag("s07-stats-all"))
    }
}

/**
 * 本周 7 个桶 → (支出, 收入, yyyy-MM-dd)。
 *
 * 数据层 WEEK 桶的标签是「一..日」，而原型横轴与读数是**日号**（10/12..10/18），
 * 所以日期由周一（WEEK 区间的 fromDate）逐日推出来；推不出来时退回桶标签。
 */
internal fun s07WeekValues(stats: PeriodStats?): List<Triple<Float, Float, String>> {
    val dates = s07WeekDates(stats?.fromDate.orEmpty())
    return stats?.buckets.orEmpty().mapIndexed { index, bucket ->
        Triple(bucket.expense.toFloat(), bucket.income.toFloat(), dates.getOrNull(index) ?: bucket.label)
    }
}