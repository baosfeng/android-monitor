package com.bsfeng.monitor.ui

// s02 实时事件流：页头 + 类型 chip + 热力条 + 时间线 + 五态 + 详情抽屉。
// 锚点（锚点账本）：screen-s02 / s02-content / s02-head /
// s02-sort / s02-chips / s02-loading / s02-empty / s02-empty-cta / s02-error / s02-error-retry /
// s02-edge / s02-filter-tip / s02-heatwrap。

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.ui.components.AppToast
import com.bsfeng.monitor.ui.components.Badge
import com.bsfeng.monitor.ui.components.BadgeTone
import com.bsfeng.monitor.ui.components.EdgeState
import com.bsfeng.monitor.ui.components.EmptyState
import com.bsfeng.monitor.ui.components.ErrorState
import com.bsfeng.monitor.ui.components.FiveState
import com.bsfeng.monitor.ui.components.StateSkeleton
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.components.rememberToastHostState
import com.bsfeng.monitor.ui.components.staggerEnterAt
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.pressFeedback
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.foundation.rememberLoadTimedOut
import com.bsfeng.monitor.ui.live.FiveStateDemo
import com.bsfeng.monitor.ui.live.FiveStateDemoBar
import com.bsfeng.monitor.ui.live.LiveFilter
import com.bsfeng.monitor.ui.live.MetaText
import com.bsfeng.monitor.ui.live.PLACEHOLDER
import com.bsfeng.monitor.ui.live.formatClock
import com.bsfeng.monitor.ui.live.groupByHourDesc
import com.bsfeng.monitor.ui.live.matching
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade
import kotlinx.coroutines.delay
import com.bsfeng.monitor.ui.live.groupStreamDesc
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod

// ── 文案口径（口径末尾「文案口径」逐字） ──
private const val TOAST_SORTED = "已按时间倒序排列"

/** 原型 .h1 行盒：28px × leading-tight 1.05 ≈ 29.4（CJK 自然行盒 41.3，会把页头撑高 12dp）。 */
private val HEAD_TITLE_LINE = 29.4.dp
private const val TOAST_WAITING = "监控中 · 等待事件"
private const val TOAST_RECONNECT = "正在重新连接采集服务…"
private const val EMPTY_TITLE = "还没有事件"
private const val EMPTY_ACTION = "刷新试试"
private const val EMPTY_DESC_READY = "无障碍服务已就绪。屏幕、应用、网络与充电一旦变化，就会按小时汇总到这里。"
private const val EMPTY_DESC_DENIED = "无障碍服务未授权（设置 → 无障碍服务 → 去开启）。开启后，屏幕、应用、网络与充电事件会自动汇总到这里。"
private const val ERROR_TITLE = "事件流读取失败"
private const val ERROR_DESC = "无障碍服务未连接，暂时收不到新事件。已记录的事件仍可查看。"
private const val ERROR_ACTION = "重新连接"
private const val EDGE_BADGE = "11,342 条"
/** 边界态超长行样例：仅调试演示可达（batch1.md §5 T2），产品页不会渲染。 */
private const val EDGE_SAMPLE =
    "微信 · 前台使用 128 分钟 32 秒 · 应用名很长时这一行会省略尾部，右侧箭头保持可见"
private const val EDGE_TEXT = "今日窗口已满"
private const val FILTER_TIP = "已按类型筛选"

