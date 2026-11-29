package com.bsfeng.monitor.ui.overview

// 来源：s01 分类下钻（点环分片 / 图例 → 主图切成该类型逐桶趋势）；
// 职责：按「当前档位 + 选中类型」取一条事件量序列（今日逐小时、7/30 天逐日），与主图同一套桶边界。

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.bsfeng.monitor.MonitorApp
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.RecordAggregates
import com.bsfeng.monitor.ui.overview.period.BucketGranularity
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodAggregator
import com.bsfeng.monitor.ui.overview.period.PeriodSeries
import com.bsfeng.monitor.ui.overview.period.windowOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 某档 + 某类型的逐桶事件量。
 *
 * 为什么单独查一次而不是从既有序列换算：既有三条序列是**全类型**汇总，拆不出单类型；
 * 按类型过滤用 SQL 的 `type IN (...)` 一次就够（[RecordAggregates.dailyCounts] 支持 type）。
 * 今日档是小时桶，SQL 侧没有「按小时 + 按类型」口径，改走当天记录的内存分桶（窗口一天，量有界）。
 *
 * 失败返回 null：界面保留「正在读取」一行，不把一次读库抖动画成 0 折线。
 */
@Composable
internal fun rememberPeriodDrillSeries(
    period: OverviewPeriod,
    category: RecordType?,
    now: Long,
): PeriodSeries? {
    val context = LocalContext.current
    val state by produceState<PeriodSeries?>(null, period, category, now) {
        val picked = category
        if (picked == null) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            try {
                drillSeriesOf(context, period, picked, now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }
    return state
}

private fun drillSeriesOf(
    context: Context,
    period: OverviewPeriod,
    category: RecordType,
    now: Long,
): PeriodSeries? {
    val container = runCatching { MonitorApp.instance.container }.getOrNull() ?: return null
    val window = windowOf(period, now)
    val values: List<Float> = when (window.granularity) {
        BucketGranularity.DAY -> {
            val aggregates = RecordAggregates(container.databaseHelper)
            aggregates.dailyCounts(window.starts.toLongArray(), now, category).map { it.toFloat() }
        }
        BucketGranularity.HOUR -> {
            // 今日档：窗口只有一天，取当天记录后按小时内存分桶（与 SQL 的桶边界同源）
            val records = container.recordStore.queryByDate(window.startAt(0), now)
                .filter { it.type == category }
            val counts = IntArray(window.size)
            records.forEach { record ->
                val index = window.indexOf(record.timestamp)
                if (index in counts.indices) counts[index] += 1
            }
            counts.map { it.toFloat() }
        }
    }
    return PeriodAggregator.fromBuckets<RecordType>(
        period = period,
        now = now,
        events = values,
        activeMinutes = emptyList(),
        skips = emptyList(),
        composition = emptyList(),
    ).events
}