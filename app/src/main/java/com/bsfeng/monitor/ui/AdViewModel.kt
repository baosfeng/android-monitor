package com.bsfeng.monitor.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bsfeng.monitor.MonitorApp
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.ui.live.DAY_MS
import com.bsfeng.monitor.ui.live.bucketizeDaily
import com.bsfeng.monitor.ui.live.startOfDay
import com.bsfeng.monitor.ui.overview.period.DEFAULT_TTL_MS
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodSnapshotHolder
import com.bsfeng.monitor.ui.overview.period.PeriodStatsSet
import com.bsfeng.monitor.ui.overview.period.windowOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * s03 错态文案（锚点 s03-error 逐字）。
 *
 * 唯一来源：ViewModel 只置 [AdViewModel.loadError] 标记，文案从这里取。
 * 异常原文（SQLite 错误码 / 表名 / 路径）只进 Log.w，不上屏。
 */
internal const val AD_LOAD_ERROR_DESC = "跳过记录暂时读不到。已跳过的广告不会重复出现。"

/** 跳过方式（s03 筛选 chip）。 */
enum class SkipMethod(val label: String) {
    ALL("全部"),
    RULE("规则"),
    COORD("坐标兜底"),
    A11Y("无障碍"),
}

/**
 * 由落库的选择器表达式反推跳过方式。
 *
 * 采集端 [com.bsfeng.monitor.skip.SkipEventRecorder] 只写入 selector 原文，
 * 没有独立的「方式」字段，这里按选择器文案归类；无法归类的一律记为规则命中。
 */
fun classifySkipMethod(selector: String): SkipMethod {
    val s = selector.lowercase()
    return when {
        s.contains("坐标") || s.contains("coord") -> SkipMethod.COORD
        s.contains("无障碍") || s.contains("a11y") || s.contains("事件流") -> SkipMethod.A11Y
        else -> SkipMethod.RULE
    }
}

/**
 * 近 30 天那批记录 → 当前档的列表（时间倒序）。
 *
 * 查询只有一次（最长窗口），档位切换靠这层内存过滤，不再查库：
 * 「今日 / 近 7 天」都是「近 30 天」的子集，多查一次只会多付一次取数 + 反序列化。
 * 纯函数、无 Android 依赖，由 [HomeWindowRefreshTest] 一类用例钉住跨零点窗口。
 */
internal fun adRecordsIn(
    monthRecords: List<SkipRecord>,
    period: OverviewPeriod,
    now: Long,
): List<SkipRecord> {
    val start = windowOf(period, now).startAt(0)
    return monthRecords
        .filter { it.timestampMs >= start }
        .sortedByDescending { it.timestampMs }
}

/**
 * 跳过广告记录。
 */
data class SkipRecord(
    val appName: String,
    val packageName: String,
    val timestampMs: Long,
    val selector: String,
    val summary: String,
    /** 点击后确认结果：true 已确认广告消失 / false 未确认 / null 未复核（旧版本记录） */
    val confirmed: Boolean? = null,
    /** 采集端可选字段：单次响应耗时（ms）。未写入时为 null。 */
    val costMs: Long? = null,
    /** 采集端可选字段：本次跳过省下的时长（ms）。未写入时为 null。 */
    val savedMs: Long? = null,
) {
    val displayName: String
        get() = if (appName.isNotBlank()) appName else packageName.ifBlank { UNKNOWN_APP }

    /**
     * 跳过方式：构造时惰性求值一次。
     *
     * 原先写成 get() 每次都调 classifySkipMethod(selector)，而该函数内部会对 selector 做
     * lowercase + 多次 contains —— 每个列表行每次重组都会重算一遍，滚动帧的 ANIMATION
     * 阶段成本里含这部分字符串分配。记录不可变，缓存即可。
     */
    val method: SkipMethod by lazy(LazyThreadSafetyMode.NONE) { classifySkipMethod(selector) }

    private companion object {
        const val UNKNOWN_APP = "未知应用"
    }
}

/**
 * 广告跳过时间线 ViewModel。
 *
 * 从 RecordStore 查询近 7 天的 AD_SKIPPED 事件，并派生趋势 / 方式分布 / 五态。
 */
class AdViewModel : ViewModel() {

    private val store = MonitorApp.instance.container.recordStore

    private val _skipRecords = MutableStateFlow<List<SkipRecord>>(emptyList())
    val skipRecords: StateFlow<List<SkipRecord>> = _skipRecords.asStateFlow()

    private val _totalCount = MutableStateFlow(0)
    val totalCount: StateFlow<Int> = _totalCount.asStateFlow()

    /** 其中"点击后确认广告消失"的条数（成功率才可信） */
    private val _confirmedCount = MutableStateFlow(0)
    val confirmedCount: StateFlow<Int> = _confirmedCount.asStateFlow()

    private val _todayCount = MutableStateFlow(0)
    val todayCount: StateFlow<Int> = _todayCount.asStateFlow()

    private val _lastSkipAt = MutableStateFlow(0L)
    val lastSkipAt: StateFlow<Long> = _lastSkipAt.asStateFlow()

