package com.bsfeng.monitor.ui.overview

import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodAggregator
import com.bsfeng.monitor.ui.overview.period.PeriodSnapshotHolder
import com.bsfeng.monitor.ui.overview.period.PeriodStatsSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 三档快照的刷新口径：TTL 内不重查、成功才覆盖、失败保留旧值。
 *
 * 这三条是「切档零查库 + 一次读库抖动不清空图表」的落地形式。
 */
class PeriodSnapshotHolderTest {

    private val now = 1_000_000L

    private fun stats(events: Int) = PeriodStatsSet.empty<RecordType>(now = now).let { empty ->
        val filled = PeriodAggregator.stats<RecordType>(
            OverviewPeriod.TODAY,
            now,
            List(events) { PeriodAggregator.EventPoint(now - 60_000L, RecordType.SCREEN) },
        )
        empty.copy(today = filled)
    }

    @Test
    fun 首次刷新就取数并记住时刻() {
        val holder = PeriodSnapshotHolder(PeriodStatsSet.empty<RecordType>(now = now), ttlMs = 1_000L)
        var calls = 0

        val snapshot = holder.refresh(now) { calls++; stats(2) }

        assertEquals(1, calls)
        assertEquals(2, snapshot.today.events.buckets.sumOf { it.value.toInt() })
        assertTrue(holder.onSuccess(snapshot).not())
    }

    @Test
    fun TTL内再刷新不再取数() {
        val holder = PeriodSnapshotHolder(PeriodStatsSet.empty<RecordType>(now = now), ttlMs = 60_000L)
        var calls = 0

        holder.refresh(now) { calls++; stats(1) }
        holder.refresh(now + 59_999L) { calls++; stats(5) }

        assertEquals(1, calls)
        assertEquals(1, holder.snapshot.today.events.buckets.sumOf { it.value.toInt() })
    }

    @Test
    fun TTL到期后重新取数并覆盖() {
        val holder = PeriodSnapshotHolder(PeriodStatsSet.empty<RecordType>(now = now), ttlMs = 1_000L)
        var calls = 0

        holder.refresh(now) { calls++; stats(1) }
        val second = holder.refresh(now + 1_000L) { calls++; stats(4) }

        assertEquals(2, calls)
        assertEquals(4, second.today.events.buckets.sumOf { it.value.toInt() })
    }

    @Test
    fun 取数失败保留旧值且下一轮立刻重试() {
        val holder = PeriodSnapshotHolder(PeriodStatsSet.empty<RecordType>(now = now), ttlMs = 60_000L)
        holder.refresh(now) { stats(3) }
        val before = holder.snapshot
        var errors = 0

        // 失败：旧值原样返回、异常交给 onError、不写新快照
        // 时间跨过 TTL（60s），这一轮真的会去取数，然后失败
        val afterFailure = holder.refresh(now + 60_000L, onError = { errors++ }) {
            throw IllegalStateException("SQLITE_BUSY")
        }
        assertSame(before, holder.snapshot)
        assertEquals(before.today.events.total, afterFailure.today.events.total, 0.0001)
        assertEquals(1, errors)

        // 失败后 loadedAt 已作废：下一轮立刻重试，不必再等一个 TTL
        var calls = 0
        holder.refresh(now + 61_000L) { calls++; stats(7) }
        assertEquals(1, calls)
        assertEquals(7, holder.snapshot.today.events.buckets.sumOf { it.value.toInt() })
    }

    @Test
    fun 作废后下一次刷新立刻重查() {
        val holder = PeriodSnapshotHolder(PeriodStatsSet.empty<RecordType>(now = now), ttlMs = 60_000L)
        var calls = 0
        holder.refresh(now) { calls++; stats(1) }

        holder.invalidate()
        holder.refresh(now + 1L) { calls++; stats(2) }

        assertEquals(2, calls)
    }

    @Test
    fun 内容没变时不判定为变化避免无谓发射() {
        val holder = PeriodSnapshotHolder(PeriodStatsSet.empty<RecordType>(now = now), ttlMs = 0L)
        holder.refresh(now) { stats(1) }

        assertFalse(holder.onSuccess(stats(1)))
        assertTrue(holder.onSuccess(stats(2)))
    }
}
