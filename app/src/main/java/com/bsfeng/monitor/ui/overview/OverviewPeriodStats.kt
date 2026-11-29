package com.bsfeng.monitor.ui.overview

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.RecordAggregates
import com.bsfeng.monitor.record.RecordTypeCount
import com.bsfeng.monitor.ui.overview.period.CategoryCount
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodAggregator
import com.bsfeng.monitor.ui.overview.period.PeriodStatsSet

/**
 * s01 概览的三档数据（今日 24 小时桶 / 近 7 天 7 天桶 / 近 30 天 30 天桶）。
 *
 * 为什么单独一层：概览每 5 秒刷一轮，3 档共 9 条序列。今日的分桶复用本轮已经取回的
 * 今日记录（行程 / 热力 / 最近事件本来就要它），周 / 月的桶走 SQL 聚合 ——
 * 图上看到的柱与下面 KPI 的数字因此必然同源，也不会为了画图多查一遍库。
 */
internal object OverviewPeriodStats {

    /** 某一档已经算好的桶值与构成（来源不限：内存分桶或 SQL 聚合）。 */
    data class Buckets(
        val events: IntArray,
        val minutes: LongArray,
        val skips: IntArray,
        val composition: List<CategoryCount<RecordType>>,
    )

    /**
     * 生产入口：今日用本轮已取的记录，周 / 月用 SQL 聚合。
     *
     * [weekStarts] / [monthStarts] 由调用方传（dayStarts(N, now)）：KPI 与图必须共用同一组
     * 桶边界，跨零点时才不会「数字是新的、柱子还是旧的」。
     */
    fun buildFromAggregates(
        now: Long,
        todayRecords: List<Record>,
        aggregates: RecordAggregates,
        weekStarts: LongArray,
        monthStarts: LongArray,
    ): PeriodStatsSet<RecordType> = build(
        now = now,
        todayRecords = todayRecords,
        week = bucketize(aggregates, weekStarts, now),
        month = bucketize(aggregates, monthStarts, now),
    )

    /** 从已算好的桶值组装（单测与「复用既有聚合结果」的调用方用）。 */
    fun build(
        now: Long,
        todayRecords: List<Record>,
        week: Buckets,
        month: Buckets,
    ): PeriodStatsSet<RecordType> = PeriodStatsSet(
        today = PeriodAggregator.stats(OverviewPeriod.TODAY, now, todayRecords.map(::pointOf)),
        week = statsOf(OverviewPeriod.WEEK, now, week),
        month = statsOf(OverviewPeriod.MONTH, now, month),
    )

    /** 类型构成：条数降序、并列按 SQL 的首次出现序（稳定）；上限与概览旧口径一致取 7 类。 */
    fun compositionOf(counts: List<RecordTypeCount>): List<CategoryCount<RecordType>> =
        counts.sortedByDescending { it.count }
            .take(COMPOSE_LIMIT)
            .map { CategoryCount(it.type, it.count) }

    /** 一组日桶边界 → 三条序列 + 构成（周 / 月共用一支，避免两处各写一遍漏一个指标）。 */
    private fun bucketize(aggregates: RecordAggregates, starts: LongArray, now: Long): Buckets = Buckets(
        events = aggregates.dailyCounts(starts, now),
        minutes = aggregates.dailyUsageMinutes(starts, now),
        skips = aggregates.dailyCounts(starts, now, null, ACTION_AD_SKIPPED),
        composition = compositionOf(aggregates.typeCounts(starts.first(), now)),
    )

    private fun statsOf(period: OverviewPeriod, now: Long, buckets: Buckets) =
        PeriodAggregator.fromBuckets(
            period = period,
            now = now,
            events = buckets.events.map { it.toFloat() },
            activeMinutes = buckets.minutes.map { it.toFloat() },
            skips = buckets.skips.map { it.toFloat() },
            composition = buckets.composition,
        )

    private fun pointOf(record: Record) = PeriodAggregator.EventPoint(
        timestamp = record.timestamp,
        category = record.type,
        durationMs = record.duration ?: 0L,
        isSkip = record.action == ACTION_AD_SKIPPED,
        isUsage = record.type == RecordType.APP_USAGE,
    )

    private const val ACTION_AD_SKIPPED = "AD_SKIPPED"
    private const val COMPOSE_LIMIT = 7
}
