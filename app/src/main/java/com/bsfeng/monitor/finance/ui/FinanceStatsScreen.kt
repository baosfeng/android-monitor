package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 五档重排（.open-design/src/screens/s07-统计分析.html）；
// 职责：统计页装配 —— 顶栏 + 五档条 + 时间行 + KPI + 五态分发。
// 五档内容（主图 / 分类构成 / 概况）见 FinanceStatsPeriodSection.kt；档位是**页面局部**状态（默认本月）。
// 锚点见 scripts/anchor-ledger.tsv 的 s07-* 行。

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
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
import com.bsfeng.monitor.ui.components.AppToast
import com.bsfeng.monitor.ui.components.ErrorState
import com.bsfeng.monitor.ui.components.FiveState
import com.bsfeng.monitor.ui.components.MotionToken
import com.bsfeng.monitor.ui.components.rememberChartFullscreenState
import com.bsfeng.monitor.ui.components.rememberToastHostState
import com.bsfeng.monitor.ui.components.staggerEnterAt
import com.bsfeng.monitor.ui.foundation.pageBackdrop
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate

/**
 * s07 统计分析：**五档驱动整页**（今日 / 本周 / 本月 / 本年 / 全部）。
 *
 * 档位是页面局部状态（rememberSaveable，默认本月），不复用 s04 的 vm.selectedPeriod：
 * 共用会让「进来先看本月」变成「把 s04 的档位悄悄改成月」。
 *
 * 数据源（一次取齐，切档零查库）：
 * - 本月档：monthStats（浏览月整月区间 + 逐日桶）+ monthBreakdown；
 * - 其余档：allPeriods 里对应档 + periodBreakdown[unitKey]。
 *
 * 五态按当前档判定：当前档没数据而其它档有 → 空态只顶掉该档内容区，五档条不收起（否则切不回来）。
 */
