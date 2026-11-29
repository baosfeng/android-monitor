package com.bsfeng.monitor.finance

import android.content.Context
import com.bsfeng.monitor.finance.model.Category
import com.bsfeng.monitor.finance.model.Transaction
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 区间一级分类金额（[FinanceStatsService.periodBreakdown]）单测。
 *
 * 口径 = 区间 SQL + [CategoryTree] 二级归一级 + 金额降序全量：s07 各档环形图 / Top 分类都读它，
 * 所以「二级不单独出现、区间外不计入、排序稳定」是这层的三条硬约束。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FinancePeriodBreakdownTest {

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

    private fun tx(amount: Double, date: String, category: String, type: Int = 0) = Transaction(
        type = type,
        categoryName = category,
        amount = amount,
        accountName = "支付宝",
        date = date,
        dateTime = "$date 12:00:00",
    )

    @Test
    fun `二级归一级 区间过滤 且按金额降序`() {
        val parentId = manager.dao.insertCategory(Category(name = "测试一级", type = 0))
        manager.dao.insertCategory(Category(name = "测试二级", type = 0, parentId = parentId))
        manager.dao.insertTransaction(tx(30.0, "2026-03-02", "测试二级"))
        manager.dao.insertTransaction(tx(10.0, "2026-03-03", "测试一级"))
        manager.dao.insertTransaction(tx(20.0, "2026-03-04", "外部分类"))
        // 区间外：去年 12 月 / 区间终点之后
        manager.dao.insertTransaction(tx(99.0, "2025-12-31", "测试二级"))
        manager.dao.insertTransaction(tx(99.0, "2026-11-01", "测试二级"))

        val rows = runBlocking { manager.getPeriodBreakdown("2026-01-01", "2026-10-15") }
        assertEquals("二级不出现在构成里，且按金额降序", listOf("测试一级", "外部分类"), rows.map { it.name })
        assertEquals("二级金额并到一级", 40.0, rows.first().amount, 0.001)
        assertEquals(20.0, rows[1].amount, 0.001)
    }

    @Test
    fun `区间反了返回空列表`() {
        manager.dao.insertTransaction(tx(10.0, "2026-03-02", "餐饮"))

        val rows = runBlocking { manager.getPeriodBreakdown("2026-10-15", "2026-01-01") }
        assertTrue("fromDate > toDate 不查库", rows.isEmpty())
    }

    @Test
    fun `按类型过滤 收入构成不混支出`() {
        manager.dao.insertTransaction(tx(50.0, "2026-03-02", "餐饮"))
        manager.dao.insertTransaction(tx(200.0, "2026-03-03", "薪资", type = 1))

        val income = runBlocking {
            manager.getPeriodBreakdown("2026-01-01", "2026-12-31", FinanceManager.TYPE_INCOME)
        }
        assertEquals(listOf("薪资"), income.map { it.name })
        assertEquals(200.0, income.single().amount, 0.001)
    }
}
