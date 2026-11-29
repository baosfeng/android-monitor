package com.bsfeng.monitor.ui.overview.period

import java.time.ZoneId

/** 三指标：事件量 / 活跃分钟 / 跳过次数（图与洞察行都按它们取数）。 */
enum class PeriodMetric(val label: String) {
    EVENTS("事件量"),
    ACTIVE_MINUTES("活跃分钟"),
    SKIPS("跳过次数"),
}

/** 分桶序列里的一格。 */
data class PeriodBucket(val index: Int, val start: Long, val label: String, val value: Float)

/**
 * 一条分桶序列（某档某指标）。
 *
 * 合计 / 峰值都从这里派生、不另算一遍：图上的柱之和与「合计」必须天然一致。
 */
data class PeriodSeries(
    val metric: PeriodMetric,
    val granularity: BucketGranularity,
    val buckets: List<PeriodBucket>,
) {
    /** 桶值合计（分钟口径同理，与柱高同源）。 */
    val total: Double get() = buckets.fold(0.0) { acc, bucket -> acc + bucket.value.toDouble() }

    /** 峰值桶；全 0 / 空序列返回 null（没有数据的档不编一个峰值出来）。 */
    val peak: PeriodBucket? get() = buckets.filter { it.value > 0f }.maxByOrNull { it.value }

    /** 有数据的桶数（日桶口径下即覆盖天数）。 */
    val coveredBuckets: Int get() = buckets.count { it.value > 0f }

    /** 覆盖天数：日桶口径 = [coveredBuckets]；小时桶（今日）口径下整天算 1 天。 */
    val coveredDays: Int
        get() = when {
            buckets.isEmpty() -> 0
            granularity == BucketGranularity.DAY -> coveredBuckets
            else -> if (total > 0.0) 1 else 0
        }

    /** 图表要的 y 序列（等长、空桶已补 0）。 */
    fun values(): List<Float> = buckets.map { it.value }
}

/** 类型 / 方式构成的一行（count 降序，并列按首次出现序，避免两次刷新之间换行）。 */
data class CategoryCount<C>(val category: C, val count: Int)

/** 一档的聚合结果：三条序列 + 一项构成。 */
data class PeriodStats<C>(
    val period: OverviewPeriod,
    val events: PeriodSeries,
    val activeMinutes: PeriodSeries,
    val skips: PeriodSeries,
    val composition: List<CategoryCount<C>>,
)

/** 三档齐全的快照：切档只取字段，不再查库。 */
data class PeriodStatsSet<C>(
    val today: PeriodStats<C>,
    val week: PeriodStats<C>,
    val month: PeriodStats<C>,
) {
    fun of(period: OverviewPeriod): PeriodStats<C> = when (period) {
        OverviewPeriod.TODAY -> today
        OverviewPeriod.WEEK -> week
        OverviewPeriod.MONTH -> month
    }

    companion object {
        /** 空快照（加载前 / 无数据时的初值）：三条序列按档补齐 0 桶，x 轴不塌陷。 */
        fun <C> empty(
            now: Long = System.currentTimeMillis(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): PeriodStatsSet<C> = PeriodStatsSet(
            today = emptyStats(OverviewPeriod.TODAY, now, zone),
            week = emptyStats(OverviewPeriod.WEEK, now, zone),
            month = emptyStats(OverviewPeriod.MONTH, now, zone),
        )

        private fun <C> emptyStats(period: OverviewPeriod, now: Long, zone: ZoneId): PeriodStats<C> {
            val window = windowOf(period, now, zone)
            return PeriodStats(
                period = period,
                events = emptySeries(window, PeriodMetric.EVENTS),
                activeMinutes = emptySeries(window, PeriodMetric.ACTIVE_MINUTES),
                skips = emptySeries(window, PeriodMetric.SKIPS),
                composition = emptyList(),
            )
        }
    }
}

/** 按窗口补齐 0 桶的序列（空数据也给出完整 x 轴）。 */
fun emptySeries(window: PeriodWindow, metric: PeriodMetric): PeriodSeries = PeriodSeries(
    metric = metric,
    granularity = window.granularity,
    buckets = window.starts.indices.map { index ->
        PeriodBucket(index = index, start = window.startAt(index), label = window.labelAt(index), value = 0f)
    },
)

/**
 * 抽稀：把序列按 [size] 个桶连续合并（末段不足也单独成段），原始 [PeriodSeries.buckets] 不丢。
 *
 * 近 30 天档的柱太密时用它（5 天一段 = 6 段），标签给「MM-dd~MM-dd」区间而不是日号；
 * 粒度仍标 DAY，意义的解释权在调用方（本函数只做等长合并，不重算覆盖天数）。
 */
fun coarsen(series: PeriodSeries, size: Int): PeriodSeries {
    if (size <= 1 || series.buckets.size <= size) return series
    return series.copy(
        buckets = series.buckets.chunked(size).mapIndexed { index, chunk ->
            PeriodBucket(
                index = index,
                start = chunk.first().start,
                label = chunk.first().label + "~" + chunk.last().label,
                value = chunk.fold(0f) { acc, bucket -> acc + bucket.value },
            )
        },
    )
}
