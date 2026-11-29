package com.bsfeng.monitor.ui.live

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodDataFeed
import com.bsfeng.monitor.ui.overview.period.PeriodStats
import com.bsfeng.monitor.ui.overview.period.PeriodStatsSet

/** s02 的档位快照：当前档 + 三档统计（切档只换 [period]，不查库）。 */
data class LivePeriodState(
    val period: OverviewPeriod = OverviewPeriod.TODAY,
    val stats: PeriodStatsSet<RecordType> = PeriodStatsSet.empty(),
    /** 当前档窗口内的事件总数（页头与「全部」chip 的计数按它，不再用「今日」的数）。 */
    val eventCount: Int = 0,
) {
    /** 当前档的三条序列 + 类型构成。 */
    val current: PeriodStats<RecordType> get() = stats.of(period)
}

/**
 * s02 实时页的档位控制器：把「切档 → 统计 / 事件列表」这条链收在 ui/live 里，ViewModel 只接线。
 *
 * - 统计：三档一次取齐（[PeriodDataFeed]，SQL 聚合 + TTL 缓存 + 失败保留旧值）；
 * - 事件：按档取窗口内的记录，供分页 take。今日档每轮都重查（保持实时），
 *   7 / 30 天档缓存 [WINDOW_TTL_MS]：那两档是回顾视角，新事件晚十几秒出现远好过每 3 秒
 *   把 30 天记录整段读回来。
 */
class LivePeriodController(private val feed: PeriodDataFeed) {

    var period: OverviewPeriod = OverviewPeriod.TODAY
        private set

    private var cached: List<Record> = emptyList()
    private var cachedAt: Long = Long.MIN_VALUE
    private var cachedPeriod: OverviewPeriod? = null

    /** 刷新三档统计（TTL 内不重算）；[onError] 记日志用。 */
    fun refresh(now: Long, onError: (Exception) -> Unit = {}) {
        feed.refresh(now, onError)
    }

    /** 当前档位快照（切档后立即拿到对应档，不必等下一轮）；[eventCount] 由调用方按已取事件补。 */
    fun state(eventCount: Int = 0): LivePeriodState =
        LivePeriodState(period = period, stats = feed.typeStats(), eventCount = eventCount)

    /** 切换档位：只换档与派生快照，不查库。 */
    fun setPeriod(next: OverviewPeriod) {
        if (period == next) return
        period = next
        cachedPeriod = null
    }

    /** 当前档窗口内的记录（时间倒序）；今日档每轮重查，7 / 30 天档吃 [WINDOW_TTL_MS] 缓存。 */
    fun events(now: Long): List<Record> {
        val fresh = cachedPeriod == period && now - cachedAt in 0 until ttlOf(period)
        if (fresh) return cached
        cached = feed.eventsOf(period, now)
        cachedAt = now
        cachedPeriod = period
        return cached
    }

    /** 数据被清空 / 外部改写（如「清空今日」）：统计 TTL 与事件缓存一起作废。 */
    fun invalidate() {
        feed.invalidate()
        cachedPeriod = null
    }

    private fun ttlOf(period: OverviewPeriod): Long =
        if (period == OverviewPeriod.TODAY) 0L else WINDOW_TTL_MS

    private companion object {
        /** 非今日档的事件缓存寿命：比 3s 轮询疏，又不至于让切档后的新事件等一整个统计 TTL。 */
        const val WINDOW_TTL_MS = 15_000L
    }
}
