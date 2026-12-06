package com.bsfeng.monitor.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bsfeng.monitor.MonitorApp
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.AppUsageStat
import com.bsfeng.monitor.record.RecordAggregates
import com.bsfeng.monitor.device.EventNeighborhood
import com.bsfeng.monitor.record.RecordPageCursor
import com.bsfeng.monitor.service.MonitorAccessibilityService
import com.bsfeng.monitor.skip.SkipConfig
import com.bsfeng.monitor.util.AccessibilityStatus
import com.bsfeng.monitor.util.AppUtils
import com.bsfeng.monitor.ui.live.LivePeriodController
import com.bsfeng.monitor.ui.live.LivePeriodState
import com.bsfeng.monitor.ui.live.startOfDay
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodDataFeed
import com.bsfeng.monitor.record.MonitorPauseGate
import com.bsfeng.monitor.util.DebugConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
/**
 * 一轮取数的结果：已加载的几页事件 + 窗口总数 + 类型构成。
 *
 * [total] / [typeCounts] 来自 SQL 聚合（COUNT / GROUP BY），不是对 [events] 数出来的 ——
 * 分页之后内存里只有前几页，任何「按列表算总数」的做法都会把页头计数算成 20。
 */
private data class LiveSnapshot(
    val events: List<Record>,
    val total: Int,
    val typeCounts: Map<RecordType, Int>,
)

class MainViewModel : ViewModel() {
    private val app = MonitorApp.instance
    private val store = app.container.recordStore

    /**
     * s02 的档位控制器：三档统计 + 按档取窗口事件。
     *
     * 放在这里而不是另起 ViewModel：档位只是实时页的一组字段，另起一个 VM 会让
     * 「当前事件列表」与「当前档位」分属两个状态源，清空今日 / 暂停 / 轮询要各改两处。
     */
    private val periods = LivePeriodController(
        // 与 OverviewViewModel 同一做法：聚合器按需 new，不进 DI 容器（容器在 core/di，属别的职责）
        PeriodDataFeed(store, RecordAggregates(app.container.databaseHelper)),
    )

    /** 当前档位快照（今日 / 近 7 天 / 近 30 天）；切档不查库。 */
    private val _periodState = MutableStateFlow(LivePeriodState())
    val periodState: StateFlow<LivePeriodState> = _periodState.asStateFlow()

    /**
     * 切换档位：重算事件列表的分页起点，并把已加载行数收敛回第一页。
     *
     * 与旧实现同一线程口径，但查询从「整月窗口全量」降为「LIMIT 20 的索引查询」，
     * 主线程不再等一次近 30 天的全表反序列化。
     */
    fun setPeriod(period: OverviewPeriod) {
        if (periods.period == period) return
        periods.setPeriod(period)
        applySnapshot(loadPages(System.currentTimeMillis(), PAGE_SIZE))
    }

    /**
     * 按当前档取「至少 [targetRows] 行」（时间倒序），首屏与轮询共用。
     *
     * 轮询保持已加载的行数：用户滚到第 N 页后不会被拉回第一页。最多 ceil(targetRows / PAGE_SIZE)
     * 次 keyset 查询，每次只回 PAGE_SIZE 行 —— 30 天档不再把一个月（含 detail JSON）读回内存再排序。
     * 计数 / 类型构成走 SQL 聚合，不再对整段 Record 做 groupingBy。
     */
    private fun loadPages(now: Long, targetRows: Int): LiveSnapshot {
        periods.refresh(now) { e -> Log.w("MainViewModel", "三档统计刷新失败，保留上一轮结果", e) }
        val header = periods.page(now, PAGE_SIZE)
        val rows = header.firstPage.toMutableList()
        var page = header.firstPage
        // 不满一页 = 窗口里没有下一行了；否则按断点续取，直到凑够已加载的行数
        while (rows.size < targetRows && page.size == PAGE_SIZE) {
            val last = page.last()
            page = periods.pageBefore(now, RecordPageCursor(last.timestamp, last.id), PAGE_SIZE)
            if (page.isEmpty()) break
            rows += page
        }
        return LiveSnapshot(events = rows, total = header.total, typeCounts = header.typeCounts)
    }

