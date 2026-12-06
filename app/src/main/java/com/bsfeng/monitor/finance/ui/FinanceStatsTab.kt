package com.bsfeng.monitor.finance.ui

// 来源：原 s07 统计分析页（push 页已退役，内容整体并入 s04 记账页的「统计汇总」子 Tab）；
// 职责：统计汇总子 Tab 的整块内容 —— 五档条 / 区间行 / KPI / 五态 / 每档图表 / 图表全屏。
// 页面外壳（返回键、页面标题、s07 自己的月份条）不在这里：顶部由记账页页头与月份条承担。

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.CategoryAmount
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.ui.components.ErrorState
import com.bsfeng.monitor.ui.components.FiveState
import com.bsfeng.monitor.ui.components.MotionToken
import com.bsfeng.monitor.ui.components.ToastHostState
import com.bsfeng.monitor.ui.components.rememberChartFullscreenState
import com.bsfeng.monitor.ui.components.staggerEnterAt
import com.bsfeng.monitor.ui.foundation.rememberLoadTimedOut
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import kotlinx.coroutines.delay
import java.time.LocalDate

/**
 * s04「统计汇总」子 Tab：**五档驱动整块内容**（今日 / 本周 / 本月 / 本年 / 全部）。
 *
 * 档位放在 ViewModel（[FinanceViewModel.selectedPeriod]，默认本月）：本屏随底部 Tab 切换
 * 整体离开组合，屏内 state 会被重置；ViewModel 活在 Activity 里，切走再回来保住选择。
 *
 * 内容作为记账页 LazyColumn 的一项（单个 Column，不内嵌 LazyColumn）：
 * 记账页只有一个滚动容器，页头 / 月份条 / 子 Tab 条之后接这一块，滚动手感与明细子 Tab 一致。
 *
 * 五态按当前档判定：当前档没数据而其它档有 → 空态只顶掉该档内容区，五档条不收起（否则切不回来）。
 */
