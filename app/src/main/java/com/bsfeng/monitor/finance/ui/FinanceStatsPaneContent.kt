package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 第二轮（.open-design/src/screens/s07-统计分析.html:182-259）；
// 职责：一档的三张图 + 概况的顺序装配（今日 3 图 / 本周 3 图 / 本月 4 图 / 本年 3 图 / 全部 3 图）。
// 锚点一律写成这里的 testTag 字面量：s07-chart-{unit} / s07-chart-{unit}-extra / s07-calendar-month / s07-rank-* / s07-ring-* / s07-top-* / s07-stats-*。

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.ui.components.ChartFullscreenState
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import java.time.LocalDate

/** 今日档 24 个小时的 X 轴文案：0..23（原型刻度 0/6/12/18/23，末位保留 23）。 */
internal val DAY_HOUR_LABELS: List<String> = (0 until HOURS).map { it.toString() }

/** 本月档的日号文案：1..31（本月统计还没取到时也要保留完整的空网格）。 */
internal val MONTH_DAY_LABELS: List<String> = (1..31).map { it.toString() }

/** 今日档的 X 轴抽稀步长：6 → 0 / 6 / 12 / 18 + 末位 23（原型只有这 5 个刻度）。 */
/** 今日档 X 轴抽稀步长（全屏浮窗也用它，两处必须同值）。 */
internal const val DAY_X_TICK_STEP = 6

/** 本月档的 X 轴抽稀步长：5 → 1 / 6 / 11 / 16 / 21 / 26 / 31（原型 data-chart-tick="5"）。 */
/** 本月档 X 轴抽稀步长（同 [DAY_X_TICK_STEP]）。 */
internal const val MONTH_X_TICK_STEP = 5

/**
 * 一档的内容（锚点 s07-pane-{unit} 由 [FinanceStatsPeriodPane] 给）：
 * 主图 → 图 2（累计折线 / 排行）→ 分类构成或 Top 5 → 概况，顺序即原型 DOM 顺序。
 */
