package com.bsfeng.monitor.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归自第三轮审视 P2-6：清理路径只删行、文件空间不回收；而每批上传后都 VACUUM 会与采集写入抢锁，
 * 所以按「删了行 + 距上次回收满 24h」节流。这里用注入时钟把判定钉住（不碰 SharedPreferences）。
 */
class ReclaimThrottleTest {

    private var lastRunAt = 0L
    private var reclaimCalls = 0
    private var reclaimResult = true

    private val throttle = ReclaimThrottle(
        lastRunAt = { lastRunAt },
        markRun = { lastRunAt = it },
        reclaim = {
            reclaimCalls += 1
            reclaimResult
        },
    )

    private val t0 = 1_700_000_000_000L

    @Test
    fun `没有删行时不回收`() {
        assertFalse(throttle.run(t0, deletedRows = 0))
        assertEquals(0, reclaimCalls)
        assertEquals("没回收就不该推进窗口", 0L, lastRunAt)
    }

    @Test
    fun `同一窗口内只回收一次`() {
        assertTrue(throttle.run(t0, deletedRows = 12))
        assertEquals(1, reclaimCalls)

        // 之后 23 小时里又删了几批：都不该再回收
        for (hour in 1 until 24) {
            assertFalse("第 $hour 小时不应回收", throttle.run(t0 + hour * 3_600_000L, deletedRows = 5))
        }
        assertEquals(1, reclaimCalls)
    }

    @Test
    fun `跨过节流窗口后再回收一次`() {
        assertTrue(throttle.run(t0, deletedRows = 12))
        // 满 24h 整就到期（不要求严格大于）
        assertTrue(throttle.run(t0 + ReclaimThrottle.RECLAIM_INTERVAL_MS, deletedRows = 8))
        assertEquals(2, reclaimCalls)

        assertFalse(
            "刚回收过，下一批不再回收",
            throttle.run(t0 + ReclaimThrottle.RECLAIM_INTERVAL_MS + 1_000L, deletedRows = 8),
        )
        assertEquals(2, reclaimCalls)
    }

    @Test
    fun `回收失败也推进窗口避免每批都撞锁`() {
        reclaimResult = false
        assertFalse(throttle.run(t0, deletedRows = 12))
        assertFalse(throttle.run(t0 + 60_000L, deletedRows = 12))
        assertEquals("失败后的下一批不再重试", 1, reclaimCalls)
    }
}
