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
 * s07 第四轮数据层 API：区间明细 + 分类逐月 / 逐年趋势（Robolectric，真实 SQLite）。
 *
 * 只测「口径」不测「转发」：区间含两端、明细上限 200、退款负额抵扣、二级归一级、
 * 空分类给全 0 列表；年份轴升序且缺年补 0。
 */
@RunWith(RobolectricTestRunner::class)
// application = Application：MonitorApp.onCreate 会后台补分类目录，与「自建最小分类树」的用例抢同一个库
@Config(sdk = [34], application = android.app.Application::class)
class FinanceRangeApiTest {

    private lateinit var context: Context
    private lateinit var dao: FinanceDao
    private lateinit var manager: FinanceManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
        manager = FinanceManager(context)
        dao = manager.dao
        seedCategoryTree()
    }

    @After
    fun tearDown() {
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
    }

    /** 最小分类树：餐饮 > 外卖、购物 > 电商（二级归一级的断言都靠这三个名字）。 */
    private fun seedCategoryTree() {
        dao.insertCategories(
            listOf(
                Category(name = "餐饮", type = 0),
                Category(name = "购物", type = 0),
                Category(name = "交通", type = 0),
            )
        )
        dao.insertCategories(
            listOf(
                Category(name = "外卖", type = 0, parentId = dao.findCategoryId("餐饮")),
                Category(name = "电商", type = 0, parentId = dao.findCategoryId("购物")),
            )
        )
    }

    private fun tx(
        type: Int = 0,
        category: String = "餐饮",
        amount: Double = 10.0,
        date: String = "2026-01-15",
        hour: String = "12",
    ) = Transaction(
        type = type,
        categoryName = category,
        amount = amount,
        accountName = "支付宝",
        date = date,
        dateTime = "$date $hour:00:00",
    )

    // ==================== 区间明细 ====================

    @Test
    fun `区间明细含两端且按时间倒序`() {
        dao.insertTransaction(tx(date = "2026-01-01", hour = "08"))
        dao.insertTransaction(tx(date = "2026-01-10", hour = "09"))
        dao.insertTransaction(tx(date = "2026-01-20", hour = "10"))
        dao.insertTransaction(tx(date = "2025-12-31", hour = "23"))

        val rows = dao.transactionsBetween("2026-01-01", "2026-01-10")

        assertEquals("首尾两端都要算进来，区间外的一条不取", 2, rows.size)
        assertEquals("倒序：较新的在前", "2026-01-10", rows.first().date)
        assertEquals("2026-01-01", rows.last().date)
    }

    @Test
    fun `区间明细上限 200 且非正数按一条处理`() {
        dao.insertTransactions((1..250).map { i -> tx(date = "2026-02-10", hour = "10", amount = 1.0) })

        assertEquals("传 999 也只取 200 条", 200, dao.transactionsBetween("2026-02-01", "2026-02-28", 999).size)
        assertEquals("默认 50 条", 50, dao.transactionsBetween("2026-02-01", "2026-02-28").size)
        assertEquals("0 不表示不限条数", 1, dao.transactionsBetween("2026-02-01", "2026-02-28", 0).size)
    }

    @Test
    fun `区间反了返回空列表而不是整库`() {
        dao.insertTransaction(tx(date = "2026-01-15"))
        assertTrue(dao.transactionsBetween("2026-02-01", "2026-01-01").isEmpty())
    }

    // ==================== 逐月分类金额 ====================

    @Test
    fun `逐月金额把二级分类归到一级`() {
        dao.insertTransaction(tx(category = "外卖", amount = 30.0, date = "2026-01-05"))
        dao.insertTransaction(tx(category = "餐饮", amount = 20.0, date = "2026-01-06"))
        dao.insertTransaction(tx(category = "电商", amount = 100.0, date = "2026-02-03"))

        val totals = dao.categoryTotalsByMonth("2026-01-01", "2026-02-28", listOf("餐饮", "购物"))

        assertEquals("键只出现请求的一级分类", listOf("餐饮", "购物"), totals.keys.toList())
        assertEquals("外卖 + 餐饮 合并进 1 月", listOf(50.0, 0.0), totals["餐饮"])
        assertEquals("电商归到购物，2 月才有一笔", listOf(0.0, 100.0), totals["购物"])
    }

    @Test
    fun `逐月金额用 SQL 求和并抵扣退款负额且不含收入`() {
        dao.insertTransaction(tx(category = "餐饮", amount = 100.0, date = "2026-01-10"))
        // 熊猫记账退款：支出 + 负金额，用于抵扣当月支出
        dao.insertTransaction(tx(category = "餐饮", amount = -30.0, date = "2026-01-12"))
        dao.insertTransaction(tx(type = 1, category = "餐饮", amount = 500.0, date = "2026-01-13"))

        val totals = dao.categoryTotalsByMonth("2026-01-01", "2026-01-31", listOf("餐饮"))

        assertEquals("支出 100 - 退款 30，收入 500 不参与", listOf(70.0), totals["餐饮"])
    }

    @Test
    fun `逐月金额跨年时按月网格对齐且首末月按区间截断`() {
        dao.insertTransaction(tx(amount = 1.0, date = "2025-11-19"))
        dao.insertTransaction(tx(amount = 2.0, date = "2025-11-20"))
        dao.insertTransaction(tx(amount = 4.0, date = "2026-01-05"))
        dao.insertTransaction(tx(amount = 8.0, date = "2026-01-06"))

        val totals = dao.categoryTotalsByMonth("2025-11-20", "2026-01-05", listOf("餐饮"))

        assertEquals("网格 = 区间跨的 3 个月，含两端", listOf(2.0, 0.0, 4.0), totals["餐饮"])
    }

    @Test
    fun `请求分类没数据时给全 0 列表且空分类返回空 map`() {
        dao.insertTransaction(tx(category = "餐饮", amount = 10.0, date = "2026-01-10"))

        val totals = dao.categoryTotalsByMonth("2026-01-01", "2026-02-28", listOf("交通"))

        assertEquals("键必须在，值是长度对齐的全 0", listOf(0.0, 0.0), totals["交通"])
        assertTrue("不请求任何分类就不查库", dao.categoryTotalsByMonth("2026-01-01", "2026-02-28", emptyList()).isEmpty())
    }

    // ==================== 逐年分类金额 ====================

    @Test
    fun `逐年金额年份升序且缺年补 0`() {
        dao.insertTransaction(tx(category = "餐饮", amount = 10.0, date = "2024-05-01"))
        dao.insertTransaction(tx(category = "餐饮", amount = 5.0, date = "2026-01-01"))
        dao.insertTransaction(tx(category = "电商", amount = 100.0, date = "2025-03-01"))

        val totals = dao.categoryTotalsByYear(listOf("餐饮", "购物"))

        assertEquals(
            "年份轴升序、缺年补 0；二级名归到购物",
            listOf(2024 to 10.0, 2025 to 0.0, 2026 to 5.0),
            totals["餐饮"]
        )
        assertEquals(
            listOf(2024 to 0.0, 2025 to 100.0, 2026 to 0.0),
            totals["购物"]
        )
    }

    @Test
    fun `逐年金额空库给空列表`() {
        val totals = dao.categoryTotalsByYear(listOf("餐饮"))

        assertTrue("没有可画的年份轴", totals["餐饮"]!!.isEmpty())
        assertTrue(dao.categoryTotalsByYear(emptyList()).isEmpty())
    }

    // ==================== Manager / ViewModel 转发的形状 ====================

    @Test
    fun `manager 与 viewModel 转发同一份口径`() = runBlocking {
        dao.insertTransaction(tx(category = "外卖", amount = 30.0, date = "2026-01-05"))

        val fromManager = manager.getRangeTransactions("2026-01-01", "2026-01-31")
        val monthly = manager.getCategoryMonthlyTotals("2026-01-01", "2026-12-31", listOf("餐饮"))
        val yearly = manager.getCategoryYearlyTotals(listOf("餐饮"))

        assertEquals(1, fromManager.size)
        assertEquals("12 个月网格（传整年就是为了 12 个点）", 12, monthly["餐饮"]!!.size)
        assertEquals(30.0, monthly["餐饮"]!!.first(), 0.0001)
        assertEquals(listOf(2026 to 30.0), yearly["餐饮"])
    }
}