    private val _dailyCounts7 = MutableStateFlow(List(7) { 0f })
    val dailyCounts7: StateFlow<List<Float>> = _dailyCounts7.asStateFlow()

    /**
     * 当前档位（今日 / 近 7 天 / 近 30 天）。
     *
     * 查询窗口同步跟着它走：切到「近 30 天」时 [records] 才需要 30 天的量；
     * 若固定只查 7 天，30 天档的柱子会有一半永远是 0 —— 那种「没有数据」是假的。
     */
    // 默认「今日」：原型 s03-r1 checked，页头副标题也写「今日 N 次」（与档位同源，不再出现跨档口径）
    private val _period = MutableStateFlow(OverviewPeriod.TODAY)
    val period: StateFlow<OverviewPeriod> = _period.asStateFlow()

    /** 三档的跳过次数序列 + 方式构成（一次取齐，切档零查库；失败保留旧值）。 */
    private val _periodStats = MutableStateFlow(PeriodStatsSet.empty<SkipMethod>())
    val periodStats: StateFlow<PeriodStatsSet<SkipMethod>> = _periodStats.asStateFlow()

    /** 三档缓冲的持有者：TTL 内不重算，失败保留旧值（旧三档不清空）。 */
    private val periodHolder = PeriodSnapshotHolder(PeriodStatsSet.empty<SkipMethod>(), STATS_TTL_MS)

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /**
     * 读表失败标记（只判态，不承载文案）。
     *
     * 统一口径（全仓约定）：**异常原文只进日志、不上屏**。e.message 是 SQLite 错误码 /
     * 表名 / 路径这类实现细节，上屏既泄漏内部结构、又和页面写死的错态文案对不上 ——
     * 此前这里存了 e.message，屏幕层却只用它 `!= null` 判态，那段原文白算。
     * 上屏文案的唯一来源是常量 [AD_LOAD_ERROR_DESC]。
     */
    private val _loadError = MutableStateFlow(false)
    val loadError: StateFlow<Boolean> = _loadError.asStateFlow()

    /**
     * 「近 7 天」窗口起点（当地 00:00 再往前 6 天）= 近 7 天趋势卡横轴 / 范围标题的唯一来源。
     *
     * 它**不随档位变**：趋势卡始终是 7 天（三档改看 [periodStats] 的序列），只在跨零点时变一次，
     * 页面以它做 key 重算横轴既不会冻在进屏那一刻，也不会每 3s 发射导致整屏重组。
     */
    private val _windowStart = MutableStateFlow(adWindowStart(System.currentTimeMillis()))
    val windowStart: StateFlow<Long> = _windowStart.asStateFlow()

    init {
        viewModelScope.launch {
            // 轮询只在 UI 订阅期间运行：切走 Tab 或退到后台时订阅数归零，循环挂起。
            // 与 MainViewModel / OverviewViewModel 同一口径 —— 广告页此前是唯一「切走也每 3s 查 7 天」
            // 的屏，而它的窗口是全站最长的。
            _skipRecords.subscriptionCount.collectLatest { subscribers ->
                if (subscribers <= 0) return@collectLatest
                // 先出数据再进入周期休眠：否则切回本 Tab 要先空等一个 REFRESH_MS
                while (true) {
                    loadData()
                    delay(REFRESH_MS)
                }
            }
        }
    }

    fun loadData() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val now = System.currentTimeMillis()
                val todayStart = startOfDay(now)
                val period = _period.value
                val rangeStart = rangeStartOf(period, now)
                // 只查一次最长窗口（近 30 天）：三档窗口都包含在它里面，当前档的列表在内存里按
                // rangeStart 过滤得到。原先查两次（当前档一次 + 三档统计再一次近 30 天），
                // 而 30 天窗口是真机上最贵的那一次（行数最多、每行还要反序列化 detail）。
                val skipEvents = store.queryByTypeAndAction(
                    RecordType.SCREEN, ACTION_AD_SKIPPED,
                    rangeStartOf(OverviewPeriod.MONTH, now), now,
                )
                val allRecords = skipEvents.map(::toSkipRecord)
                val records = adRecordsIn(allRecords, period, now)

