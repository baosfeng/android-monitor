package com.bsfeng.monitor.autobook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 节点收集的 ANR 防线参数。
 *
 * 真机 ANR（2026-12-01 20:26）的主线程栈停在 NodeTextCollector.getChild：每个子节点都是
 * 一次跨进程调用（等锁最长 5 秒），只靠「节点数上限」挡不住。这里钉住三道闸都存在且量级合理，
 * 谁把预算改回「无上限」，或把内容变化的最小收集间隔调到和事件投递频率同量级，用例就红。
 */
class NodeCollectBudgetTest {

    @Test
    fun `节点收集必须有毫秒级时间预算`() {
        assertTrue(
            "超过 2 秒的预算挡不住 8 秒的 ANR 阈值",
            NodeTextCollector.BUDGET_MS in 200..2_000,
        )
    }

    @Test
    fun `节点数上限保留但不再是唯一防线`() {
        assertTrue(NodeTextCollector.MAX_NODES in 200..1_000)
    }

    @Test
    fun `内容变化事件的最小收集间隔要大于系统投递批次`() {
        // 系统对 CONTENT_CHANGED 是每 100ms 一批；间隔必须比一帧大，否则等于每条都读全树
        assertTrue(
            "COLLECT_MIN_INTERVAL_MS=" + AutoBookEngine.COLLECT_MIN_INTERVAL_MS,
            AutoBookEngine.COLLECT_MIN_INTERVAL_MS >= 100L,
        )
        // 但也不能大到错过渲染完成：支付页渲染完成到可读实测约 940ms
        assertTrue(AutoBookEngine.COLLECT_MIN_INTERVAL_MS <= 500L)
    }

    @Test
    fun `页面指纹去重仍保留 50ms 同帧合并`() {
        // 时间闸是粗筛，指纹去重才是「同一页面不重复解析」的主闸
        assertEquals(50L, AutoBookPageChangeDetector.MIN_INTERVAL_MS)
    }
}