    /** 把本轮取数结果推给 UI：内容没变就不发（StateFlow 每 3s 发一次会让整页重组）。 */
    private fun applySnapshot(snapshot: LiveSnapshot) {
        loadedEvents = snapshot.events
        periodTotalCount = snapshot.total
        val old = _state.value
        val next = old.copy(
            recentEvents = snapshot.events,
            // 页头与「全部」chip 要的是整档条数，不是已加载的前几页
            todayEventCount = snapshot.total,
            isLoadingMore = false,
            hasMore = snapshot.events.size < snapshot.total,
            // hourlyIntensity 不再由事件列表推导：分页后内存里只有前几页，画不出整档强度；
            // 热力条在 MainScreen 走 periodStats.activeMinutes（SQL 聚合），此字段已无读取点
            typeCounts = snapshot.typeCounts,
            isLoading = false,
            loadError = null,
        )
        if (next != old) _state.value = next
        syncPeriodState(snapshot.total)
    }

    /** 把档位快照与事件计数推到 UI（内容没变就不发，避免每 3s 整页重组）。 */
    private fun syncPeriodState(count: Int) {
        val next = periods.state(count)
        if (next != _periodState.value) _periodState.value = next
    }

    private val _state = MutableStateFlow(MonitorState())
    val state: StateFlow<MonitorState> = _state.asStateFlow()

    /**
     * 最近一次数据刷新时间（s02 页头「最近更新」）。
     *
     * 独立于 [state]：它每轮轮询都会变，若留在列表 state 里，data class 就永远不等 →
     * 每 3s 强制 emit 一次 → 整页重组 + LazyColumn DSL 重建。页头自己收这个值即可。
     */
    private val _lastUpdatedAt = MutableStateFlow(0L)
    val lastUpdatedAt: StateFlow<Long> = _lastUpdatedAt.asStateFlow()

    /**
     * 「前台应用监控」暂停态。
     *
     * 初值取 [MonitorPauseGate] 而不是 false：暂停态是落盘的，进程被系统杀掉重建后
     * 开关仍须停在「已暂停」，否则页头徽标会显示「运行中」而采集侧其实还堵着。
     */
    private val _isPaused = MutableStateFlow(MonitorPauseGate.isPaused)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    /**
     * 待聚焦的事件 id（s01-recent-1..3：概览点「最近事件」某行 → 切实时 Tab 并**把该条滚到可视区**）。
     *
     * 一次性事件：由概览页写入、MainScreen 消费后立即 [consumeLiveFocus]。用 StateFlow（而不是
     * Channel）是因为请求发生在切 Tab 之前 —— MainScreen 尚未组合，StateFlow 能把它留到首次订阅，
     * Channel 没有订阅者时也会留在缓冲里，但重进页面无法区分「新请求」与「上次没消费掉」。
     */
    private val _pendingLiveFocusId = MutableStateFlow<String?>(null)
    val pendingLiveFocusId: StateFlow<String?> = _pendingLiveFocusId.asStateFlow()

    /** 请求实时页聚焦某条事件（[Record.id] 是字符串主键；同一时刻只保留最后一次请求）。 */
    fun requestLiveFocus(recordId: String) {
        _pendingLiveFocusId.value = recordId
    }

    /** 消费聚焦请求：滚动与高亮已发生（或已判定无法定位），不再重复触发。 */
    fun consumeLiveFocus() {
        _pendingLiveFocusId.value = null
    }

    private val _debugEnabled = MutableStateFlow(DebugConfig.enabled)
    val debugEnabled: StateFlow<Boolean> = _debugEnabled.asStateFlow()

    /** 开屏跳过监控窗口（毫秒） */
    private val _watchWindowMs = MutableStateFlow(SkipConfig.watchWindowMs)
    val watchWindowMs: StateFlow<Long> = _watchWindowMs.asStateFlow()

    companion object {
        private const val PAGE_SIZE = 20
        /** 轮询周期：仅在 UI 订阅期间生效（见 [init]） */
        private const val POLL_MS = 3_000L
    }

    /** 当前档已加载的事件（时间倒序，最新的在前，由 keyset 分页逐页累积）。 */
    private var loadedEvents: List<Record> = emptyList()
    /** 当前档窗口内的总条数（SQL COUNT）；[loadedEvents].size 只是已加载的这几页。 */
    private var periodTotalCount = 0
    private var initialLoadDone = false

    init {
        viewModelScope.launch {
            loadDataInternal()  // 等待初次加载完成
            initialLoadDone = true
            // 轮询：只有 UI 正在订阅（本屏可见、且未退到后台——UI 侧用
            // collectAsStateWithLifecycle 收集）时才跑；订阅数为 0 直接挂起，
            // 不再出现「切走 Tab / 退到后台仍每 3s 干活」的情况。
            _state.subscriptionCount.collectLatest { subscribers ->
                if (subscribers <= 0) return@collectLatest
                // 先出数据再进入周期休眠：与 OverviewViewModel.init 同一口径，
                // 否则切回本 Tab 后要先空等一个 POLL_MS（3s）才刷新。
                while (true) {
                    refreshData()
                    delay(POLL_MS)
                }
            }
        }
        // 原「每秒检测活跃 App」的循环已移除：activeApp* 无任何 UI 消费，
        // 每秒一次主线程 StateFlow 发射（文本含秒数，逐秒都变）会让整屏每秒重组。
    }