@Composable
fun FinanceStatsScreen(
    currentMonth: String,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FinanceViewModel? = null,
    /** 空态 CTA「新增一笔」的目标（原型 s07-empty-add）；未传时空态只显示文案。 */
    onAddClick: (() -> Unit)? = null,
    /**
     * 从「新增一笔」表单返回本页时自增的信号（锚点 s07-empty-add · 移除后「焦点回本按钮」）。
     *
     * 表单页会把本页整屏卸载，返回时是**重新组合**的一屏：滚动位置与焦点都不会自动回来，
     * 所以由导航方在返回时把信号 +1，本页据此把焦点放回空态卡上的按钮。0 = 不做任何焦点动作。
     */
    returnFocusTick: Int = 0,
) {
    val t = LocalDesignTokens.current
    val vm = viewModel ?: rememberFinanceViewModel()
    val noTxs = remember { MutableStateFlow<List<Transaction>>(emptyList()) }
    val noStats = remember { MutableStateFlow<PeriodStats?>(null) }
    val noBreakdown = remember { MutableStateFlow<List<CategoryAmount>>(emptyList()) }
    val noPeriodBreakdown = remember { MutableStateFlow<Map<String, List<CategoryAmount>>>(emptyMap()) }
    val transactions by (vm?.monthlyTransactions ?: noTxs).collectAsState()
    val loading = vm?.loading?.collectAsState()?.value == true
    // 真实聚合查询失败（同 s04 口径）：此前 s07 的错态只能由 8s 超时或演示条触发
    val loadFailed = vm?.loadFailed?.collectAsState()?.value == true
    val monthNotice by (vm?.monthNotice ?: remember { MutableStateFlow<String?>(null) }).collectAsState()
    val allPeriods by (vm?.allPeriodStats ?: remember { MutableStateFlow<List<PeriodStats>>(emptyList()) })
        .collectAsState()
    val monthStats by (vm?.monthStats ?: noStats).collectAsState()
    val monthBreakdown by (vm?.monthBreakdown ?: noBreakdown).collectAsState()
    val periodBreakdown by (vm?.periodBreakdown ?: noPeriodBreakdown).collectAsState()
    val toast = rememberToastHostState()
    // 分类下钻 / 上月同期的数据源（页面级订阅：切档不重取，按档缓存见 ViewModel）
    val categoryTrendMap by (vm?.categoryTrend ?: remember { MutableStateFlow<Map<String, List<PeriodBucket>>>(emptyMap()) })
        .collectAsState()
    val categoryTrendLoading by (vm?.categoryTrendLoading ?: remember { MutableStateFlow(false) })
        .collectAsState()
    val previousMonthMap by (vm?.previousMonthStats ?: remember { MutableStateFlow<Map<String, PeriodStats>>(emptyMap()) })
        .collectAsState()
    // 全屏浮窗：五档共用一份（切档不关闭浮窗，用户还在看那张图）
    val fullscreen = rememberChartFullscreenState()

    // 档位：rememberSaveable 保住旋转 / 进程重建后的选择；默认「本月」（原型 #s07-period-month checked）
    var periodIndex by rememberSaveable { mutableIntStateOf(financePeriodIndexOf(S07_DEFAULT_PERIOD)) }
    val unit = financePeriodAt(periodIndex)
    val today = remember { LocalDate.now() }
    // 本档数据源：本月档跟月份条走，其余档走五档一次取齐的结果
    val stats = if (unit == FinancePeriod.MONTH) monthStats else vm?.periodStatsOf(allPeriods, unit)
    val breakdown = if (unit == FinancePeriod.MONTH) monthBreakdown else periodBreakdown[unit.key].orEmpty()
    val periodHasData = stats?.hasData == true

    // 第三轮：跨图联动状态（分类 / 桶 / 指标）都在页面级 remember —— 切档重置选中项，
    // 指标按档记忆（切回来还是上次那一档）。三者都不进 ViewModel。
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

    val listState = rememberLazyListState()
    // 切档滚动锚点：内容高度各档不同（本月档有日历热力图、今日档更短），
    // 切档前记下「首个可见项 + 偏移」，新内容布局后原样复位，读者不会被甩到别处。
    var scrollAnchor by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(scrollAnchor) {
        val anchor = scrollAnchor ?: return@LaunchedEffect
        scrollAnchor = null
        // scrollToItem 只是改滚动目标（无动画）：与切档同批生效，不会先闪一帧旧位置
        listState.scrollToItem(anchor.first, anchor.second)
    }

    val control = rememberFinanceStateControl()
    var retrying by remember { mutableStateOf(false) }
    var loadTimedOut by remember { mutableStateOf(false) }
    // 锚点 s07-error「焦点落到『重新计算』」/ s07-empty「焦点落到标题」/ s07-retry「成功后回到列表首项」
    val retryFocus = remember { FocusRequester() }
    val emptyTitleFocus = remember { FocusRequester() }
    val addFocus = remember { FocusRequester() }
    val monthPrevFocus = remember { FocusRequester() }
    var refocusListHead by remember { mutableStateOf(false) }

    val loadingLike = (loading && transactions.isEmpty() && monthBreakdown.isEmpty()) || retrying
    // 任意一档有数据 = 库里有账：不能只看当前档（今日为空不等于整库为空）
    val anyPeriodData = allPeriods.any { it.hasData } || monthStats?.hasData == true
    val realEmpty = !loadingLike && !anyPeriodData && transactions.isEmpty() && monthBreakdown.isEmpty()
    val derivedState = when {
        // 锚点 s07-loading：超过 8s 仍无数据 → 错误态（先于 LOADING 判定）
        loadTimedOut -> FiveState.ERROR
        loadingLike -> FiveState.LOADING
        // 真实聚合失败 → 错误态（不再落到空态卡，把「算不出来」说成「没有可统计的支出」）
        loadFailed -> FiveState.ERROR
        realEmpty -> FiveState.EMPTY
        else -> FiveState.POPULATED
    }
    val state = control.value ?: derivedState
    // 整库无数据 → 空态独占列表区（没有可切的档）；当前档无数据但别档有 → 只在内容区显示空态
    val globalEmpty = state == FiveState.EMPTY || (state == FiveState.POPULATED && realEmpty)
    val showEmptyCard = globalEmpty || (state == FiveState.POPULATED && !periodHasData)
    // 锚点 s07-error · 边界：有缓存 = 上一轮成功读到过东西，错误条贴首位、下方图表照常可读
    val hasCache = anyPeriodData || transactions.isNotEmpty() || monthBreakdown.isNotEmpty()

    // 进入本页 / 切月 / 数据刷新后重取「五档 + 各档分类构成」
    LaunchedEffect(currentMonth, transactions) { vm?.loadPeriods() }
    // 本月档才要上月同期（翻月 / 首次进页各取一次；失败保留旧值口径由 ViewModel 保证）
    LaunchedEffect(currentMonth) { vm?.loadPreviousMonth() }
    // 切档 / 切分类后补齐该分类在本档的逐桶趋势（缓存命中时 ViewModel 内部直接返回）。
    // 必须显式传 unit：s07 的档位是页面局部状态，与 ViewModel 的 selectedPeriod（默认今日）不是同一份值。
    // key 带 currentMonth：本月档翻月后区间变了，必须按新月重取（否则筛选图还停在旧月份）
    LaunchedEffect(unit, selectedCategory, currentMonth) {
        val picked = selectedCategory ?: return@LaunchedEffect
        vm?.loadCategoryTrend(picked, unit)
    }
    // 锚点 s07-loading：加载超过 8s 自动转错误态
    LaunchedEffect(loadingLike) {
        loadTimedOut = false
        if (loadingLike) {
            delay(8_000)
            loadTimedOut = true
        }
    }
    // 锚点 s07-retry：重试结束仍在错误态 → toast「仍未取到完整数据」；否则淡回图表
    LaunchedEffect(retrying, loading) {
        if (!retrying || loading) return@LaunchedEffect
        retrying = false
        if (vm?.loadFailed?.value == true || (transactions.isEmpty() && monthBreakdown.isEmpty())) {
            toast.show("仍未取到完整数据")
        } else {
            loadTimedOut = false
            control.select(null)
            refocusListHead = true
        }
    }
    // 锚点 s07-empty：进入空态时焦点落到标题（从表单返回的那一次除外 —— 落点是 CTA 按钮）
    LaunchedEffect(showEmptyCard) {
        if (!showEmptyCard || returnFocusTick > 0) return@LaunchedEffect
        withFrameNanos { }
        runCatching { emptyTitleFocus.requestFocus() }
    }
    // 锚点 s07-empty-add · 移除后：表单取消返回后焦点回「新增一笔」按钮
    LaunchedEffect(returnFocusTick) {
        if (returnFocusTick <= 0 || !showEmptyCard) return@LaunchedEffect
        withFrameNanos { }
        runCatching { addFocus.requestFocus() }
    }
    // 锚点 s07-error：进入错误态时焦点落到「重新计算」（错误态下 Tab 只停这一处）
    LaunchedEffect(state) {
        if (state != FiveState.ERROR) return@LaunchedEffect
        withFrameNanos { }
        runCatching { retryFocus.requestFocus() }
    }
    // 锚点 s07-retry · 移除后：焦点回列表首项（本月档 = 月份条「上个月」）
    LaunchedEffect(refocusListHead) {
        if (!refocusListHead) return@LaunchedEffect
        withFrameNanos { }
        runCatching { monthPrevFocus.requestFocus() }
        refocusListHead = false
    }

    Box(modifier.fillMaxSize().pageBackdrop().testTag("screen-s07")) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = t.space2, vertical = t.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FinanceIconButton(onClick = onBack, contentDescription = "返回") { label ->
                    Icon(Icons.Filled.ChevronLeft, contentDescription = label, tint = t.accent, modifier = Modifier.size(t.iconSize))
                }
                Text(
                    "统计分析",
                    style = MaterialTheme.typography.titleLarge,
                    color = t.fg,
                    modifier = Modifier
                        .padding(start = t.space2)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { control.toggleBar() },
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("s07-content"),
                // 底部避让：为底部 Tab 条留出高度（fab-size 56 + 8dp）
                contentPadding = PaddingValues(bottom = t.fabSize + t.space2),
            ) {
                val errorCard = financeErrorAsCard(state, hasCache)
                when {
                    state == FiveState.LOADING -> item(key = "loading") {
                        StatsSkeleton(Modifier.testTag("s07-loading").padding(t.space4))
                    }
                    errorCard -> item(key = "error") {
                        ErrorState(
                            text = "聚合查询超时，图表数据不完整",
                            title = "统计计算失败",
                            actionLabel = "重新计算",
                            onRetry = {
                                retrying = true
                                vm?.loadCurrentMonth()
                            },
                            modifier = Modifier.testTag("s07-error"),
                            actionModifier = Modifier.testTag("s07-retry").focusRequester(retryFocus),
                        )
                    }
                    else -> {
                        // 有缓存：错误条贴首位，下方已算出的图表仍然可读
                        if (state == FiveState.ERROR) item(key = "errorbar") {
                            FinanceInlineErrorBar(
                                title = "统计计算失败",
                                text = "聚合查询超时，图表数据不完整",
                                actionLabel = "重新计算",
                                onRetry = {
                                    retrying = true
                                    vm?.loadCurrentMonth()
                                },
                                modifier = Modifier.testTag("s07-error").padding(horizontal = t.space4, vertical = t.space2),
                                actionModifier = Modifier.testTag("s07-retry").focusRequester(retryFocus),
                            )
                        }
                        if (globalEmpty) {
                            item(key = "empty") {
                                StatsEmptyState(unit, onAddClick, emptyTitleFocus, addFocus)
                            }
                        } else {
                            item(key = "periodbar") {
                                FinanceStatsPeriodBar(
                                    selected = unit,
                                    onSelect = { period ->
                                        // 切档：先记滚动锚点，再把选中项重置；指标按档记忆（不重置成支出）
                                        scrollAnchor = listState.firstVisibleItemIndex to
                                            listState.firstVisibleItemScrollOffset
                                        periodIndex = financePeriodIndexOf(period)
                                        // 切档**保留**分类筛选：五档都接通了下钻（本周档 2026-11 起补齐），
                                        // 用户在看「餐饮 · 本月」→ 切本周继续看「餐饮 · 本周」；
                                        // 趋势由下方 LaunchedEffect 按新档重取。
                                        selectedBucket = -1
                                        fullscreen.close()
                                    },
                                    modifier = Modifier.testTag("s07-periodbar"),
                                )
                            }
                            item(key = "timerow") {
                                if (unit == FinancePeriod.MONTH) {
                                    FinanceStatsMonthBlock(
                                        monthText = monthLabelOf(currentMonth),
                                        categoryCount = monthBreakdown.size,
                                        onPrevious = onPreviousMonth,
                                        onNext = onNextMonth,
                                        previousModifier = Modifier.testTag("s07-prev").focusRequester(monthPrevFocus),
                                        nextModifier = Modifier.testTag("s07-next"),
                                        // 浏览月 ≠ 当前月才出现；点击回当月并重取当月数据（loadMonth）
                                        showToday = currentMonth != FinanceViewModel.currentMonthStr(),
                                        onToday = { vm?.goToCurrentMonth() },
                                        todayModifier = Modifier.testTag("s07-month-today"),
                                    )
                                } else {
                                    FinanceStatsRangeHint(unit, stats, today, Modifier.testTag("s07-rangehint"))
                                }
                            }
                            item(key = "kpis") {
                                Spacer(Modifier.height(t.space3))
                                FinanceStatsKpiRow(stats = stats, modifier = Modifier.testTag("s07-kpis"))
                            }
                            if (state == FiveState.EDGE) item(key = "edge") {
                                FinanceStatsEdgeSection(
                                    Modifier.testTag("s07-edge").padding(horizontal = t.space4, vertical = t.space2),
                                )
                            }
                            if (periodHasData) {
                                item(key = "pane") {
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
                                            // 选了分类就取该分类在当前档的逐桶趋势（显式传当前档）；
                                            // 清除时不查库（恢复主图即可）
                                            if (picked != null) vm?.loadCategoryTrend(picked, unit)
                                        },
                                        selectedBucket = selectedBucket,
                                        onSelectBucket = { selectedBucket = it },
                                        metric = metric,
                                        onMetricChange = { metricByUnit[unit] = it },
                                        fullscreen = fullscreen,
                                        // 趋势按当前档 + 当前分类取（键由 ViewModel 拼，界面不自己拼）
                                        categoryTrend = selectedCategory?.let { vm?.categoryTrendOf(unit.key, it) },
                                        categoryTrendLoading = categoryTrendLoading,
                                        previousMonth = if (unit == FinancePeriod.MONTH) {
                                            previousMonthMap[currentMonth]
                                        } else {
                                            null
                                        },
                                        // 切档入场：本档内容淡入 120ms（--dur-state）+ 上移 4dp。
                                        // 复用 staggerEnterAt：index 变即重播，maxSteps = 0 去掉逐项延迟，
                                        // riseFrom 4dp 落在绘制期 graphicsLayer（不改布局，不推动滚动）；
                                        // 减弱动效档由基元自己 snap 到终态。
                                        modifier = Modifier.staggerEnterAt(
                                            index = periodIndex,
                                            durationToken = MotionToken.State,
                                            maxSteps = 0,
                                            riseFrom = S07_PERIOD_SWITCH_RISE,
                                        ),
                                    )
                                }
                            } else {
                                item(key = "empty") {
                                    StatsEmptyState(unit, onAddClick, emptyTitleFocus, addFocus)
                                }
                            }
                            item(key = "bottom") { Spacer(Modifier.height(t.space4)) }
                        }
                    }
                }
            }
        }

        FinanceStateBar(control = control, modifier = Modifier.align(Alignment.BottomStart).padding(t.space4))

        AppToast(
            message = monthNotice ?: toast.message,
            onDismiss = { if (monthNotice != null) vm?.consumeMonthNotice() else toast.clear() },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = t.space12),
        )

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
            categoryTrend = selectedCategory?.let { vm?.categoryTrendOf(unit.key, it) },
            categoryTrendLoading = categoryTrendLoading,
            previousMonth = if (unit == FinancePeriod.MONTH) {
                s07PreviousSeries(stats, previousMonthMap[currentMonth])
            } else {
                null
            },
        )
    }
}

/** s07 页面的默认档（原型 #s07-period-month checked）。 */
internal val S07_DEFAULT_PERIOD: FinancePeriod = FinancePeriod.MONTH

/** s04 侧（ViewModel.selectedPeriod）的默认档；两者不同源，见 S07FilterPeriodTest。 */
internal val S04_DEFAULT_PERIOD: FinancePeriod = FinancePeriod.DAY

/** 切档入场位移 4dp；淡入 120ms 取 --dur-state（见 item(key = "pane") 的 staggerEnterAt 调用）。 */
private val S07_PERIOD_SWITCH_RISE = 4.dp