                // 逐个判等后再赋值：records 每轮都是新 List，直接赋值会让 StateFlow 每 3s 必发射，
                // AdScreen 里 4 个 remember(records) 派生缓存随之全部失效、整屏重组。
                val todayCount = records.count { it.timestampMs >= todayStart }
                val confirmedCount = records.count { it.confirmed == true }
                val lastSkipAt = records.firstOrNull()?.timestampMs ?: 0L
                // 近 7 天趋势固定按 7 天窗口切桶（records 可能只含更长的窗口，越界的桶自动丢弃）
                val dailyCounts = dailyBuckets(records, adWindowStart(now))
                if (_skipRecords.value != records) _skipRecords.value = records
                if (_totalCount.value != records.size) _totalCount.value = records.size
                if (_confirmedCount.value != confirmedCount) _confirmedCount.value = confirmedCount
                if (_todayCount.value != todayCount) _todayCount.value = todayCount
                if (_lastSkipAt.value != lastSkipAt) _lastSkipAt.value = lastSkipAt
                if (_dailyCounts7.value != dailyCounts) _dailyCounts7.value = dailyCounts
                val weekStart = adWindowStart(now)
                if (_windowStart.value != weekStart) _windowStart.value = weekStart
                // 列表先落地再算三档图：三档只影响下半屏的图卡，不该把首屏骨架拖到它算完。
                // 顺序反了的一个后果是——列表早已可读，用户却对着 LOADING 骨架等这一屏。
                if (_isLoading.value) _isLoading.value = false
                if (_loadError.value) _loadError.value = false
                refreshPeriodStats(now, allRecords)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 异常原文只进日志：e.message 是内部实现细节（SQLite 错误码 / 表名 / 路径），
                // 直接上屏既泄漏实现细节、又和页面写死（锚点 s03-error 逐字）的错态文案对不上。
                Log.w("AdViewModel", "加载跳过广告记录失败", e)
                _isLoading.value = false
                _loadError.value = true
            }
        }
    }

    /**
     * 三档统计的刷新（今日 24 小时 / 近 7 天 7 天 / 近 30 天 30 天）。
     *
     * 原料是近 30 天窗口的**同一批**跳过记录，且本轮已经查过一次（[loadData] 里那次），
     * 所以这里只是换一组内存分桶 —— 切档不会再产生查询。
     * TTL 与「失败保留旧值」都在 [periodHolder] 里：三档要遍历 30 天记录，不该跟着 3s 轮询重算。
     */
    private fun refreshPeriodStats(now: Long, monthRecords: List<SkipRecord>) {
        val next = periodHolder.refresh(
            now = now,
            onError = { e -> Log.w(TAG, "三档跳过统计失败，保留上一轮结果", e) },
        ) { AdPeriodStats.of(monthRecords, now) }
        if (_periodStats.value != next) _periodStats.value = next
    }

    /**
     * 切换档位：只换窗口与派生的三档统计，**不查库**。
     *
     * 三档快照是近 30 天的超集，短档直接读它；查询窗口同时跟随档位（见 [_period] 注释），
     * 下一轮轮询自然把更长的窗口补齐，切档那一刻不用阻塞等一次查库。
     */
    fun setPeriod(period: OverviewPeriod) {
        if (_period.value == period) return
        _period.value = period
        _periodStats.value = periodHolder.snapshot
    }

    /** 当前档的查询窗口起点（三档共用同一套窗口口径，见 [windowOf]）。 */
    internal fun rangeStartOf(period: OverviewPeriod, now: Long): Long = windowOf(period, now).startAt(0)

    private fun dailyBuckets(records: List<SkipRecord>, weekStart: Long): List<Float> =
        bucketizeDaily(records.map { it.timestampMs }, weekStart, AD_WINDOW_DAYS)

    private companion object {
        const val REFRESH_MS = 3_000L
        const val ACTION_AD_SKIPPED = "AD_SKIPPED"
        const val TAG = "AdViewModel"
        /** 三档统计的刷新间隔：比 3s 轮询疏得多（三档要遍历 30 天记录）。 */
        const val STATS_TTL_MS = DEFAULT_TTL_MS
    }
}

/** 近 7 天趋势的窗口天数（横轴 7 个柱）。 */
internal const val AD_WINDOW_DAYS = 7

/**
 * 落库记录 → s03 的行模型（detail JSON 里的可选字段缺失即为 null）。
 *
 * 抽成一个函数是因为两条读路径（当前档窗口 / 近 30 天的三档原料）都要同一套映射，
 * 两处各写一遍迟早会漏一个字段。
 */
internal fun toSkipRecord(record: com.bsfeng.monitor.domain.model.Record): SkipRecord = SkipRecord(
    appName = record.detail?.get("app_name") ?: "",
    packageName = record.detail?.get("package_name") ?: "",
    timestampMs = record.timestamp,
    selector = record.detail?.get("selector") ?: "",
    summary = record.label,
    confirmed = record.detail?.get("confirmed")?.toBoolean(),
    costMs = record.detail?.get("cost_ms")?.toLongOrNull(),
    savedMs = record.detail?.get("saved_ms")?.toLongOrNull(),
)

/**
 * 近 7 天窗口起点：当地 00:00 再往前 [AD_WINDOW_DAYS] - 1 天。
 *
 * 查询窗口、横轴日标签与「–」范围标题三处必须同源，否则跨零点后三处会各停各的
 * （历史缺陷：横轴用无 key 的 remember 冻在进屏那一刻，跨零点后与 VM 的查询窗口错位）。
 * 纯函数、无 Android 依赖：由 [com.bsfeng.monitor.ui.HomeWindowRefreshTest] 钉住跨零点行为。
 */
internal fun adWindowStart(now: Long): Long = startOfDay(now) - (AD_WINDOW_DAYS - 1) * DAY_MS