    /**
     * 外部触发的加载（如切换 tab、手动刷新）。
     */
    fun loadData() {
        viewModelScope.launch(Dispatchers.IO) {
            checkAccessibilityStatus()
            loadDataInternal()
        }
    }

    /**
     * 内部初次加载 + 统计数据（挂起函数，确保串行执行）。
     */
    private suspend fun loadDataInternal() {
        checkAccessibilityStatus()
        try {
            val now = System.currentTimeMillis()
            // 数据库操作在 IO 线程；按当前档位取窗口（今日档 = 本地零点起，7 / 30 天档 = 整段窗口）。
            // 今日窗口必须取本地 00:00：原式 now - (now % 86400000L) 是 UTC 零点，UTC+8 下会把
            // 「昨天 08:00」之后的事件算进今天（见 ui/live/startOfDay 与 TodayWindowTest）。
            val snapshot = withContext(Dispatchers.IO) { loadPages(now, PAGE_SIZE) }

            // 先更新列表（尽快显示）：数据没变就不发（刷新时页面照常，列表不必重组）
            applySnapshot(snapshot)
            _lastUpdatedAt.value = now

            // 原「统计聚合」两次查询（getAppUsageRank + 按类型查 SCREEN）已删除：
            // 结果写进 appUsageStats / screenEvents，而全仓库没有任何读取点，
            // 等于每 3 秒白跑一次全窗口 GROUP BY 与一次全列 JSON 反序列化。
            // 将来真要做「应用排行」时，请连 SQL 一起写（按 package_name 分组，别再拿 label 当包名）。
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("MainViewModel", "加载今日数据失败", e)
            _state.value = _state.value.copy(
                isLoading = false,
                loadError = e.message ?: "今日事件读取失败"
            )
        }
    }

