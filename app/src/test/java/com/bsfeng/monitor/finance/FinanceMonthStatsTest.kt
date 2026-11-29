package com.bsfeng.monitor.finance

import android.content.Context
import com.bsfeng.monitor.finance.model.Transaction
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * 浏览月整月统计（[FinancePeriodService.monthStats]）单测。
 *
 * 固定「今天」= 2026-10-15：本月档要按**整月**（1 日 .. 月末）算三值、按整月天数铺桶，
 * 与月度 KPI 同口径（退款负额抵扣），且不串上月 / 下月 / 未来月。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FinanceMonthStatsTest {

    private lateinit var context: Context
    private lateinit var manager: FinanceManager

    /** 固定「今天」：2026-10 是浏览月，2026-12 是未来月，2027-02 / 2028-02 验闰年桶数 */
    private val today: LocalDate = LocalDate.parse("2026-10-15")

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
        type: Int = 0,
        amount: Double = 10.0,
        date: String = "2026-10-15",
        category: String = "餐饮",
    ) = Transaction(
        type = type,
        categoryName = category,
        amount = amount,
        accountName = "支付宝",
        date = date,
        dateTime = "$date 12:00:00",
    )

    private fun monthStats(yearMonth: String) =
        runBlocking { manager.getMonthStatsAt(yearMonth, today) }

    @Test
    fun `整月区间与逐日桶 不串上下月`() {
        // 浏览过去月 2026-09：区间必须到月末，且只含 9 月
        manager.dao.insertTransaction(tx(amount = 10.0, date = "2026-09-01"))
        manager.dao.insertTransaction(tx(amount = 20.0, date = "2026-09-30"))
        manager.dao.insertTransaction(tx(amount = 99.0, date = "2026-08-31"))
        manager.dao.insertTransaction(tx(amount = 99.0, date = "2026-10-01"))

        val stats = monthStats("2026-09")
        assertEquals("month", stats.unitKey)
        assertEquals("2026 年 9 月", stats.unitLabel)
        assertEquals("2026-09-01", stats.fromDate)
        assertEquals("整月区间到月末", "2026-09-30", stats.toDate)
        assertEquals("9 月 30 天", 30, stats.buckets.size)
        assertEquals("日号标签首尾", listOf("1", "30"), listOf(stats.labels.first(), stats.labels.last()))
        assertEquals(30.0, stats.totalExpense, 0.001)
        assertEquals("上下月两笔不计入", 2, stats.transactionCount)
        assertEquals("月初桶", 10.0, stats.buckets[0].expense, 0.001)
        assertEquals("月末桶", 20.0, stats.buckets[29].expense, 0.001)
        assertEquals("空桶为 0", 0.0, stats.buckets[14].expense, 0.001)
    }

    @Test
    fun `当前月也取整月区间 未来日子为 0 桶`() {
        manager.dao.insertTransaction(tx(amount = 5.0, date = "2026-10-01"))

        val stats = monthStats("2026-10")
        assertEquals("2026-10-01", stats.fromDate)
        assertEquals("本月档两端都是整月", "2026-10-31", stats.toDate)
        assertEquals(31, stats.buckets.size)
        assertEquals(5.0, stats.totalExpense, 0.001)
    }

    @Test
    fun `桶数按当月天数 闰年 2 月 29 天`() {
        // 两个都是过去的 2 月（今天 2026-10）：未来月会被折成首日，验不了整月桶数
        manager.dao.insertTransaction(tx(amount = 8.0, date = "2024-02-29"))

        assertEquals("2023-02 平年 28 桶", 28, monthStats("2023-02").buckets.size)
        val leap = monthStats("2024-02")
        assertEquals("2024-02 闰年 29 桶", 29, leap.buckets.size)
        assertEquals("闰日落在最后一桶", 8.0, leap.buckets[28].expense, 0.001)
    }

    @Test
    fun `与月度 KPI 同口径 含退款负额抵扣`() {
        manager.dao.insertTransaction(tx(amount = 100.0, date = "2026-10-05"))
        manager.dao.insertTransaction(tx(amount = -30.0, date = "2026-10-06", category = "退款"))
        manager.dao.insertTransaction(tx(type = 1, amount = 500.0, date = "2026-10-07", category = "薪资"))

        val stats = monthStats("2026-10")
        val kpi = runBlocking { manager.getMonthlyStats("2026-10") }
        assertEquals("退款负额抵扣支出", 70.0, stats.totalExpense, 0.001)
        assertEquals("与月度 KPI 的支出完全一致", kpi.totalExpense, stats.totalExpense, 0.001)
        assertEquals("与月度 KPI 的收入完全一致", kpi.totalIncome, stats.totalIncome, 0.001)
        assertEquals("与月度 KPI 的笔数完全一致", kpi.transactionCount, stats.transactionCount)
        assertEquals("退款日桶为负（不虚增支出）", -30.0, stats.buckets[5].expense, 0.001)
        assertEquals("结余 = 收入 - 支出", 430.0, stats.balance, 0.001)
    }

    @Test
    fun `未来月给空区间与全零桶`() {
        manager.dao.insertTransaction(tx(amount = 100.0, date = "2026-10-15"))

        val future = monthStats("2026-12")
        assertEquals("未来月退化为该月首日", "2026-12-01", future.fromDate)
        assertEquals("2026-12-01", future.toDate)
        assertFalse("未来月没有可统计的数据", future.hasData)
        assertEquals("12 月仍铺 31 个零桶（图表整块不消失）", 31, future.buckets.size)
        assertEquals(0.0, future.totalExpense, 0.001)
    }
}
