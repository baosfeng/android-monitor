package com.bsfeng.monitor.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bsfeng.monitor.MonitorApp
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.AppUsageStat
import com.bsfeng.monitor.record.RecordAggregates
import com.bsfeng.monitor.service.MonitorAccessibilityService
import com.bsfeng.monitor.skip.SkipConfig
import com.bsfeng.monitor.util.AccessibilityStatus
import com.bsfeng.monitor.util.AppUtils
import com.bsfeng.monitor.ui.live.LivePeriodController
import com.bsfeng.monitor.ui.live.LivePeriodState
import com.bsfeng.monitor.ui.live.hourlyIntensityOf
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

    /** 切换档位：重算事件列表的分页起点，并把已加载数收敛回第一页（切档不查库）。 */
    fun setPeriod(period: OverviewPeriod) {
        if (periods.period == period) return
        periods.setPeriod(period)
        val now = System.currentTimeMillis()
        cachedTodayRecords = periods.events(now)
        loadedCount = PAGE_SIZE.coerceAtMost(cachedTodayRecords.size)
        syncPeriodState(cachedTodayRecords.size)
        _state.value = _state.value.copy(
            recentEvents = cachedTodayRecords.take(loadedCount),
            hasMore = loadedCount < cachedTodayRecords.size,
            isLoadingMore = false,
            // 事件数 / 类型计数 / 热力条都要跟着档位走，否则页头写「今日」而列表是 30 天
            todayEventCount = cachedTodayRecords.size,
            typeCounts = cachedTodayRecords.groupingBy { it.type }.eachCount(),
            hourlyIntensity = hourlyIntensityOf(cachedTodayRecords),
        )
    }

    /**
     * 当前档窗口内的记录（时间倒序）。
     *
     * 今日档仍是「今日一天」，与清空今日 / 今日计数同源；7 / 30 天档取整段窗口，
     * 分页口径不变（都是对这批记录 take）。
     */
    private fun recordsOf(now: Long): List<Record> {
        periods.refresh(now) { e -> Log.w("MainViewModel", "三档统计刷新失败，保留上一轮结果", e) }
        return periods.events(now)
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

    /** 今天所有记录的缓存（按时间倒序，最新的在前） */
    private var cachedTodayRecords: List<Record> = emptyList()
    /** 当前已加载的记录数 */
    private var loadedCount = 0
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
            val records = withContext(Dispatchers.IO) { recordsOf(now) }

            cachedTodayRecords = records
            loadedCount = PAGE_SIZE.coerceAtMost(records.size)

            // 先更新列表（尽快显示）：数据没变就不发（刷新时页面照常，列表不必重组）
            val old = _state.value
            val next = old.copy(
                recentEvents = records.take(loadedCount),
                todayEventCount = records.size,
                isLoadingMore = false,
                hasMore = loadedCount < records.size,
                hourlyIntensity = hourlyIntensityOf(records),
                typeCounts = records.groupingBy { it.type }.eachCount(),
                isLoading = false,
                loadError = null
            )
            if (next != old) _state.value = next
            // 档位快照（三档统计 + 当前档事件数）：内容没变就不发
            syncPeriodState(records.size)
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
     * 轮询刷新：重新加载今天数据，但保持当前已加载的页数不变。
     * 新事件会自动出现在列表顶部（因为按时间倒序）。
     */
    private fun refreshData() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // 跨进程读设置 / 无障碍服务列表：留在 IO，且吃 30s TTL 缓存
                checkAccessibilityStatus()
                val now = System.currentTimeMillis()
                // 同 loadDataInternal：窗口起点由档位决定（本地零点口径）
                val records = recordsOf(now)

                cachedTodayRecords = records

                // 如果总记录数比已加载的少（删除事件后），修正 loadedCount
                if (loadedCount > records.size) {
                    loadedCount = records.size
                }

                // 数据没变就不发：StateFlow 每 3s 发一次会让整页重组 + LazyColumn DSL 重建
                val old = _state.value
                val next = old.copy(
                    recentEvents = records.take(loadedCount),
                    todayEventCount = records.size,
                    hasMore = loadedCount < records.size,
                    hourlyIntensity = hourlyIntensityOf(records),
                    typeCounts = records.groupingBy { it.type }.eachCount(),
                    loadError = null
                )
                if (next != old) _state.value = next
                syncPeriodState(records.size)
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
     * 分页加载更多（滚动到底部时调用）。
     */
    fun loadMore() {
        val state = _state.value
        if (state.isLoadingMore || loadedCount >= cachedTodayRecords.size) return

        _state.value = state.copy(isLoadingMore = true)

        // 模拟短暂延迟，让加载指示器可见
        viewModelScope.launch(Dispatchers.IO) {
            loadedCount = (loadedCount + PAGE_SIZE).coerceAtMost(cachedTodayRecords.size)
            _state.value = _state.value.copy(
                recentEvents = cachedTodayRecords.take(loadedCount),
                isLoadingMore = false,
                hasMore = loadedCount < cachedTodayRecords.size
            )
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
                cachedTodayRecords = emptyList()
                loadedCount = 0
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
}