/**
 * s02 实时事件流（原型 .open-design/src/screens/s02-实时事件流.html）。
 *
 * 结构：页头 → 类型 chip 筛选 → 24 格热力条 → 筛选提示 → 按小时分组的时间线（组头吸顶）→ 详情抽屉。
 * 五态由真实数据推导，debug 下可用「原型控制」覆盖。
 */
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 档位（今日 / 近 7 天 / 近 30 天）：VM 持有；三档统计一次取齐，切档零查库
    val periodState by viewModel.periodState.collectAsStateWithLifecycle()
    val period = periodState.period
    val periodStats = periodState.current
    val lastUpdatedAt by viewModel.lastUpdatedAt.collectAsStateWithLifecycle()
    val reconnectTick by viewModel.reconnectTick.collectAsStateWithLifecycle()
    // s01-recent-1..3：概览页传来的「滚到这一条」请求（一次性，时间线消费后清空）
    val pendingFocusId by viewModel.pendingLiveFocusId.collectAsStateWithLifecycle()
    val t = LocalDesignTokens.current
    val toast = rememberToastHostState()

    var filterIndex by remember { mutableIntStateOf(0) }
    // s01-recent-1..3：聚焦请求可能指向被当前类型筛选藏掉的事件 —— 先退回「全部」，
    // 否则时间线里根本没有这一行，滚动定位无从谈起（筛选本身是用户上一轮的临时选择）。
    LaunchedEffect(pendingFocusId) {
        if (pendingFocusId != null && filterIndex != 0) filterIndex = 0
    }
    var selected by remember { mutableStateOf<Record?>(null) }
    // 错态重连：整块转骨架，直到本轮刷新落地（lastUpdatedAt 前进）再回真实态
    var reconnecting by remember { mutableStateOf(false) }
    var reconnectBaseline by remember { mutableLongStateOf(0L) }
    var reconnectTickBaseline by remember { mutableLongStateOf(0L) }

    // 抽屉关闭后焦点回触发它的那一行（行可能已滚出屏 → 失败不崩）
    val rowRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var pendingRowFocus by remember { mutableStateOf<String?>(null) }

    // 进屏 / 切筛选时重新开窗：窗口内首次挂载的组头与行才播入场动画
    val enterWindow = remember { EnterWindow() }
    LaunchedEffect(filterIndex) {
        enterWindow.reopen()
        delay(ENTER_WINDOW_MS)
        enterWindow.close()
    }
    LaunchedEffect(pendingRowFocus) {
        val id = pendingRowFocus ?: return@LaunchedEffect
        runCatching { rowRequesters[id]?.requestFocus() }
        pendingRowFocus = null
    }
    // 骨架退出的两个信号：① 本轮刷新成功推进了 lastUpdatedAt；② 本轮重连尝试结束
    // （成功或失败都会推进 reconnectTick）。只看 ① 时「再失败」会永久卡在骨架、回不到错态。
    LaunchedEffect(lastUpdatedAt, reconnectTick) {
        if (reconnecting && (lastUpdatedAt > reconnectBaseline || reconnectTick > reconnectTickBaseline)) {
            reconnecting = false
        }
    }

    val filter = LiveFilter.entries[filterIndex]
    val visibleEvents = remember(state.recentEvents, filterIndex) {
        state.recentEvents.matching(filter)
    }
    // 当前档窗口内的已加载事件（切档时 VM 已把 recentEvents 换成该档的第一页）
    val periodEventCount = periodState.eventCount
    // A10：requester 表按当前可见行裁剪。focusRequesterFor 在每行组合时 getOrPut，
    // LazyColumn 只回收 composable、不回收这张 Map —— 不裁的话滚动过的事件会永久累计。
    // 待回焦的 id 与抽屉里的 id 一并保留：那一行可能刚好不在当前页。
    val visibleRowIds = remember(visibleEvents, pendingRowFocus, selected?.id) {
        buildSet {
            visibleEvents.forEach { add(it.id) }
            pendingRowFocus?.let { add(it) }
            selected?.id?.let { add(it) }
        }
    }
    LaunchedEffect(visibleRowIds) { rowRequesters.retainOnly(visibleRowIds) }
    // 分组粒度跟档：今日按小时、7 / 30 天按日（与图的桶同源，见 groupStreamDesc）
    val groups = remember(visibleEvents, period) { groupStreamDesc(visibleEvents, period) }

    // 骨架兜底（与 s01/s06/s07 同一件，见 foundation/LoadTimeout.kt）：事件表被占用 / 损坏时
    // state.isLoading 可能一直不翻 false，页面就永久停在骨架 —— 没有文案、没有重试入口，
    // 用户只能杀进程。8 秒后按读取失败处理，至少给得出「重新连接」这个出口。
    val loadingLike = reconnecting || (state.isLoading && periodEventCount == 0)
    val timedOut = rememberLoadTimedOut(loadingLike)
    val realState = when {
        timedOut -> FiveState.ERROR
        loadingLike -> FiveState.LOADING
        state.loadError != null -> FiveState.ERROR
        periodEventCount == 0 -> FiveState.EMPTY
        else -> FiveState.POPULATED
    }
    val shownState = FiveStateDemo.effective(realState)

    // chip 计数按**当前档**的构成算（原来只认今日 typeCounts，切档后 chip 数字不跟着变）
    val filterCounts = remember(periodStats) {
        periodStats.composition.associate { it.category to it.count }
    }
    fun countOf(f: LiveFilter): Int =
        if (f == LiveFilter.ALL) periodStats.events.total.toInt()
        else f.types.sumOf { filterCounts[it] ?: 0 }

    fun closeSheet() {
        val id = selected?.id
        selected = null
        if (id != null) pendingRowFocus = id
    }

    BackHandler(enabled = selected != null) { closeSheet() }

    Box(modifier.fillMaxSize().testTag("screen-s02")) {
        Column(Modifier.fillMaxSize().testTag("s02-content")) {
            // pane 锚点按档（原型 .s02-pane[data-panel]）：下面用字面量 when，对账脚本要认得出
            LivePageHead(
                count = periodEventCount,
                lastUpdatedAt = lastUpdatedAt,
                onSortClick = { toast.show(TOAST_SORTED) },
                period = period,
            )

            // 档位条（锚点 s02-range）：今日 / 近 7 天 / 近 30 天
            LiveRangeSegment(
                selected = period,
                onSelect = {
                    if (it != period) {
                        viewModel.setPeriod(it)
                        filterIndex = 0
                    }
                },
            )

            // 一档的内容包一层：pane 锚点（s02-pane-today / -7d / -30d）落在整块上，
            // weight(1f) 从时间线移到这层，切档时外层结构不变
            Column(
                Modifier.fillMaxWidth().weight(1f).then(
                    when (period) {
                        OverviewPeriod.TODAY -> Modifier.testTag("s02-pane-today")
                        OverviewPeriod.WEEK -> Modifier.testTag("s02-pane-7d")
                        OverviewPeriod.MONTH -> Modifier.testTag("s02-pane-30d")
                    },
                ),
            ) {
            // 一档的内容：有数据时整块（chip / 主图 / 活跃强度 / 事件构成 / 时间线）都进同一个
            // LazyColumn —— 393×852 下一档的头部就有 600+dp（7/30 天的构成环 + 7 行图例占一半），
            // 摆在固定 Column 里会把下方的环与图例直接裁掉（真机验收看到的「只有卡头」就是这个）。
            // 空 / 错 / 边界三态内容短，仍走固定 Column。
            if (shownState == FiveState.POPULATED) {
                LiveEventTimeline(
                    groups = groups,
                    filter = filter,
                    enterWindow = enterWindow,
                    hasMore = state.hasMore,
                    isLoadingMore = state.isLoadingMore,
                    todayEventCount = periodEventCount,
                    loadedCount = state.recentEvents.size,
                    onSelect = { selected = it },
                    onLoadMore = { viewModel.loadMore() },
                    focusRequesterFor = { id -> rowRequesters.getOrPut(id) { FocusRequester() } },
                    focusRecordId = pendingFocusId,
                    onFocusConsumed = { viewModel.consumeLiveFocus() },
                    period = period,
                    header = {
                        s02HeaderItems(
                            period = period,
                            filterItems = LiveFilter.entries.map { it.label + " " + countOf(it) },
                            filterIndex = filterIndex,
                            onSelectFilter = { filterIndex = it },
                            activeMinutes = periodStats.activeMinutes.values(),
                            activeLabels = periodStats.activeMinutes.buckets.map { it.label },
                            composeEventCount = periodEventCount,
                            filterCounts = filterCounts,
                            composeTotal = periodStats.events.total.toInt(),
                            eventsSeries = periodStats.events,
                            selectedFilter = filter,
                            onPickType = { pick -> filterIndex = LiveFilter.entries.indexOf(pick) },
                            todayTypeCounts = state.typeCounts,
                            showFilterTip = filter != LiveFilter.ALL,
                        )
                    },
                )
            } else {
                LiveFilterChips(
                    items = LiveFilter.entries.map { it.label + " " + countOf(it) },
                    selectedIndex = filterIndex,
                    onSelect = { filterIndex = it },
                )
                LiveIntensityPanel(
                    hourlyIntensity = periodStats.activeMinutes.values(),
                    period = period,
                    labels = periodStats.activeMinutes.buckets.map { it.label },
                    modifier = Modifier.testTag("s02-heatwrap"),
                )
                if (filter != LiveFilter.ALL) LiveFilterTip()
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when (shownState) {
                        FiveState.LOADING -> LiveLoadingBlock()
                        FiveState.EMPTY -> EmptyState(
                            text = if (state.accessibilityEnabled) EMPTY_DESC_READY else EMPTY_DESC_DENIED,
                            title = EMPTY_TITLE,
                            icon = Icons.Outlined.Widgets,
                            actionLabel = EMPTY_ACTION,
                            onAction = {
                                toast.show(TOAST_WAITING)
                                viewModel.retry()
                            },
                            actionModifier = Modifier.testTag("s02-empty-cta"),
                            modifier = Modifier.testTag("s02-empty"),
                        )
                        FiveState.ERROR -> ErrorState(
                            text = ERROR_DESC,
                            title = ERROR_TITLE,
                            actionLabel = ERROR_ACTION,
                            onRetry = {
                                reconnectBaseline = lastUpdatedAt
                                reconnectTickBaseline = reconnectTick
                                reconnecting = true
                                toast.show(TOAST_RECONNECT)
                                viewModel.retry()
                            },
                            actionModifier = Modifier.testTag("s02-error-retry"),
                            modifier = Modifier.testTag("s02-error"),
                        )
                        FiveState.EDGE -> EdgeState(
                            text = EDGE_TEXT + " · 缺失字段：" + PLACEHOLDER,
                            modifier = Modifier.testTag("s02-edge"),
                            content = {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = EDGE_SAMPLE,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = t.fg2,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(t.space3))
                                    Badge(EDGE_BADGE, tone = BadgeTone.Accent)
                                }
                            },
                        )
                        FiveState.POPULATED -> Unit
                    }
                }
            }
            }

            FiveStateDemoBar()
        }

        selected?.let { record ->
            // 抽屉里的「前后 5 分钟」：换一条就重查（key 用 id，不重算 timestamp）
            val neighbors by produceState(emptyList<Record>(), record.id) {
                value = viewModel.contextAround(record)
            }
            EventDetailSheet(
                record = record,
                toast = toast,
                onDismiss = { closeSheet() },
                neighbors = neighbors,
                onSelectNeighbor = { selected = it },
            )
        }

        AppToast(
            message = toast.message,
            onDismiss = { toast.clear() },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/**
 * 把 requester 表裁剪到当前可见行集合（A10）。
 *
 * 泛型而不是只收 FocusRequester：单测不需要构造 Compose 对象，直接拿 String 断言
 * 「表大小 ≤ 当前列表长度」；生产调用点见 [MainScreen]。
 */
internal fun <V> MutableMap<String, V>.retainOnly(visibleIds: Collection<String>) {
    keys.retainAll(visibleIds.toSet())
}

/**
 * 页头副标题：按档写「今日已记录 / 近 7 天共 / 近 30 天共」。
 *
 * 原来固定写「今日已记录 N 条」，切到 30 天档就变成「今日已记录 491 条」——491 是 30 天的量，
 * 冠以「今日」即假读数（真机验收发现）。
 */
internal fun liveHeadCountText(period: OverviewPeriod, count: Int): String = when (period) {
    OverviewPeriod.TODAY -> "今日已记录 " + count + " 条"
    OverviewPeriod.WEEK -> "近 7 天共 " + count + " 条"
    OverviewPeriod.MONTH -> "近 30 天共 " + count + " 条"
}

/** 页头：「{按档计数文案} · 最近更新 HH:mm」+ 大标题 + 排序按钮（44dp，0.96，LIGHT）。 */
@Composable
internal fun LivePageHead(
    count: Int,
    lastUpdatedAt: Long,
    onSortClick: () -> Unit,
    period: OverviewPeriod = OverviewPeriod.TODAY,
) {
    val t = LocalDesignTokens.current
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("s02-head")
            // 原型 .screen-head：padding 8 16 12、align-items:flex-start（锚点 s02-head 的 y=8、盒高 78）
            .padding(start = t.space4, end = t.space4, top = t.space2, bottom = t.space3),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            MetaText(
                liveHeadCountText(period, count) + " · 最近更新 " +
                    (if (lastUpdatedAt > 0L) formatClock(lastUpdatedAt) else PLACEHOLDER),
            )
            Spacer(Modifier.height(t.space2))
            // 原型 .h1 行盒 = 28 × leading-tight(1.05) ≈ 29.4；CJK 自然行盒 41.3，
            // 固定盒 + unbounded 让行盒按原型取值、字形完整绘制（台账「固定盒 + unbounded」解法）
            Box(Modifier.height(HEAD_TITLE_LINE)) {
                Text(
                    "实时事件流",
                    style = MaterialTheme.typography.headlineMedium,
                    color = t.fg,
                    modifier = Modifier.wrapContentHeight(Alignment.Top, unbounded = true),
                )
            }
        }
        Spacer(Modifier.width(t.space3))
        Box(
            modifier = Modifier
                .size(t.tapMin)
                .pressFeedback(interaction)
                .clip(CircleShape)
                .background(t.surface)
                .border(1.dp, t.borderSoft, CircleShape)
                .keyboardFocusRing(CircleShape)
                .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                    haptic(HapticTone.LIGHT)
                    onSortClick()
                }
                .testTag("s02-sort"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Sort,
                contentDescription = "按时间倒序排列",
                tint = t.fg2,
                modifier = Modifier.size(t.iconSize / 2),
            )
        }
    }
}

