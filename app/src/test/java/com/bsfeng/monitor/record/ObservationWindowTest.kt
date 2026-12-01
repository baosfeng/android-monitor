package com.bsfeng.monitor.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 观察窗占用策略：真机耗电投诉的根因是「提示每次续期，窗口永不关闭」，
 * 这里把三条规则（冷却 / 仅步态续期 / 到期冷却）逐条钉死。
 */
class ObservationWindowTest {

    private val t0 = 1_000_000L

    @Test
    fun `第一次提示开窗 窗内再次提示不续期`() {
        val w = ObservationWindow()
        assertTrue(w.onHint(t0))
        assertEquals(t0 + ObservationWindow.WINDOW_MS, w.untilMs)
        // 人在动的时候提示每 30 秒来一次：旧实现每次都续到 now+90s，窗口等于常开
        assertFalse("窗内重复提示不该延长窗口", w.onHint(t0 + 30_000L))
        assertEquals(t0 + ObservationWindow.WINDOW_MS, w.untilMs)
    }

    @Test
    fun `窗结束后冷却期内不再开窗`() {
        val w = ObservationWindow()
        w.onHint(t0)
        w.onExpired(t0 + ObservationWindow.WINDOW_MS)
        assertFalse(w.onHint(t0 + ObservationWindow.WINDOW_MS + 1_000L))
        assertEquals("冷却中不该有窗", 0L, w.untilMs)
    }

    @Test
    fun `冷却结束后可以再开窗`() {
        val w = ObservationWindow()
        w.onHint(t0)
        val closed = t0 + ObservationWindow.WINDOW_MS
        w.onExpired(closed)
        assertTrue(w.onHint(closed + ObservationWindow.COOLDOWN_MS))
        assertEquals(closed + ObservationWindow.COOLDOWN_MS + ObservationWindow.WINDOW_MS, w.untilMs)
    }

    @Test
    fun `窗内步态续期 但只在后半段`() {
        val w = ObservationWindow()
        w.onHint(t0)
        // 刚开窗就判出步态：还剩很久，不必续期
        assertFalse(w.extendOnGait(t0 + 1_000L))
        // 窗只剩不到一半：续到满窗，避免「人还在走，窗口却到点关了」
        assertTrue(w.extendOnGait(t0 + 60_000L))
        assertEquals(t0 + 60_000L + ObservationWindow.WINDOW_MS, w.untilMs)
    }

    @Test
    fun `窗外的步态不续期也不开窗`() {
        val w = ObservationWindow()
        assertFalse(w.extendOnGait(t0))
        assertEquals(0L, w.untilMs)
    }

    @Test
    fun `强制清窗后立刻进入冷却`() {
        val w = ObservationWindow()
        w.onHint(t0)
        w.clear(t0 + 10_000L)
        assertEquals(0L, w.untilMs)
        // 刚被清掉就到 5 分钟冷却：SLEEPING 下不该因为「抖一下」马上又开 90 秒窗
        assertFalse(w.onHint(t0 + 10_000L + 1_000L))
    }

    @Test
    fun `到期判定按当前时刻`() {
        val w = ObservationWindow()
        w.onHint(t0)
        assertTrue(w.isActive(t0 + 1L))
        assertFalse(w.isActive(t0 + ObservationWindow.WINDOW_MS))
    }

    @Test
    fun `抖动串最长只占四分之一占空比`() {
        val w = ObservationWindow()
        var now = t0
        var openMs = 0L
        val horizon = 60 * 60_000L
        while (now < t0 + horizon) {
            if (w.onHint(now)) openMs += ObservationWindow.WINDOW_MS
            // 每 30 秒一次提示，模拟口袋里持续晃动
            now += 30_000L
            w.onExpired(now)
        }
        val ratio = openMs.toDouble() / horizon
        assertTrue("1 小时里观察窗开启时长占比 $ratio 应不到三成", ratio < 0.3)
    }
}
