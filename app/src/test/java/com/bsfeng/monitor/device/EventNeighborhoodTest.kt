package com.bsfeng.monitor.device

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 事件钻取窗口（纯逻辑）。
 *
 * 反向验证（改坏实现时应看到的红）：
 * - 边界判断改成开区间（`from < ts && ts < to`）→ 「恰好 ±5 分钟」那两条会掉出窗口；
 * - 并列序去掉 id → 同一 timestamp 的三条顺序不再稳定；
 * - 排序改成降序 → 升序断言全红；
 * - 去掉「目标不在列表时补入自身」→ 空列表与过期列表两条只剩空结果。
 */
class EventNeighborhoodTest {

    private val base = 1_700_009_220_000L
    private val minute = 60_000L

    @Test
    fun `空列表时窗口为空但钻取仍含自身`() {
        val target = event(base, "target")

        assertTrue(EventNeighborhood.inWindow(emptyList(), base).isEmpty())
        assertEquals(listOf(target), EventNeighborhood.around(emptyList(), target))
    }

    @Test
    fun `恰好正负五分钟的点在窗口内而多一毫秒的在窗口外`() {
        val target = event(base, "target")
        val records = listOf(
            event(base - 5 * minute - 1, "out-before"),
            event(base - 5 * minute, "edge-before"),
            target,
            event(base + 5 * minute, "edge-after"),
            event(base + 5 * minute + 1, "out-after"),
        )

        val expected = listOf("edge-before", "target", "edge-after")
        assertEquals(expected, EventNeighborhood.inWindow(records, base).map { it.id })
        assertEquals(expected, EventNeighborhood.around(records, target).map { it.id })
    }

    @Test
    fun `同一时间戳按id升序`() {
        val records = listOf(
            event(base, "c"),
            event(base, "a"),
            event(base, "b"),
            event(base + minute, "d"),
        )

        assertEquals(
            listOf("a", "b", "c", "d"),
            EventNeighborhood.inWindow(records, base).map { it.id },
        )
    }

    @Test
    fun `around按limit从最早一条起截断`() {
        val target = event(base, "r3")
        val records = listOf(
            event(base - 2 * minute, "r1"),
            event(base - minute, "r2"),
            target,
            event(base + minute, "r4"),
            event(base + 2 * minute, "r5"),
        )

        assertEquals(listOf("r1", "r2", "r3"), EventNeighborhood.around(records, target, limit = 3).map { it.id })
        assertTrue(EventNeighborhood.around(records, target, limit = 0).isEmpty())
    }

    @Test
    fun `目标不在传入列表时也补入自身`() {
        val target = event(base, "target")
        val records = listOf(event(base + minute, "x"), event(base + 30 * minute, "far"))

        assertEquals(listOf("target", "x"), EventNeighborhood.around(records, target).map { it.id })
    }

    @Test
    fun `inWindow支持自定义窗口`() {
        val records = listOf(
            event(base - minute, "in"),
            event(base + 90_000L, "out"),
        )

        assertEquals(
            listOf("in"),
            EventNeighborhood.inWindow(records, base, windowMs = 60_000L).map { it.id },
        )
    }

    private fun event(ts: Long, id: String): Record = Record(
        id = id,
        type = RecordType.SCREEN,
        action = "UNLOCKED",
        timestamp = ts,
        label = id,
    )
}