@Composable
internal fun PaneContent(
    unit: FinancePeriod,
    stats: PeriodStats?,
    breakdown: List<CategoryAmount>,
    today: LocalDate,
    yearMonth: String,
    transactions: List<Transaction>,
    /** 本档选中的分类（环图例 / 环分片 / 排行条 / Top5 共享）。 */
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    /** 本档选中的桶（主图 ↔ 图 2 共享；-1 = 无）。 */
    selectedBucket: Int,
    onSelectBucket: (Int) -> Unit,
    /** 本档的主图指标（页面级按档记忆）。 */
    metric: S07Metric,
    onMetricChange: (S07Metric) -> Unit,
    /** 全屏浮窗状态（页面级：五档共用一份，切档不重置打开态）。 */
    fullscreen: ChartFullscreenState? = null,
    /** 分类下钻：非空时主图切成该分类逐桶趋势，卡头出现「只看 X」chip。 */
    categoryTrend: List<PeriodBucket>? = null,
    categoryTrendLoading: Boolean = false,
    /** 上月同期（仅本月档用）：主图叠加虚线参考。null = 不画（还没有数据 / 非本月档）。 */
    previousMonth: PeriodStats? = null,
) {
    val note = s07MainNote(unit, stats, today, transactions)
    val a11y = s07MainA11y(unit, stats, today)
    // 第四轮：点柱 / 点节点后展开该桶的明细（最多 5 笔）。区间由选中桶换算，读数行 1.6s 清除时
    // 选中桶归位 → 这里一并归空，明细块随读数行一起收起。
    val detail = rememberS07BucketDetail(unit, selectedBucket, stats, yearMonth, today)
    // 点同一柱 / 同一节点收起、点另一柱切换：读数与明细同步换（-1 是「清空」）
    val onBucketTap: (Int) -> Unit = { index ->
        onSelectBucket(if (index < 0 || index == selectedBucket) -1 else index)
    }
    when (unit) {
        FinancePeriod.DAY -> {
            BucketDetailHost(detail) {
                MainChartCardFor(
                    unit = unit,
                    stats = stats,
                    today = today,
                    note = note,
                    a11yBase = a11y,
                    labelsFallback = DAY_HOUR_LABELS,
                    chartTag = "s07-chart-day",
                    metricTag = "s07-metric-day",
                    xTickStep = DAY_X_TICK_STEP,
                    // 数据层的 day 桶标签是两位「00..23」，原型横轴是单字 0/6/12/18/23
                    labelsOverride = DAY_HOUR_LABELS,
                    metric = metric,
                    onMetricChange = onMetricChange,
                    selectedIndex = selectedBucket,
                    onSelectIndex = onBucketTap,
                    selectedCategory = selectedCategory,
                    onSelectCategory = onSelectCategory,
                    trend = categoryTrend,
                    trendLoading = categoryTrendLoading,
                    fullscreen = fullscreen,
                    previousMonth = null,
                )
            }
            FinanceStatsRankCard(
                title = s07RankTitle(unit),
                meta = s07RankMeta(unit, breakdown.size),
                rows = s07RankRows(breakdown),
                totalExpense = stats?.totalExpense ?: 0.0,
                selectedCategory = selectedCategory,
                onSelectCategory = onSelectCategory,
                modifier = Modifier.testTag("s07-rank-day"),
            )
            FinanceStatsRingCard(
                title = s07RingTitle(unit),
                totalExpense = stats?.totalExpense ?: 0.0,
                categories = breakdown,
                selectedCategory = selectedCategory,
                onSelectCategory = onSelectCategory,
                modifier = Modifier.testTag("s07-ring-day"),
                legendModifier = Modifier.testTag("s07-legend-day"),
            )
        }

        FinancePeriod.WEEK -> {
            BucketDetailHost(detail) {
                FinanceStatsWeekCard(
                    stats = stats,
                    title = s07MainTitle(unit),
                    meta = s07MainMeta(unit, stats, today),
                    note = note,
                    a11yBase = a11y,
                    selectedIndex = selectedBucket,
                    onSelectIndex = onBucketTap,
                    modifier = Modifier.testTag("s07-chart-week"),
                    fullscreen = fullscreen,
                    // 下钻：与其余四档同一条链路（本周粒度恒为 DAY，趋势 7 桶与主图对齐）
                    selectedCategory = selectedCategory,
                    onClearCategory = { onSelectCategory(null) },
                    categoryTrend = categoryTrend,
                    categoryTrendLoading = categoryTrendLoading,
                )
            }
            FinanceStatsCumulativeCard(
                unit = unit,
                stats = stats,
                net = false,
                a11yBase = "本周累计支出折线",
                selectedIndex = selectedBucket,
                onSelectIndex = onBucketTap,
                modifier = Modifier.testTag("s07-chart-week-extra"),
            )
            FinanceStatsRingCard(
                title = s07RingTitle(unit),
                totalExpense = stats?.totalExpense ?: 0.0,
                categories = breakdown,
                selectedCategory = selectedCategory,
                onSelectCategory = onSelectCategory,
                modifier = Modifier.testTag("s07-ring-week"),
                legendModifier = Modifier.testTag("s07-legend-week"),
            )
        }

        FinancePeriod.MONTH -> {
            BucketDetailHost(detail) {
                MainChartCardFor(
                    unit = unit,
                    stats = stats,
                    today = today,
                    note = note,
                    a11yBase = a11y,
                    labelsFallback = MONTH_DAY_LABELS,
                    chartTag = "s07-chart-month",
                    metricTag = "s07-metric-month",
                    xTickStep = MONTH_X_TICK_STEP,
                    metric = metric,
                    onMetricChange = onMetricChange,
                    selectedIndex = selectedBucket,
                    onSelectIndex = onBucketTap,
                    selectedCategory = selectedCategory,
                    onSelectCategory = onSelectCategory,
                    trend = categoryTrend,
                    trendLoading = categoryTrendLoading,
                    fullscreen = fullscreen,
                    // 本月档才叠上月同期虚线（锚点 s07-compare-month 落在绘图区盒上）
                    previousMonth = previousMonth,
                )
            }
            // 第四轮：本月日历热力图（主图之后、累计折线之前）；点某天 → 该日的桶下标，与主图 / 折线共用选中桶
            FinanceStatsCalendarCard(
                yearMonth = yearMonth,
                today = today,
                buckets = stats?.buckets.orEmpty(),
                selectedIndex = selectedBucket,
                onSelectDay = { day -> onBucketTap(s07CalendarDayBucketIndex(stats?.buckets.orEmpty(), day)) },
                modifier = Modifier.testTag("s07-calendar-month"),
            )
            FinanceStatsCumulativeCard(
                unit = unit,
                stats = stats,
                net = false,
                a11yBase = "本月累计支出折线",
                selectedIndex = selectedBucket,
                onSelectIndex = onBucketTap,
                modifier = Modifier.testTag("s07-chart-month-extra"),
            )
            FinanceStatsRingCard(
                title = s07RingTitle(unit),
                totalExpense = stats?.totalExpense ?: 0.0,
                categories = breakdown,
                selectedCategory = selectedCategory,
                onSelectCategory = onSelectCategory,
                modifier = Modifier.testTag("s07-ring-month"),
                legendModifier = Modifier.testTag("s07-legend-month"),
            )
            FinanceStatsRankCard(
                title = s07RankTitle(unit),
                meta = s07RankMeta(unit, breakdown.size),
                rows = s07RankRows(breakdown),
                totalExpense = stats?.totalExpense ?: 0.0,
                selectedCategory = selectedCategory,
                onSelectCategory = onSelectCategory,
                modifier = Modifier.testTag("s07-rank-month"),
            )
        }

        FinancePeriod.YEAR -> {
            BucketDetailHost(detail) {
                FinanceStatsYearTrendCard(
                    stats = stats,
                    today = today,
                    note = note,
                    a11yBase = a11y,
                    modifier = Modifier.testTag("s07-chart-year"),
                    metricModifier = Modifier.testTag("s07-metric-year"),
                    metric = metric,
                    onMetricChange = onMetricChange,
                    selectedIndex = selectedBucket,
                    onSelectIndex = onBucketTap,
                    fullscreen = fullscreen,
                )
            }
            FinanceStatsCumulativeCard(
                unit = unit,
                stats = stats,
                net = false,
                a11yBase = "本年累计支出折线",
                selectedIndex = selectedBucket,
                onSelectIndex = onBucketTap,
                modifier = Modifier.testTag("s07-chart-year-extra"),
            )
            FinanceStatsTopCategoriesCard(
                categories = breakdown,
                unit = unit,
                totalExpense = stats?.totalExpense ?: 0.0,
                selectedCategory = selectedCategory,
                onSelectCategory = onSelectCategory,
                modifier = Modifier.testTag("s07-top-year"),
                legendModifier = Modifier.testTag("s07-legend-year"),
            )
        }

        FinancePeriod.ALL -> {
            BucketDetailHost(detail) {
                MainChartCardFor(
                    unit = unit,
                    stats = stats,
                    today = today,
                    note = note,
                    a11yBase = a11y,
                    labelsFallback = emptyList(),
                    chartTag = "s07-chart-all",
                    metricTag = "s07-metric-all",
                    xLabelMax = PERIOD_ALL_X_LABEL_MAX,
                    metric = metric,
                    onMetricChange = onMetricChange,
                    selectedIndex = selectedBucket,
                    onSelectIndex = onBucketTap,
                    selectedCategory = selectedCategory,
                    onSelectCategory = onSelectCategory,
                    trend = categoryTrend,
                    trendLoading = categoryTrendLoading,
                    fullscreen = fullscreen,
                    previousMonth = null,
                )
            }
            FinanceStatsCumulativeCard(
                unit = unit,
                stats = stats,
                net = true,
                a11yBase = "历年累计净值折线",
                selectedIndex = selectedBucket,
                onSelectIndex = onBucketTap,
                modifier = Modifier.testTag("s07-chart-all-extra"),
            )
            FinanceStatsTopCategoriesCard(
                categories = breakdown,
                unit = unit,
                totalExpense = stats?.totalExpense ?: 0.0,
                selectedCategory = selectedCategory,
                onSelectCategory = onSelectCategory,
                modifier = Modifier.testTag("s07-top-all"),
                legendModifier = Modifier.testTag("s07-legend-all"),
            )
        }
    }
    FinanceStatsOverviewCard(
        title = s07StatsTitle(unit),
        rows = s07StatsRows(unit, stats, today, yearMonth, transactions),
        modifier = s07StatsTagOf(unit),
    )
}

/**
 * 把本档明细交给主图卡（[FinanceStatsMainCard] 在读数行下方渲染）。
 *
 * 用 CompositionLocal 而不是给主图卡加参数：五档主图卡分处 PaneContent / Cards / YearCards 三个文件，
 * 明细是读数行的附属内容，按参数下发要同时改三张卡的签名与五个调用点。
 */
@Composable
private fun BucketDetailHost(detail: S07BucketDetail?, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalS07BucketDetail provides detail, content = content)
}

/**
 * 概况卡的锚点（s07-stats-{unit}）：五档各一个字面量。
 *
 * 用 when + 字面量而不是运行时拼接：锚点对账只认字面量或可追踪常量（同 s04 的 periodKpiTag）。
 */
private fun s07StatsTagOf(unit: FinancePeriod): Modifier = when (unit) {
    FinancePeriod.DAY -> Modifier.testTag("s07-stats-day")
    FinancePeriod.WEEK -> Modifier.testTag("s07-stats-week")
    FinancePeriod.MONTH -> Modifier.testTag("s07-stats-month")
    FinancePeriod.YEAR -> Modifier.testTag("s07-stats-year")
    FinancePeriod.ALL -> Modifier.testTag("s07-stats-all")
}