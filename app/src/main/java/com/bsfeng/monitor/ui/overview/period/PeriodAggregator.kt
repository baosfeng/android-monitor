package com.bsfeng.monitor.ui.overview.period

import java.time.ZoneId

/**
 * 三屏共用的档位聚合：一条事件点 → 三条分桶序列 + 一项构成。
 *
 * 纯函数（无 IO、无 Android、无 Compose）：查询在 [OverviewPeriodLoader]、适配在各自的 ViewModel，
 * 这里只做桶归属与求和，JVM 单测可直接喂点。
 */
object PeriodAggregator {

    /** 单次聚合的输入：只用得到「时刻 + 分类 + 时长 + 两个标记」，不搬整条 Record。 */
    data class EventPoint<C>(
        val timestamp: Long,
        val category: C?,
        val durationMs: Long = 0L,
        val isSkip: Boolean = false,
        val isUsage: Boolean = false,
    )

    /**
     * 一档的统计。
     *
     * @param points 窗口内的事件点（越界的点按 [PeriodWindow.indexOf] 丢弃）
     * @param category 分类器；返回 null 表示该条不计入构成（如无法归类的跳过记录），但仍计入总量
     */
    fun <C> stats(
        period: OverviewPeriod,
        now: Long,
        points: List<EventPoint<C>>,
        zone: ZoneId = ZoneId.systemDefault(),
        category: (EventPoint<C>) -> C? = { it.category },
    ): PeriodStats<C> {
        val window = windowOf(period, now, zone)
        val events = FloatArray(window.size)
        val minutes = LongArray(window.size)
        val skips = IntArray(window.size)
        val counts = LinkedHashMap<C, Int>()
        val firstSeen = HashMap<C, Long>()

        points.forEach { point ->
            val index = window.indexOf(point.timestamp)
            if (index < 0) return@forEach
            events[index] += 1f
            if (point.isUsage) minutes[index] += point.durationMs / MINUTE_MS
            if (point.isSkip) skips[index] += 1
            val key = category(point) ?: return@forEach
            counts[key] = (counts[key] ?: 0) + 1
            val seen = firstSeen[key]
            if (seen == null || point.timestamp < seen) firstSeen[key] = point.timestamp
        }

        return PeriodStats(
            period = period,
            events = series(window, PeriodMetric.EVENTS, events.toList()),
            activeMinutes = series(window, PeriodMetric.ACTIVE_MINUTES, minutes.map { it.toFloat() }),
            skips = series(window, PeriodMetric.SKIPS, skips.map { it.toFloat() }),
            // 条数降序，并列按首次出现（时间）序：与旧口径一致，两次刷新之间不换行
            composition = counts.entries
                .sortedWith(
                    compareByDescending<Map.Entry<C, Int>> { it.value }
                        .thenBy { firstSeen[it.key] ?: Long.MAX_VALUE },
                )
                .map { CategoryCount(it.key, it.value) },
        )
    }

    /** 三档一次算齐：最长窗口（近 30 天）的查询覆盖另外两档，切档零查库。 */
    fun <C> statsSet(
        now: Long,
        points: List<EventPoint<C>>,
        zone: ZoneId = ZoneId.systemDefault(),
        category: (EventPoint<C>) -> C? = { it.category },
    ): PeriodStatsSet<C> = PeriodStatsSet(
        today = stats(OverviewPeriod.TODAY, now, points, zone, category),
        week = stats(OverviewPeriod.WEEK, now, points, zone, category),
        month = stats(OverviewPeriod.MONTH, now, points, zone, category),
    )

    /**
     * 已有桶值的组装：概览的桶走 SQL 聚合（[com.bsfeng.monitor.record.RecordAggregates]），
     * 数据来源不同但**值对象与空桶口径必须同一份** —— 三屏的图才能共用基元与交互。
     *
     * 入参长度不足 [PeriodWindow.size] 时补 0，多出的截断（不信任调用方长度）。
     */
    fun <C> fromBuckets(
        period: OverviewPeriod,
        now: Long,
        events: List<Float>,
        activeMinutes: List<Float>,
        skips: List<Float>,
        composition: List<CategoryCount<C>>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): PeriodStats<C> {
        val window = windowOf(period, now, zone)
        return PeriodStats(
            period = period,
            events = series(window, PeriodMetric.EVENTS, events),
            activeMinutes = series(window, PeriodMetric.ACTIVE_MINUTES, activeMinutes),
            skips = series(window, PeriodMetric.SKIPS, skips),
            composition = composition,
        )
    }

    private fun series(window: PeriodWindow, metric: PeriodMetric, values: List<Float>): PeriodSeries =
        PeriodSeries(
            metric = metric,
            granularity = window.granularity,
            buckets = window.starts.indices.map { index ->
                PeriodBucket(
                    index = index,
                    start = window.startAt(index),
                    label = window.labelAt(index),
                    value = values.getOrElse(index) { 0f },
                )
            },
        )

    private const val MINUTE_MS = 60_000L
}

/**
 * 三档快照的持有者：**成功才覆盖**，失败原样返回旧值。
 *
 * 一次读库抖动不该把已经画出来的柱状图 / 构成环变成空白（与记账 TrendCache.keep 同一口径）。
 */
class PeriodSnapshotHolder<C>(
    initial: PeriodStatsSet<C>,
    /** 两次查库的最小间隔：三屏都是 3~5s 轮询，而这一档聚合要读近 30 天，不该跟着每轮重查。 */
    private val ttlMs: Long = DEFAULT_TTL_MS,
) {

    var snapshot: PeriodStatsSet<C> = initial
        private set

    /** 上次成功取数的时刻；null = 还没成功过（失败后也回到 null，下一轮立即重试）。 */
    private var loadedAt: Long? = null

    /**
     * 一次刷新：TTL 内直接给旧值；过期的成功取数才覆盖；取数失败保留旧值。
     *
     * 失败不把旧柱状图 / 构成清空 —— 与记账 TrendCache.keep 同一口径；异常交给调用方的
     * [onError] 记日志（period 包不碰 Android.Log），CancellationException 原样抛出、不吞。
     */
    fun refresh(
        now: Long,
        onError: (Exception) -> Unit = {},
        load: () -> PeriodStatsSet<C>,
    ): PeriodStatsSet<C> {
        val at = loadedAt
        if (at != null && now - at in 0 until ttlMs) return snapshot
        return try {
            onSuccess(load())
            loadedAt = now
            snapshot
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            loadedAt = null
            snapshot
        }
    }

    /** 数据被清空 / 外部改写：作废 TTL，下一轮立刻重查（如实时页「清空今日」）。 */
    fun invalidate() {
        loadedAt = null
    }

    /** 本轮读到数据；返回是否发生变化（供 StateFlow 判等，避免每轮无谓发射）。 */
    fun onSuccess(next: PeriodStatsSet<C>): Boolean {
        if (next == snapshot) return false
        snapshot = next
        return true
    }
}

/** 默认刷新间隔：轮询（3~5s）比它密，聚合结果最多晚一分钟跟上，换来每轮少一次近 30 天全量读。 */
const val DEFAULT_TTL_MS: Long = 60_000L