    /**
     * 轮询刷新：重新取当前档的已加载那几页，保持当前已加载的行数不变。
     * 新事件会自动出现在列表顶部（因为按时间倒序）。
     */
    private fun refreshData() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // 跨进程读设置 / 无障碍服务列表：留在 IO，且吃 30s TTL 缓存
                checkAccessibilityStatus()
                val now = System.currentTimeMillis()
                // 保持已加载行数：首屏只有 20 行时就是 1 次页查询；滚到第 N 页才补查 N 页
                applySnapshot(loadPages(now, loadedEvents.size.coerceAtLeast(PAGE_SIZE)))
                // 页头「最近更新」照常逐轮刷新，但它只带动页头一行的重组
                _lastUpdatedAt.value = now
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainViewModel", "轮询刷新数据失败", e)
            }
        }
    }

    /**
     * 分页加载更多（滚动到底部时调用）：以最后一条为断点取下一页，只读 PAGE_SIZE 行。
     */
    fun loadMore() {
        val state = _state.value
        if (state.isLoadingMore || loadedEvents.size >= periodTotalCount) return

        _state.value = state.copy(isLoadingMore = true)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val now = System.currentTimeMillis()
                val last = loadedEvents.lastOrNull()
                val next = if (last == null) {
                    loadPages(now, PAGE_SIZE).events
                } else {
                    periods.pageBefore(now, RecordPageCursor(last.timestamp, last.id), PAGE_SIZE)
                }
                // 断点续取不会与已加载的行重叠，直接追加
                if (next.isNotEmpty()) loadedEvents = loadedEvents + next
                // 总数按同档窗口重新 COUNT：期间可能有新事件落库 / 被「清空今日」删掉
                val total = periods.eventCount(now)
                periodTotalCount = total
                _state.value = _state.value.copy(
                    recentEvents = loadedEvents,
                    todayEventCount = total,
                    isLoadingMore = false,
                    hasMore = loadedEvents.size < total,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainViewModel", "加载更多事件失败", e)
                _state.value = _state.value.copy(isLoadingMore = false)
            }
        }
    }

    /**
     * 刷新无障碍服务状态。
     *
     * 判定逻辑见 [AccessibilityStatus]：系统设置项 / [android.view.accessibility.AccessibilityManager]
     * 列表 / 服务实例三者任一命中即视为已开启（HyperOS 上单个来源会误报"未开启"）。
     *
     * 走 [AccessibilityStatus.isEnabledFresh]：实时值同时回写 30s TTL 缓存，
     * 否则授权返回后紧接着的轮询会用旧 `false` 把界面刷回「未开启」。
     */
    fun refreshAccessibilityStatus() {
        val running = MonitorAccessibilityService.isRunning
        val enabled = AccessibilityStatus.isEnabledFresh(app, running)
        _state.value = _state.value.copy(
            accessibilityEnabled = enabled,
            accessibilityServiceRunning = running
        )
    }

    /**
     * 轮询路径的状态刷新：走 [AccessibilityStatus.isEnabledCached]（30s TTL），
     * 避免每 3s 一次跨进程设置读取；用户操作触发的刷新仍走
     * [refreshAccessibilityStatus]（实时值）。
     */
    private fun checkAccessibilityStatus() {
        val running = MonitorAccessibilityService.isRunning
        val enabled = AccessibilityStatus.isEnabledCached(app, running)
        _state.value = _state.value.copy(
            accessibilityEnabled = enabled,
            accessibilityServiceRunning = running
        )
    }

    /**
     * 切换「前台应用监控」暂停态（锚点 s09-monitor）。
     *
     * 三件事必须一起做，缺一件就是假反馈：
     * 1. 更新本屏状态 → 页头徽标与开关同帧换态；
     * 2. 写 [MonitorPauseGate] → 落盘 + 采集侧（[com.bsfeng.monitor.record.RecordCollector]）
     *    的写入口短路，暂停期间事件数与实时流都不再增长；
     * 3. 恢复时立刻重载，把暂停期间错过的落库结果读回来。
     */
    fun togglePause() {
        val newPaused = !_isPaused.value
        _isPaused.value = newPaused
        MonitorPauseGate.setPaused(newPaused)
        if (!newPaused) {
            loadData()
        }
    }

    /** 设置开屏跳过的监控窗口（毫秒）：落库并重载内置规则的时间闸门 */
    fun setWatchWindowMs(windowMs: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            app.container.skipRuleManager.setWatchWindowMs(windowMs)
            _watchWindowMs.value = SkipConfig.watchWindowMs
        }
    }

    fun toggleDebug() {
        val newEnabled = !_debugEnabled.value
        _debugEnabled.value = newEnabled
        DebugConfig.setEnabled(newEnabled)
    }

    fun clearToday() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val now = System.currentTimeMillis()
                // 「清空今日」的删除区间同样取本地零点：UTC 取模会把昨天的记录一起删掉（数据丢失级）。
                val todayStart = startOfDay(now)
                store.deleteByRange(todayStart, now)
                // 三档统计与事件缓存一起作废：清空今日后 24 小时桶要立刻归零
                periods.invalidate()
                loadedEvents = emptyList()
                periodTotalCount = 0
                _state.value = _state.value.copy(
                    recentEvents = emptyList(),
                    todayEventCount = 0,
                    hasMore = false,
                    isLoadingMore = false,
                    hourlyIntensity = List(24) { 0f },
                    typeCounts = emptyMap()
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainViewModel", "清除今日数据失败", e)
            }
        }
    }

    /**
     * 「重新连接」一轮结束的信号（成功 / 失败都 +1）。
     *
     * 为什么需要它：失败时不推进 [lastUpdatedAt]（那是「最近一次成功刷新」的时刻），
     * 骨架态若只按 lastUpdatedAt / isLoading 复位，**再失败就会永久卡在骨架、回不到错态**。
     */
    private val _reconnectTick = MutableStateFlow(0L)
    val reconnectTick: StateFlow<Long> = _reconnectTick.asStateFlow()

    /**
     * 五态 error 态的「重新连接」入口。
     *
     * 一轮跑完（无论是拿到数据还是又失败）都发一次 [reconnectTick]：UI 据此退出骨架态 ——
     * 失败时按 loadError 落回错态，成功时按新数据落到列表。
     */
    fun retry() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                loadDataInternal()
            } finally {
                _reconnectTick.value += 1
            }
        }
    }

    fun getDeviceId(): String = AppUtils.getDeviceId()

    /**
     * 抽屉打开时取「前后 5 分钟」的上下文事件（含当前条，按时间升序）。
     *
     * 走库而不是走当前列表：±5 分钟里的事件可能落在筛选之外、也可能还没分页加载，
     * 用内存里的那几页算出来的上下文会缺条却看不出来。
     */
    suspend fun contextAround(record: Record): List<Record> = withContext(Dispatchers.IO) {
        val half = EventNeighborhood.WINDOW_MS
        val raw = runCatching {
            store.queryByDate(record.timestamp - half, record.timestamp + half + 1)
        }.getOrDefault(emptyList())
        EventNeighborhood.around(raw, record)
    }
}
