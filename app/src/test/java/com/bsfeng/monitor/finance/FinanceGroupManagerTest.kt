package com.bsfeng.monitor.finance

// Robolectric（真库）：订单组合并 / 取消合并 / 解散时机 —— 合并只写组键，不碰金额、账户与余额。

import android.content.Context
import com.bsfeng.monitor.finance.model.Transaction
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FinanceGroupManagerTest {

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

    private fun expense(amount: Double, date: String) = Transaction(
        type = 0, categoryName = "餐饮", amount = amount,
        accountName = "支付宝", date = date, dateTime = "$date 12:00:00",
    )

    @Test
    fun `合并两笔只改组键且账户余额不变`() = runBlocking {
        manager.ensureInitialized()
        val a = manager.addTransaction(expense(100.0, "2026-11-20"))
        val b = manager.addTransaction(expense(30.0, "2026-11-18"))
        val balanceBefore = manager.getAccountByName("支付宝")!!.balance

        val key = manager.mergeTransactions(listOf(a, b))
        assertNotNull("两笔应能合并", key)

        val members = manager.getGroupMembers(key!!)
        assertEquals(2, members.size)
        assertEquals(listOf(b, a), members.map { it.id }) // 按发生时间升序
        assertEquals(100.0, members.first { it.id == a }.amount, 0.001)
        assertEquals(30.0, members.first { it.id == b }.amount, 0.001)
        assertEquals(
            "合并不得改动账户余额",
            balanceBefore,
            manager.getAccountByName("支付宝")!!.balance,
            0.001,
        )
    }

    @Test
    fun `不足两笔不建组`() = runBlocking {
        manager.ensureInitialized()
        val a = manager.addTransaction(expense(100.0, "2026-11-20"))
        assertNull(manager.mergeTransactions(listOf(a)))
        assertNull(manager.mergeTransactions(emptyList()))
        assertEquals("单笔不应被写组键", "", manager.getTransactionById(a)!!.groupKey)
    }

    @Test
    fun `取消合并把当前这笔移出且剩一笔时一并解散`() = runBlocking {
        manager.ensureInitialized()
        val a = manager.addTransaction(expense(100.0, "2026-11-20"))
        val b = manager.addTransaction(expense(30.0, "2026-11-18"))
        val c = manager.addTransaction(expense(20.0, "2026-11-17"))
        val key = manager.mergeTransactions(listOf(a, b, c))!!

        assertTrue(manager.unmergeTransaction(a))
        assertEquals("", manager.getTransactionById(a)!!.groupKey)
        assertEquals("组内还剩两笔，保持合并", key, manager.getTransactionById(b)!!.groupKey)

        // 再移出一笔 → 只剩 b，单人组应自动解散
        assertTrue(manager.unmergeTransaction(c))
        assertEquals("", manager.getTransactionById(b)!!.groupKey)
    }

    @Test
    fun `未分组的一笔取消合并返回 false`() = runBlocking {
        manager.ensureInitialized()
        val a = manager.addTransaction(expense(10.0, "2026-11-20"))
        assertFalse(manager.unmergeTransaction(a))
    }

    @Test
    fun `删除组内一笔后剩一笔自动解散`() = runBlocking {
        manager.ensureInitialized()
        val a = manager.addTransaction(expense(100.0, "2026-11-20"))
        val b = manager.addTransaction(expense(30.0, "2026-11-18"))
        val key = manager.mergeTransactions(listOf(a, b))!!

        manager.deleteTransaction(a)
        assertEquals("组里只剩一笔，应清空组键", "", manager.getTransactionById(b)!!.groupKey)
        assertTrue(manager.countGroupMembers(listOf(key)).isEmpty())
    }

    @Test
    fun `从两个已有组各取一笔合并后旧组残留自动解散`() = runBlocking {
        manager.ensureInitialized()
        val a = manager.addTransaction(expense(100.0, "2026-11-20"))
        val b = manager.addTransaction(expense(30.0, "2026-11-18"))
        val c = manager.addTransaction(expense(20.0, "2026-11-17"))
        manager.mergeTransactions(listOf(a, b)) // 组 1 = {a, b}

        // 只选 a 和 c：b 留在旧组变成单人组，必须自动解散
        val newKey = manager.mergeTransactions(listOf(a, c))!!
        assertEquals(newKey, manager.getTransactionById(a)!!.groupKey)
        assertEquals(newKey, manager.getTransactionById(c)!!.groupKey)
        assertEquals("旧组剩一笔应解散", "", manager.getTransactionById(b)!!.groupKey)
    }

    @Test
    fun `组笔数含其他月份`() = runBlocking {
        manager.ensureInitialized()
        val a = manager.addTransaction(expense(100.0, "2026-10-20"))
        val b = manager.addTransaction(expense(-30.0, "2026-11-18"))
        val key = manager.mergeTransactions(listOf(a, b))!!

        val counts = manager.countGroupMembers(listOf(key))
        assertEquals(2, counts[key])
    }
}