@Composable
internal fun FinanceStatsTab(
    viewModel: FinanceViewModel,
    currentMonth: String,
    transactions: List<Transaction>,
    listState: LazyListState,
    /** 设置页「多周期查询入口」开关：关掉时只留本月档内容（顶部件不出现）。 */
    periodBarEnabled: Boolean,
    onAddClick: () -> Unit,
    /** 从「新增一笔」表单返回本子 Tab 时自增的信号（恢复空态 CTA 焦点）。 */
    returnFocusTick: Int,
    onReturnFocusConsumed: () -> Unit,
    toast: ToastHostState,
    /** 记账页的五态演示开关：统计块与明细块共用一份覆盖值。 */
    control: FinanceStateControl,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val loading = viewModel.loading.collectAsState().value
    val loadFailed = viewModel.loadFailed.collectAsState().value
    val allPeriods by viewModel.allPeriodStats.collectAsState()
    val monthStats by viewModel.monthStats.collectAsState()
    val monthBreakdown by viewModel.monthBreakdown.collectAsState()
    val periodBreakdown by viewModel.periodBreakdown.collectAsState()
    val categoryTrendMap by viewModel.categoryTrend.collectAsState()
    val categoryTrendLoading by viewModel.categoryTrendLoading.collectAsState()
    val previousMonthMap by viewModel.previousMonthStats.collectAsState()
    val selectedPeriod by viewModel.selectedPeriod.collectAsState()
    val budgets by viewModel.budgets.collectAsState()

    // 多周期入口关掉时只呈现本月档：没有切换条还留着别的档内容会让人不知道自己在看哪一档
    val unit = if (periodBarEnabled) selectedPeriod else FinancePeriod.MONTH
    val today = remember { LocalDate.now() }
    val stats: PeriodStats? = if (unit == FinancePeriod.MONTH) {
        monthStats
    } else {
        viewModel.periodStatsOf(allPeriods, unit)
    }
    val breakdown: List<CategoryAmount> =
        if (unit == FinancePeriod.MONTH) monthBreakdown else periodBreakdown[unit.key].orEmpty()
    val periodHasData = stats?.hasData == true

    // 跨图联动状态（分类 / 桶 / 指标）：切档重置选中桶，指标按档记忆（切回来还是上次那一档）
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var selectedBucket by remember { mutableIntStateOf(-1) }
    val metricByUnit = remember { mutableStateMapOf<FinancePeriod, S07Metric>() }
    val metric = metricByUnit[unit] ?: S07Metric.EXPENSE

    // 1.6s 无操作清除选中桶（读数行一起回到口径行）；分类高亮不自动清除，再点同一项取消
    LaunchedEffect(selectedBucket) {
        if (selectedBucket < 0) return@LaunchedEffect
        delay(S07_READOUT_HOLD_MS)
        selectedBucket = -1
    }

    // 切档滚动锚点：内容高度各档不同（本月档有日历热力图、今日档更短），
    // 切档前记下「首个可见项 + 偏移」，新内容布局后原样复位，读者不会被甩到别处。
    var scrollAnchor by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(scrollAnchor) {
        val anchor = scrollAnchor ?: return@LaunchedEffect
        scrollAnchor = null
        listState.scrollToItem(anchor.first, anchor.second)
    }

    // 图表全屏浮窗：五档共用一份（切档不关闭浮窗，用户还在看那张图）
    val fullscreen = rememberChartFullscreenState()
    var retrying by remember { mutableStateOf(false) }
    // 锚点 s07-error「焦点落到『重新计算』」/ s07-empty「焦点落到标题」/ s07-empty-add「焦点回 CTA」
    val retryFocus = remember { FocusRequester() }
    val emptyTitleFocus = remember { FocusRequester() }
    val addFocus = remember { FocusRequester() }

    val loadingLike = (loading && transactions.isEmpty() && monthBreakdown.isEmpty()) || retrying
    // s07-loading：超过 8s 仍无数据 → 错误态（与 s01/s02/s06 同一口径）
    val timedOut = rememberLoadTimedOut(loadingLike)
    // 任意一档有数据 = 库里有账：不能只看当前档（今日为空不等于整库为空）
    val anyPeriodData = allPeriods.any { it.hasData } || monthStats?.hasData == true
    val realEmpty = !loadingLike && !anyPeriodData && transactions.isEmpty() && monthBreakdown.isEmpty()
    val derivedState = when {
        // 先于 LOADING 判定，否则永远停在骨架
        timedOut -> FiveState.ERROR
        loadingLike -> FiveState.LOADING
        // 真实聚合失败 → 错误态（不再落到空态卡，把「算不出来」说成「没有可统计的支出」）
        loadFailed -> FiveState.ERROR
        realEmpty -> FiveState.EMPTY
        else -> FiveState.POPULATED
    }
    val state = control.value ?: derivedState
    // 整库无数据 → 空态独占内容区（没有可切的档）；当前档无数据但别档有 → 只在内容区显示空态
    val globalEmpty = state == FiveState.EMPTY || (state == FiveState.POPULATED && realEmpty)
    val showEmptyCard = globalEmpty || (state == FiveState.POPULATED && !periodHasData)
    // 锚点 s07-error · 边界：有缓存 = 上一轮成功读到过东西，错误条贴首位、下方图表照常可读
    val hasCache = anyPeriodData || transactions.isNotEmpty() || monthBreakdown.isNotEmpty()

    // 切档 / 切分类后补齐该分类在本档的逐桶趋势（缓存命中时 ViewModel 内部直接返回）。
    // key 带 currentMonth：本月档翻月后区间变了，必须按新月重取（否则筛选图还停在旧月份）
    LaunchedEffect(unit, selectedCategory, currentMonth) {
        val picked = selectedCategory ?: return@LaunchedEffect
        viewModel.loadCategoryTrend(picked, unit)
    }
    // 锚点 s07-retry：重试结束仍在错误态 → toast「仍未取到完整数据」；否则淡回图表
    LaunchedEffect(retrying, loading) {
        if (!retrying || loading) return@LaunchedEffect
        retrying = false
        if (viewModel.loadFailed.value || (transactions.isEmpty() && monthBreakdown.isEmpty())) {
            toast.show("仍未取到完整数据")
        } else {
            // 超时标记随 loadingLike 归零，这里只需清掉演示态覆盖
            control.select(null)
            scrollAnchor = 0 to 0
        }
    }
    // 锚点 s07-empty：进入空态时焦点落到标题（从表单返回的那一次除外 —— 落点是 CTA 按钮）
    LaunchedEffect(showEmptyCard) {
        if (!showEmptyCard || returnFocusTick > 0) return@LaunchedEffect
        withFrameNanos { }
        runCatching { emptyTitleFocus.requestFocus() }
    }
    // 锚点 s07-empty-add · 移除后：表单取消返回后焦点回「新增一笔」按钮；消费一次即清信号
    LaunchedEffect(returnFocusTick) {
        if (returnFocusTick <= 0) return@LaunchedEffect
        if (showEmptyCard) {
            withFrameNanos { }
            runCatching { addFocus.requestFocus() }
        }
        onReturnFocusConsumed()
    }
    // 锚点 s07-error：进入错误态时焦点落到「重新计算」（错误态下 Tab 只停这一处）
    LaunchedEffect(state) {
        if (state != FiveState.ERROR) return@LaunchedEffect
        withFrameNanos { }
        runCatching { retryFocus.requestFocus() }
    }

    Box(modifier.fillMaxWidth().testTag("s04-pane-stats")) {
        Column(Modifier.fillMaxWidth().testTag("s07-content")) {
            val errorCard = financeErrorAsCard(state, hasCache)
            when {
                state == FiveState.LOADING -> StatsSkeleton(
                    Modifier.testTag("s07-loading").padding(t.space4),
                )
                errorCard -> ErrorState(
                    text = "聚合查询超时，图表数据不完整",
                    title = "统计计算失败",
                    actionLabel = "重新计算",
                    onRetry = {
                        retrying = true
                        viewModel.loadCurrentMonth()
                    },
                    modifier = Modifier.testTag("s07-error"),
                    actionModifier = Modifier.testTag("s07-retry").focusRequester(retryFocus),
                )
                else -> {
                    // 有缓存：错误条贴首位，下方已算出的图表仍然可读
                    if (state == FiveState.ERROR) {
                        FinanceInlineErrorBar(
                            title = "统计计算失败",
                            text = "聚合查询超时，图表数据不完整",
                            actionLabel = "重新计算",
                            onRetry = {
                                retrying = true
                                viewModel.loadCurrentMonth()
                            },
                            modifier = Modifier
                                .testTag("s07-error")
                                .padding(horizontal = t.space4, vertical = t.space2),
                            actionModifier = Modifier.testTag("s07-retry").focusRequester(retryFocus),
                        )
                    }
                    if (globalEmpty) {
                        StatsEmptyState(unit, onAddClick, emptyTitleFocus, addFocus)
                    } else {
                        if (periodBarEnabled) {
                            FinanceStatsPeriodBar(
                                selected = unit,
                                onSelect = { period ->
                                    // 切档：先记滚动锚点，再把选中项落进 ViewModel；指标按档记忆
                                    scrollAnchor = listState.firstVisibleItemIndex to
                                        listState.firstVisibleItemScrollOffset
                                    viewModel.selectPeriod(period)
                                    // 切档**保留**分类筛选：五档都接通了下钻，趋势由上面的 effect 按新档重取
                                    selectedBucket = -1
                                    fullscreen.close()
                                },
                                modifier = Modifier.testTag("s07-periodbar"),
                            )
                        }
                        if (unit == FinancePeriod.MONTH) {
                            // 原型：本月档只留一行「月份 · 共 N 个分类」说明；翻月由记账页月份条负责
                            Text(
                                monthLabelOf(currentMonth) + " · 共 " + monthBreakdown.size + " 个分类",
                                style = MaterialTheme.typography.bodySmall,
                                color = t.meta,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = t.space4)
                                    .padding(top = t.space2, bottom = t.space1),
                            )
                        } else {
                            FinanceStatsRangeHint(unit, stats, today, Modifier.testTag("s07-rangehint"))
                        }
                        Spacer(Modifier.height(t.space3))
                        FinanceStatsKpiRow(stats = stats, modifier = Modifier.testTag("s07-kpis"))
                        if (unit == FinancePeriod.MONTH) {
                            // 本月档才谈预算（原型 s04-stats-budget）：预算按自然月设，其它档谈「本月已用」自相矛盾
                            FinanceStatsBudgetCard(
                                budgets = budgets,
                                now = today,
                                modifier = Modifier.padding(horizontal = t.space4, vertical = t.space1),
                            )
                        }
                        if (state == FiveState.EDGE) {
                            FinanceStatsEdgeSection(
                                Modifier
                                    .testTag("s07-edge")
                                    .padding(horizontal = t.space4, vertical = t.space2),
                            )
                        }
                        if (periodHasData) {
                            FinanceStatsPeriodPane(
                                unit = unit,
                                stats = stats,
                                breakdown = breakdown,
                                today = today,
                                yearMonth = currentMonth,
                                transactions = transactions,
                                selectedCategory = selectedCategory,
                                onSelectCategory = { picked ->
                                    selectedCategory = picked
                                    // 选了分类就取该分类在当前档的逐桶趋势；清除时不查库（恢复主图即可）
                                    if (picked != null) viewModel.loadCategoryTrend(picked, unit)
                                },
                                selectedBucket = selectedBucket,
                                onSelectBucket = { selectedBucket = it },
                                metric = metric,
                                onMetricChange = { metricByUnit[unit] = it },
                                fullscreen = fullscreen,
                                // 趋势按当前档 + 当前分类取（键由 ViewModel 拼，界面不自己拼）
                                categoryTrend = selectedCategory?.let { viewModel.categoryTrendOf(unit.key, it) },
                                categoryTrendLoading = categoryTrendLoading,
                                previousMonth = if (unit == FinancePeriod.MONTH) {
                                    previousMonthMap[currentMonth]
                                } else {
                                    null
                                },
                                // 切档入场：本档内容淡入 120ms + 上移 4dp（减弱动效档由基元 snap 到终态）
                                modifier = Modifier.staggerEnterAt(
                                    index = financePeriodIndexOf(unit),
                                    durationToken = MotionToken.State,
                                    maxSteps = 0,
                                    riseFrom = S07_PERIOD_SWITCH_RISE,
                                ),
                            )
                        } else {
                            StatsEmptyState(unit, onAddClick, emptyTitleFocus, addFocus)
                        }
                    }
                }
            }
        }

        // 图表全屏（页面内浮窗最大化）：面板里重画当前档主图，读数与图形与卡片同源
        S07FullscreenHost(
            state = fullscreen,
            unit = unit,
            stats = stats,
            metric = metric,
            selectedBucket = selectedBucket,
            onSelectBucket = { selectedBucket = it },
            a11yLabel = s07MainA11y(unit, stats, today),
            selectedCategory = selectedCategory,
            categoryTrend = selectedCategory?.let { viewModel.categoryTrendOf(unit.key, it) },
            categoryTrendLoading = categoryTrendLoading,
            previousMonth = if (unit == FinancePeriod.MONTH) {
                s07PreviousSeries(stats, previousMonthMap[currentMonth])
            } else {
                null
            },
        )
    }
}

/** 切档入场位移 4dp；淡入 120ms 取 --dur-state（见 `staggerEnterAt` 调用点）。 */
private val S07_PERIOD_SWITCH_RISE = 4.dp

/** 分类下钻时该档趋势的桶列表（类型别名让调用点免写 Map 泛型）。 */
internal typealias S07CategoryTrend = List<PeriodBucket>

/** 本档是否已有分类趋势数据（供外部判断空态，避免把「加载中」画成「没有」。 */
internal fun s07TrendOf(map: Map<String, List<PeriodBucket>>, key: String): S07CategoryTrend? = map[key]
