package com.bsfeng.monitor.finance

import android.content.Context
import com.bsfeng.monitor.finance.model.Transaction
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * 上月同期（[FinanceManager.getPreviousMonthStats] / [FinancePreviousPeriod]，Robolectric 真库）。
 *
 * 要锁住的三件事：区间边界（31 日 vs 30 日 / 2 月 / 当年 1 月跨到上一年）、桶与**浏览月**逐日桶
 * 同构（同长度 + 日号标签，前端可直接叠参考线）、上月末没有的日号补 0 桶而不是截断。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FinancePreviousMonthTest {

    private lateinit var context: Context
    private lateinit var manager: FinanceManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
        manager = FinanceManager(context)
    }

    @After
    fun tearDown() {
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
    }

    private fun tx(
        amount: Double = 10.0,
        date: String = "2026-01-15",
        type: Int = 0,
        category: String = "餐饮",
    ) = Transaction(
        type = type,
        categoryName = category,
        amount = amount,
        accountName = "支付宝",
        date = date,
        dateTime = "$date 12:00:00",
    )

    private fun previous(month: String, today: LocalDate) = runBlocking {
        manager.getPreviousMonthStatsAt(month, today)
    }

    @Test
    fun `本月 31 日 而上月只有 30 天 区间截到上月末`() {
        assertEquals(
            "2 月没有 31 日，区间只能到 2 月末",
            "2026-02-01" to "2026-02-28",
            FinancePreviousPeriod.rangeOf("2026-03", LocalDate.parse("2026-03-31")),
        )
        assertEquals(
            "4 月只有 30 天，31 日要截到 30 日",
            "2026-04-01" to "2026-04-30",
            FinancePreviousPeriod.rangeOf("2026-05", LocalDate.parse("2026-05-31")),
        )
        assertEquals(
            "上月更长时不截断：按同期日号取",
            "2026-07-01" to "2026-07-15",
            FinancePreviousPeriod.rangeOf("2026-08", LocalDate.parse("2026-08-15")),
        )
    }

    @Test
    fun `当月为 1 月时 上月跨到上一年`() {
        assertEquals(
            "2026 年 1 月的上月是 2025-12",
            "2025-12-01" to "2025-12-20",
            FinancePreviousPeriod.rangeOf("2026-01", LocalDate.parse("2026-01-20")),
        )
    }

    @Test
    fun `闰年 2 月同期取到 29 日`() {
        assertEquals(
            "2024-02-29 存在，不截成 28",
            "2024-02-01" to "2024-02-29",
            FinancePreviousPeriod.rangeOf("2024-03", LocalDate.parse("2024-03-31")),
        )
    }

    @Test
    fun `翻过去的月份时同期取整月 不受今天日号影响`() {
        val today = LocalDate.parse("2026-10-15")

        // 浏览 2026-09（30 天）→ 上月 8 月有 31 天，按 30 天同期截断（不能拿 31 天比 30 天）
        assertEquals("上月更长时按同期长度截断", "2026-08-01" to "2026-08-30", FinancePreviousPeriod.rangeOf("2026-09", today))
        // 浏览本月 → 同期只到今天的日号
        assertEquals("本月按同期日号", "2026-09-01" to "2026-09-15", FinancePreviousPeriod.rangeOf("2026-10", today))
        // 浏览未来月 → 没有可比区间
        assertNull("未来月不做同期对比", FinancePreviousPeriod.rangeOf("2026-11", today))
    }

    @Test
    fun `桶与浏览月逐日桶同构 上月末没有的日号补 0`() {
        manager.dao.insertTransaction(tx(amount = 100.0, date = "2026-02-05"))
        manager.dao.insertTransaction(tx(amount = 50.0, date = "2026-02-28"))
        manager.dao.insertTransaction(tx(amount = 99.0, date = "2026-01-31"))

        val stats = previous("2026-03", LocalDate.parse("2026-03-31"))

        assertEquals(PREV_MONTH_UNIT_KEY, stats.unitKey)
        assertEquals("上月同期", stats.unitLabel)
        assertEquals("2026-02-01", stats.fromDate)
        assertEquals("2026-02-28", stats.toDate)
        assertEquals("桶数跟浏览月（3 月 31 天）走，不是 2 月的 28", 31, stats.buckets.size)
        assertEquals("标签是同构的日号", (1..31).map { it.toString() }, stats.labels)
        assertEquals("2 月的 5 日", 100.0, stats.buckets[4].expense, 0.001)
        assertEquals("2 月末", 50.0, stats.buckets[27].expense, 0.001)
        assertEquals("2 月没有 29..31 日：补 0 桶而不是塌陷", 0.0, stats.buckets[30].expense, 0.001)
        assertEquals("合计只含 2 月", 150.0, stats.totalExpense, 0.001)
        assertEquals(2, stats.transactionCount)
    }

    @Test
    fun `上月无数据时给全 0 桶且三值为 0`() {
        manager.dao.insertTransaction(tx(amount = 100.0, date = "2026-03-05"))

        val stats = previous("2026-03", LocalDate.parse("2026-03-31"))

        assertFalse("没有被比较的数据", stats.hasData)
        assertEquals(0.0, stats.totalExpense, 0.001)
        assertEquals(0, stats.transactionCount)
        assertEquals(31, stats.buckets.size)
        assertTrue("31 个 0 桶，图表不会塌陷", stats.buckets.all { it.expense == 0.0 && it.count == 0 })
    }

    @Test
    fun `收入单独一列 退款负额抵扣`() {
        manager.dao.insertTransaction(tx(amount = 200.0, date = "2026-02-10"))
        manager.dao.insertTransaction(tx(amount = -50.0, date = "2026-02-10", category = "退款"))
        manager.dao.insertTransaction(tx(amount = 800.0, date = "2026-02-11", type = 1, category = "工资"))

        val stats = previous("2026-03", LocalDate.parse("2026-03-31"))

        assertEquals("与月度 KPI 同口径：退款抵扣", 150.0, stats.totalExpense, 0.001)
        assertEquals(800.0, stats.totalIncome, 0.001)
        assertEquals(650.0, stats.balance, 0.001)
    }

    @Test
    fun `未来月与脏月份不做同期对比`() {
        val today = LocalDate.parse("2026-10-15")

        val future = previous("2026-12", today)
        assertEquals("未来月没有可比区间，三值为 0", 0.0, future.totalExpense, 0.001)
        assertEquals("", future.fromDate)
        assertEquals("未来月仍铺满浏览月的桶（图表整块不消失）", 31, future.buckets.size)

        val dirty = previous("not-a-month", today)
        assertTrue("脏月份不猜一个月出来", dirty.buckets.isEmpty())
        assertEquals(0, dirty.transactionCount)
    }
}
