package com.bsfeng.monitor.ui.foundation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * 「只认最新一轮」的后台取数槽：启动新一轮先取消上一轮，回来再判序号是否还在位。
 *
 * 为什么抽出来：同款「token + job + 回来判」在 FinanceViewModel 里写了五遍，
 * 每处都要自己记得三件事（递增序号、取消旧任务、每个写状态点前判序号）；漏一处
 * 就会把过期结果写回界面（切月 / 切档时最明显）。收敛成一个件后，调用方只写业务。
 *
 * 线程口径与原实现一致：序号是原子量，[isCurrent] 可以在 IO 线程判；[job] 只在
 * 调用线程（ViewModel 主线程）读写。
 */
class LatestJob(private val scope: CoroutineScope) {

    private val sequence = AtomicInteger(0)
    private var job: Job? = null

    /**
     * 取消上一轮，启动新一轮。
     *
     * [block] 拿到的 token 只在「本轮仍是最新」时成立：每个写状态的地方前先问
     * [isCurrent]，被取消但还没真正停下的旧协程就不会把过期结果写回来。
     */
    fun start(block: suspend (token: Int) -> Unit): Job {
        val token = sequence.incrementAndGet()
        job?.cancel()
        return scope.launch { block(token) }.also { job = it }
    }

    /** 这一轮是否仍是槽里最新的（不是最新就别写状态）。 */
    fun isCurrent(token: Int): Boolean = token == sequence.get()

    /** 取消在途一轮，并让所有旧序号立即过期（入口关闭 / 离开页面时用）。 */
    fun cancel() {
        sequence.incrementAndGet()
        job?.cancel()
        job = null
    }
}