/** 类型筛选 chip 组：六选一互斥；键盘左右方向键即时切换；Tab 只停当前选中项。 */
@Composable
internal fun LiveFilterChips(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val requesters = remember(items.size) { List(items.size) { FocusRequester() } }
    var pendingFocusIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(pendingFocusIndex) {
        pendingFocusIndex?.let { index ->
            runCatching { requesters[index].requestFocus() }
            pendingFocusIndex = null
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("s02-chips")
            // 原型 .s02-chips 的 padding 是 0 16 8 16（盒高 52 = chip 44 + 下内边距 8）
            .padding(start = t.space4, end = t.space4, bottom = t.space2),
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        items.forEachIndexed { index, label ->
            LiveFilterChip(
                label = label,
                selected = index == selectedIndex,
                canFocus = index == selectedIndex,
                focusRequester = requesters[index],
                onClick = {
                    haptic(HapticTone.LIGHT)
                    onSelect(index)
                },
                onMove = { step ->
                    val next = (index + step + items.size) % items.size
                    onSelect(next)
                    pendingFocusIndex = next
                },
            )
        }
    }
}

/** 单个筛选 chip：选中底 fg 7% / 描边 fg 24% / 字重 600，切换 --dur-state。 */
@Composable
private fun LiveFilterChip(
    label: String,
    selected: Boolean,
    canFocus: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onMove: (Int) -> Unit,
) {
    val t = LocalDesignTokens.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(t.radiusPill)
    val bg by animateColorAsState(
        targetValue = if (selected) t.fgFade(7) else androidx.compose.ui.graphics.Color.Transparent,
        animationSpec = tween(t.durState),
        label = "s02ChipBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) t.fg else t.fg2,
        animationSpec = tween(t.durState),
        label = "s02ChipFg",
    )
    val stroke by animateColorAsState(
        targetValue = if (selected) t.fgFade(24) else t.border,
        animationSpec = tween(t.durState),
        label = "s02ChipStroke",
    )
    Box(
        modifier = Modifier
            .height(t.tapMin)
            .focusRequester(focusRequester)
            .focusProperties { this.canFocus = canFocus }
            .pressFeedback(interaction)
            .keyboardFocusRing(shape)
            .clip(shape)
            .background(bg)
            .border(1.dp, stroke, shape)
            .testTag("chip.filter")
            .clickable(interactionSource = interaction, indication = LocalIndication.current) { onClick() }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        onMove(-1)
                        true
                    }
                    Key.DirectionRight -> {
                        onMove(1)
                        true
                    }
                    else -> false
                }
            }
            .padding(horizontal = t.space4),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}

