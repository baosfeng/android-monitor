package com.bsfeng.monitor.ui.overview.period

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.RecordAggregates
import com.bsfeng.monitor.record.RecordPageCursor
import com.bsfeng.monitor.record.RecordStore

/**
 * 实时页一档的首屏快照：第一页 + 窗口总数 + 类型构成。
 *
 * 三者合成一个值，是因为它们必须同 TTL 一起缓存 / 一起失效：分别缓存会出现
 * 「列表已经换了档，页头计数还是上一档」这种自相矛盾的快照。
 */
data class PeriodEventPage(
    val firstPage: List<Record>,
    val total: Int,
    val typeCounts: Map<RecordType, Int>,
)

/**
 * 三屏统一的三档取数入口：**一次查询 / 一次聚合取齐，切档零查库**。
 *
 * 桶值走 [RecordAggregates]（SQL GROUP BY），不再把 30 天整段 Record 拉进内存：
 * 概览 5s、实时 3s 各刷一轮，整段读的每轮成本随行数线性涨，而聚合只回几十行。
 * 广告页的「跳过方式」只能从 selector 文本归类，那一档留在 ui 包（AdPeriodStats）走内存聚合 ——
 * 本类不感知跳过方式的枚举，换分法不用改聚合器。
 *
 * 刷新走 [PeriodSnapshotHolder]：TTL 内不重查，失败保留旧值。
 */
class PeriodDataFeed(
    private val store: RecordStore,
    private val aggregates: RecordAggregates,
    ttlMs: Long = DEFAULT_TTL_MS,
) {

    private val holder = PeriodSnapshotHolder(PeriodStatsSet.empty<RecordType>(), ttlMs)

    /** 三档的事件量 / 活跃分钟 / 跳过次数序列 + 类型构成（初始为空快照，0 桶已铺满）。 */
    fun typeStats(): PeriodStatsSet<RecordType> = holder.snapshot

    /** 刷新三档统计；[onError] 收异常去记日志（本包不碰 Android.Log）。 */
    fun refresh(now: Long, onError: (Exception) -> Unit = {}): PeriodStatsSet<RecordType> =
        holder.refresh(now, onError) { typeStatsOf(now) }

    /** 数据被清空 / 外部改写：作废 TTL，下一轮立刻重查。 */
    fun invalidate() = holder.invalidate()

    /**
     * 当前档的首屏快照：时间倒序第一页 + 窗口总数 + 类型构成。
     *
     * 事件流按页取而不是整段回内存：30 天档真机上能到上万行，每 15s 把整月（含 detail JSON）
     * 读回来再排序，界面实际只用得到 take(loadedCount) 的那几页。
     *
     * 计数与类型构成走 SQL 聚合（[RecordAggregates]），不再对整段 Record 做 groupingBy。
     */
    fun pageOf(period: OverviewPeriod, now: Long, pageSize: Int): PeriodEventPage {
        val window = windowOf(period, now)
        val start = window.startAt(0)
        return PeriodEventPage(
            firstPage = store.queryPageBefore(
                endInclusive = window.end,
                limit = pageSize,
                floorInclusive = start,
            ),
            total = aggregates.count(start, window.end),
            typeCounts = aggregates.typeCounts(start, window.end).associate { it.type to it.count },
        )
    }

    /** 当前档窗口内的条数（一次 COUNT，不读行）：翻页后校准「还有多少条」。 */
    fun countOf(period: OverviewPeriod, now: Long): Int {
        val window = windowOf(period, now)
        return aggregates.count(window.startAt(0), window.end)
    }

    /** 续页：从 [after] 往前取一页；窗口下界保持不变，翻页不会爬出当前档。 */
    fun pageBefore(
        period: OverviewPeriod,
        now: Long,
        after: RecordPageCursor,
        pageSize: Int,
    ): List<Record> {
        val window = windowOf(period, now)
        return store.queryPageBefore(
            endInclusive = window.end,
            limit = pageSize,
            floorInclusive = window.startAt(0),
            after = after,
        )
    }

    /** 三档齐全的类型聚合（每轮最多 3×4 次聚合查询，只在 TTL 到期时跑）。 */
    private fun typeStatsOf(now: Long): PeriodStatsSet<RecordType> = PeriodStatsSet(
        today = typeStatsOf(OverviewPeriod.TODAY, now),
        week = typeStatsOf(OverviewPeriod.WEEK, now),
        month = typeStatsOf(OverviewPeriod.MONTH, now),
    )

    /** 某档的类型聚合。 */
    private fun typeStatsOf(period: OverviewPeriod, now: Long): PeriodStats<RecordType> {
        val starts = startsOf(period, now)
        return PeriodAggregator.fromBuckets(
            period = period,
            now = now,
            events = aggregates.dailyCounts(starts, now).map { it.toFloat() },
            activeMinutes = aggregates.dailyUsageMinutes(starts, now).map { it.toFloat() },
            skips = aggregates.dailyCounts(starts, now, null, ACTION_AD_SKIPPED).map { it.toFloat() },
            composition = compositionsOf(period, now),
        )
    }

    private fun startsOf(period: OverviewPeriod, now: Long): LongArray =
        windowOf(period, now).starts.toLongArray()

    /** 类型构成：SQL 按类型 + action 分组后归并历史别名，再按条数降序取前 [COMPOSE_LIMIT] 类。 */
    private fun compositionsOf(period: OverviewPeriod, now: Long) =
        aggregates.typeCounts(windowOf(period, now).startAt(0), now)
            .sortedByDescending { it.count }
            .take(COMPOSE_LIMIT)
            .map { CategoryCount(it.type, it.count) }

    private companion object {
        /** 构成条数上限：与概览旧口径一致（旧实现 take 7）。 */
        const val COMPOSE_LIMIT = 7
        const val ACTION_AD_SKIPPED = "AD_SKIPPED"
    }
}
