package com.bsfeng.monitor.ui

import com.bsfeng.monitor.ui.overview.period.PeriodAggregator
import com.bsfeng.monitor.ui.overview.period.PeriodStatsSet

/**
 * s03 广告页的三档统计：跳过次数序列（今日 24 小时 / 近 7 天 7 天 / 近 30 天 30 天）+ 方式构成。
 *
 * 为什么单独一层而不进 [com.bsfeng.monitor.ui.overview.period.PeriodDataFeed]：
 * 跳过的「规则 / 坐标 / 无障碍」只能从落库的 selector 文本反推（[classifySkipMethod]），
 * 而 selector 在 detail JSON 里、SQL 聚合拿不到；period 包因此不感知这个枚举。
 */
internal object AdPeriodStats {

    /** [records] 必须是**近 30 天窗口**的那一批（三档都从它分桶，切档不再查库）。 */
    fun of(records: List<SkipRecord>, now: Long): PeriodStatsSet<SkipMethod> =
        PeriodAggregator.statsSet(now, records.map(::pointOf))

    /** 分类为 null 的条目仍计入跳过次数，只是不进方式构成。 */
    private fun pointOf(record: SkipRecord) = PeriodAggregator.EventPoint(
        timestamp = record.timestampMs,
        category = record.method.takeIf { it != SkipMethod.ALL },
        isSkip = true,
    )
}