/** 筛选提示行：仅类型 ≠ 全部时出现；纯说明文案，不可点、不可关闭。 */
@Composable
internal fun LiveFilterTip(modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    Text(
        text = FILTER_TIP,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = t.space4, vertical = t.space1)
            .testTag("s02-filter-tip"),
        style = MaterialTheme.typography.labelSmall,
        color = t.muted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 加载骨架：3 行、1400ms shimmer，不接收点击、不可聚焦。 */
@Composable
private fun LiveLoadingBlock() {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = LocalDesignTokens.current.space4)
            .testTag("s02-loading"),
    ) {
        StateSkeleton()
    }
}

/** 通用 CTA：44dp、按下 0.96、LIGHT 触感、键盘焦点环。 */
@Composable
internal fun LiveActionButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    val shape = RoundedCornerShape(t.radiusPill)
    Box(
        modifier = modifier
            .heightIn(min = t.tapMin)
            .pressFeedback(interaction)
            .clip(shape)
            .background(t.surface)
            .border(1.dp, t.borderSoft, shape)
            .keyboardFocusRing(shape)
            .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                haptic(HapticTone.LIGHT)
                onClick()
            }
            .padding(horizontal = t.space4),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = t.fg,
            maxLines = 1,
            modifier = Modifier.testTag("button.action"),
        )
    }
}
/**
 * s02 档位条（锚点 s02-range）：今日 / 近 7 天 / 近 30 天。
 *
 * 复用公共 SegmentedControl：键盘 ← → / Home / End、选中 pill、LIGHT 触觉都已内建，
 * 这里只负责「档位 ↔ 下标」映射（与 s01 的 RangeSegment 同一视觉）。
 */
@Composable
internal fun LiveRangeSegment(
    selected: OverviewPeriod,
    onSelect: (OverviewPeriod) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    com.bsfeng.monitor.ui.components.SegmentedControl(
        options = listOf("今日", "近 7 天", "近 30 天"),
        selectedIndex = livePeriodIndexOf(selected),
        onSelect = { index -> onSelect(livePeriodAt(index)) },
        modifier = modifier.padding(horizontal = t.space4).testTag("s02-range"),
    )
}

/** 档位 → 分段下标（与 [livePeriodAt] 互为反函数）。 */
internal fun livePeriodIndexOf(period: OverviewPeriod): Int = when (period) {
    OverviewPeriod.TODAY -> 0
    OverviewPeriod.WEEK -> 1
    OverviewPeriod.MONTH -> 2
}

/** 分段下标 → 档位。 */
internal fun livePeriodAt(index: Int): OverviewPeriod = when (index) {
    0 -> OverviewPeriod.TODAY
    1 -> OverviewPeriod.WEEK
    else -> OverviewPeriod.MONTH
}