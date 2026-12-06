package com.bsfeng.monitor.ui.live

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.RecordPageCursor
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodDataFeed
import com.bsfeng.monitor.ui.overview.period.PeriodEventPage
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
 * - 事件：按页取（keyset 分页），首屏快照（第一页 + 总数 + 类型构成）与统计分开缓存 ——
 *   30 天档是回顾视角，新事件晚十几秒出现远好过每 15s 把整月记录读回内存；
 *   今日档 TTL 为 0，每轮都重取第一页，保持实时。
 */
class LivePeriodController(private val feed: PeriodDataFeed) {

    var period: OverviewPeriod = OverviewPeriod.TODAY
        private set

    private var cachedPage: PeriodEventPage? = null
    private var cachedAt: Long = Long.MIN_VALUE
    private var cachedPeriod: OverviewPeriod? = null
    private var cachedPageSize: Int = 0

    /** 刷新三档统计（TTL 内不重算）；[onError] 记日志用。 */
    fun refresh(now: Long, onError: (Exception) -> Unit = {}) {
        feed.refresh(now, onError)
    }

    /** 当前档位快照（切档后立即拿到对应档，不必等下一轮）；[eventCount] 由调用方按窗口总数补。 */
    fun state(eventCount: Int = 0): LivePeriodState =
        LivePeriodState(period = period, stats = feed.typeStats(), eventCount = eventCount)

    /** 切换档位：只换档与派生快照，不查库。 */
    fun setPeriod(next: OverviewPeriod) {
        if (period == next) return
        period = next
        cachedPeriod = null
    }

    /**
     * 当前档的首屏快照（时间倒序第一页 + 窗口总数 + 类型构成）。
     *
     * 今日档每轮都重查；7 / 30 天档吃 [WINDOW_TTL_MS] 缓存。缓存键带 [pageSize]：
     * 换页大小时旧页不能复用，否则首屏行数会跟前一次请求对不上。
     */
    fun page(now: Long, pageSize: Int): PeriodEventPage {
        val fresh = cachedPeriod == period && cachedPageSize == pageSize &&
            now - cachedAt in 0 until ttlOf(period)
        cachedPage?.let { if (fresh) return it }
        return feed.pageOf(period, now, pageSize).also {
            cachedPage = it
            cachedAt = now
            cachedPeriod = period
            cachedPageSize = pageSize
        }
    }

    /** 当前档窗口内的条数（COUNT；翻页后校准「还有多少条」）。 */
    fun eventCount(now: Long): Int = feed.countOf(period, now)

    /** 续页：以 [after] 为断点往前取一页（不缓存 —— 只在用户滚到底时发生）。 */
    fun pageBefore(now: Long, after: RecordPageCursor, pageSize: Int): List<Record> =
        feed.pageBefore(period, now, after, pageSize)

    /** 数据被清空 / 外部改写（如「清空今日」）：统计 TTL 与首屏缓存一起作废。 */
    fun invalidate() {
        feed.invalidate()
        cachedPeriod = null
    }

    private fun ttlOf(period: OverviewPeriod): Long =
        if (period == OverviewPeriod.TODAY) 0L else WINDOW_TTL_MS

    private companion object {
        /** 非今日档的首屏缓存寿命：比 3s 轮询疏，又不至于让切档后的新事件等一整个统计 TTL。 */
        const val WINDOW_TTL_MS = 15_000L
    }
}
