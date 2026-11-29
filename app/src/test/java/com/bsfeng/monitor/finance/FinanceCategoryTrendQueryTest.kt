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
 * 分类逐桶趋势（[FinanceManager.getCategoryTrend] / [FinanceTrendService]，Robolectric 真库）。
 *
 * 只断言「口径」不信实现自述：二级归一级、桶按粒度铺满（空区间不塌陷）、退款负额抵扣、
 * 收入不进支出列、区间含两端、区间反了给空列表。粒度与五档的映射见 [TrendGranularity.ofPeriod]。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FinanceCategoryTrendQueryTest {

    private lateinit var context: Context
    private lateinit var manager: FinanceManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
        manager = FinanceManager(context)
        seedCategoryTree()
    }

    @After
    fun tearDown() {
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
    }

    /** 最小分类树：餐饮 > 外卖、购物 > 电商（二级归一级的断言都靠这三个名字）。 */
    private fun seedCategoryTree() {
        manager.dao.insertCategories(
            listOf(Category(name = "餐饮", type = 0), Category(name = "购物", type = 0))
        )
        manager.dao.insertCategories(
            listOf(
                Category(name = "外卖", type = 0, parentId = manager.dao.findCategoryId("餐饮")),
                Category(name = "电商", type = 0, parentId = manager.dao.findCategoryId("购物")),
            )
        )
    }

    private fun tx(
        category: String = "餐饮",
        amount: Double = 10.0,
        date: String = "2026-01-15",
        hour: String = "12",
        type: Int = 0,
    ) = Transaction(
        type = type,
        categoryName = category,
        amount = amount,
        accountName = "支付宝",
        date = date,
        dateTime = "$date $hour:00:00",
    )

    private fun trend(
        category: String,
        from: String,
        to: String,
        granularity: TrendGranularity,
    ) = runBlocking { manager.getCategoryTrend(category, from, to, granularity) }

    @Test
    fun `一级分类的趋势含其全部二级分类`() {
        manager.dao.insertTransaction(tx(category = "外卖", amount = 30.0, date = "2026-01-05"))
        manager.dao.insertTransaction(tx(category = "餐饮", amount = 20.0, date = "2026-01-05"))
        manager.dao.insertTransaction(tx(category = "电商", amount = 99.0, date = "2026-01-05"))

        val buckets = trend("餐饮", "2026-01-01", "2026-01-31", TrendGranularity.DAY)

        assertEquals("整月逐日 31 桶", 31, buckets.size)
        assertEquals("外卖 + 餐饮 归到同一桶；购物/电商 不算进来", 50.0, buckets[4].expense, 0.001)
        assertEquals("2 笔", 2, buckets[4].count)
        assertEquals("合计 = 该一级分类的支出", 50.0, buckets.sumOf { it.expense }, 0.001)
    }

    @Test
    fun `传二级分类名先归到一级 结果与传一级一致`() {
        manager.dao.insertTransaction(tx(category = "外卖", amount = 30.0, date = "2026-01-05"))
        manager.dao.insertTransaction(tx(category = "餐饮", amount = 20.0, date = "2026-01-06"))

        val byChild = trend("外卖", "2026-01-01", "2026-01-31", TrendGranularity.DAY)
        val byParent = trend("餐饮", "2026-01-01", "2026-01-31", TrendGranularity.DAY)

        assertEquals("口径同一份：点二级与点一级看到的是同一条折线", byParent, byChild)
        assertEquals(50.0, byChild.sumOf { it.expense }, 0.001)
    }

    @Test
    fun `空区间按粒度补 0 桶 图表 x 轴不塌陷`() {
        manager.dao.insertTransaction(tx(category = "外卖", amount = 30.0, date = "2026-05-01"))

        val daily = trend("餐饮", "2026-01-01", "2026-01-31", TrendGranularity.DAY)
        val hourly = trend("餐饮", "2026-01-15", "2026-01-15", TrendGranularity.HOUR)
        val monthly = trend("餐饮", "2026-01-01", "2026-03-31", TrendGranularity.MONTH)
        // 年份轴含 2026，而库里那笔在 2026-05：改用没有交易的分类，才验得了「全 0 桶」
        val yearly = trend("购物", "2024-01-01", "2026-12-31", TrendGranularity.YEAR)

        assertEquals(31, daily.size)
        assertTrue("没有交易也要给 0 桶", daily.all { it.expense == 0.0 && it.count == 0 })
        assertEquals("小时粒度固定 24 桶", 24, hourly.size)
        assertEquals(listOf("2026-01", "2026-02", "2026-03"), monthly.map { it.label })
        assertEquals(listOf("2024", "2025", "2026"), yearly.map { it.label })
        assertTrue("跨月跨年也全是 0 桶", monthly.all { it.expense == 0.0 } && yearly.all { it.expense == 0.0 })
    }

    @Test
    fun `日粒度同月用日号标签 跨月改用 MM-dd`() {
        assertEquals(
            "与浏览月主图的逐日桶同构（1..31）",
            (1..31).map { it.toString() },
            trend("餐饮", "2026-01-01", "2026-01-31", TrendGranularity.DAY).map { it.label },
        )
        assertEquals(
            "跨月时两个 05 不能撞车",
            listOf("01-30", "01-31", "02-01"),
            trend("餐饮", "2026-01-30", "2026-02-01", TrendGranularity.DAY).map { it.label },
        )
    }

    @Test
    fun `小时粒度按 date_time 的小时分组 且只算区间内那一天`() {
        manager.dao.insertTransaction(tx(amount = 20.0, date = "2026-01-15", hour = "09"))
        manager.dao.insertTransaction(tx(amount = 30.0, date = "2026-01-15", hour = "21"))
        manager.dao.insertTransaction(tx(amount = 99.0, date = "2026-01-16", hour = "09"))

        val buckets = trend("餐饮", "2026-01-15", "2026-01-15", TrendGranularity.HOUR)

        assertEquals(24, buckets.size)
        assertEquals("09 点", 20.0, buckets[9].expense, 0.001)
        assertEquals("21 点", 30.0, buckets[21].expense, 0.001)
        assertEquals("另一天的同样的 09 点不算进来", 50.0, buckets.sumOf { it.expense }, 0.001)
        assertEquals("标签是两位小时", "09", buckets[9].label)
    }

    @Test
    fun `退款负额抵扣支出 收入单独一列不进支出`() {
        manager.dao.insertTransaction(tx(amount = 100.0, date = "2026-01-10"))
        // 退款行挂在二级分类上：它仍算这一级分类的支出抵扣
        manager.dao.insertTransaction(tx(amount = -30.0, date = "2026-01-10", category = "外卖"))
        // 收入也归在同一分类下：它只进 income 列，不该虚增支出
        manager.dao.insertTransaction(tx(type = 1, amount = 500.0, date = "2026-01-10", category = "餐饮"))

        val buckets = trend("餐饮", "2026-01-10", "2026-01-10", TrendGranularity.DAY)

        assertEquals("单点区间只有 1 桶", 1, buckets.size)
        assertEquals("100 - 30，收入不参与", 70.0, buckets.single().expense, 0.001)
        assertEquals("收入单独一列", 500.0, buckets.single().income, 0.001)
        assertEquals("三笔都算笔数", 3, buckets.single().count)
    }

    @Test
    fun `区间反了或分类为空给空列表 不猜区间`() {
        manager.dao.insertTransaction(tx(amount = 10.0, date = "2026-01-15"))

        assertTrue(trend("餐饮", "2026-02-01", "2026-01-01", TrendGranularity.DAY).isEmpty())
        assertTrue(trend("", "2026-01-01", "2026-01-31", TrendGranularity.DAY).isEmpty())
        assertTrue(trend("餐饮", "不是日期", "2026-01-31", TrendGranularity.DAY).isEmpty())
    }

    @Test
    fun `五档到粒度的映射与主图分桶同构`() {
        assertEquals(TrendGranularity.HOUR, TrendGranularity.ofPeriod(FinancePeriod.DAY))
        assertEquals(TrendGranularity.DAY, TrendGranularity.ofPeriod(FinancePeriod.WEEK))
        assertEquals(TrendGranularity.DAY, TrendGranularity.ofPeriod(FinancePeriod.MONTH))
        assertEquals(TrendGranularity.MONTH, TrendGranularity.ofPeriod(FinancePeriod.YEAR))
        assertEquals(TrendGranularity.YEAR, TrendGranularity.ofPeriod(FinancePeriod.ALL))
        assertEquals("缓存键里带的是 key 不是枚举名", "day", TrendGranularity.DAY.key)
        assertEquals(TrendGranularity.MONTH, TrendGranularity.ofKey("month"))
        assertEquals(null, TrendGranularity.ofKey("week"))
    }
}
