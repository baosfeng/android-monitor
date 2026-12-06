package com.bsfeng.monitor.ui.foundation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LatestJob] 的三条契约：晚到的旧一轮不许写、新一轮启动即取消旧一轮、失败不清旧值。
 *
 * 用 Unconfined 保证每条用例都是确定性的单线程时序（不依赖调度器碰运气）。
 */
class LatestJobTest {

    @Test
    fun `旧一轮晚到不许覆盖新一轮`() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val slot = LatestJob(scope)
        val gate = CompletableDeferred<Unit>()
        var written: String? = null

        slot.start { token ->
            // NonCancellable 模拟「取消请求已到、但旧协程还在跑」的窗口：
            // 此时唯一能挡住过期写入的就是 isCurrent。
            withContext(NonCancellable) {
                gate.await()
                if (slot.isCurrent(token)) written = "旧"
            }
        }
        slot.start { token ->
            if (slot.isCurrent(token)) written = "新"
        }
        gate.complete(Unit)

        assertEquals("新", written)
        scope.cancel()
    }

    @Test
    fun `新一轮启动会取消上一轮`() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val slot = LatestJob(scope)
        var oldRanAfterWait = false

        val first = slot.start {
            delay(10_000)
            oldRanAfterWait = true
        }
        assertFalse(first.isCompleted)

        val second = slot.start { }
        assertTrue(first.isCancelled)
        assertTrue(second.isCompleted)
        assertFalse(oldRanAfterWait)
        scope.cancel()
    }

    @Test
    fun `本轮失败不清上一次的值`() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val slot = LatestJob(scope)
        var stored = "上一轮"

        fun runOnce(read: () -> String) = slot.start { token ->
            val next = try {
                read()
            } catch (e: IllegalStateException) {
                // 与 FinanceViewModel 同一口径：失败只记日志，不动已有状态
                null
            }
            if (next != null && slot.isCurrent(token)) stored = next
        }

        runOnce { "本轮成功" }
        runOnce { throw IllegalStateException("读库失败") }

        assertEquals("本轮成功", stored)
        scope.cancel()
    }
}
