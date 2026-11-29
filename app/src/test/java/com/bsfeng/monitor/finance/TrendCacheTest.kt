package com.bsfeng.monitor.finance

import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.finance.model.PeriodStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 分类趋势缓存的纯逻辑（[TrendCache]）：键的拼法唯一、失败保留旧值。
 *
 * 这两条口径读写两侧都要用（键拼法不一致 → 界面永远读到空缓存；失败清空 → 一次抖动把折线抹平），
 * 所以抽出来单独断言，而不是埋进 ViewModel 的协程里只能靠 Robolectric 间接观察。
 */
class TrendCacheTest {

    @Test
    fun `键按档位与分类名拼 分类名去首尾空白`() {
        assertEquals("day|餐饮", TrendCache.trendKey("day", "餐饮"))
        assertEquals(
            "两处多打的空格不该分叉成两个键",
            TrendCache.trendKey("day", " 餐饮 "),
            TrendCache.trendKey("day", "餐饮"),
        )
        assertEquals("同一分类在不同档是不同的键", "year|餐饮", TrendCache.trendKey("year", "餐饮"))
    }

    @Test
    fun `读成功才覆盖缓存`() {
        val old = mapOf("day|餐饮" to listOf(PeriodBucket(label = "1", expense = 10.0)))
        val fresh = listOf(PeriodBucket(label = "1", expense = 30.0))

        val updated = TrendCache.keep(old, "day|餐饮", fresh)

        assertEquals(30.0, updated["day|餐饮"]!!.single().expense, 0.001)
        assertEquals("旧值被替换而不是并列", 1, updated.size)
    }

    @Test
    fun `读失败保留旧值 不清空也不塞 0`() {
        val old = mapOf("2026-10" to PeriodStats(totalExpense = 88.0))
        val failed: PeriodStats? = null

        val kept = TrendCache.keep(old, "2026-10", failed)

        assertEquals(old, kept)
        assertEquals("失败不会写进一个新键", old, TrendCache.keep(old, "2026-11", failed))
        assertNull("没取过的键本来就没有", kept["2026-11"])
    }
}
