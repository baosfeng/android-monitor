package com.bsfeng.monitor.testing

/**
 * 轮询等待的共用实现：3 个 transfer 用例各抄过一份（超时/轮询间隔还各不相同）。
 *
 * 失败形态分两种：断言类调用方用 [await] 拿 Boolean 自行 assertTrue，
 * 需要看清「卡在哪一态」时用 [awaitUntil] —— 它把最后一次快照带进异常消息。
 */
object TestAwait {

    fun await(timeoutMs: Long = 2_000L, pollMs: Long = 20L, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(pollMs)
        }
        // 到点再判一次：最后一次轮询可能恰好落在 deadline 之后
        return condition()
    }

    fun <T> awaitUntil(
        timeoutMs: Long = 2_000L,
        pollMs: Long = 20L,
        snapshot: () -> T,
        condition: (T) -> Boolean,
    ): T {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = snapshot()
        while (System.currentTimeMillis() < deadline) {
            if (condition(last)) return last
            Thread.sleep(pollMs)
            last = snapshot()
        }
        if (condition(last)) return last
        throw AssertionError("等待 ${timeoutMs}ms 仍未满足条件，最后一次快照：$last")
    }
}
