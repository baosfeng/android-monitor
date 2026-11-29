package com.bsfeng.monitor.ui.overview.period

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.RecordAggregates
import com.bsfeng.monitor.record.RecordStore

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

    /** 当前档窗口内的全部事件（时间倒序）—— 事件流分页的原料，口径与 x 轴同源。 */
    fun eventsOf(period: OverviewPeriod, now: Long): List<Record> =
        store.queryByDate(windowOf(period, now).startAt(0), now).sortedByDescending { it.timestamp }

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
