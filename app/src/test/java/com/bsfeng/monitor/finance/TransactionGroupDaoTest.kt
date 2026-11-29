package com.bsfeng.monitor.finance

// Robolectric（真库）：订单组的读写 —— 组键批量写入、按组取成员、整组计数与候选区间。

import android.content.Context
import com.bsfeng.monitor.finance.model.Transaction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TransactionGroupDaoTest {

    private lateinit var context: Context
    private lateinit var dbHelper: FinanceDatabaseHelper
    private lateinit var dao: FinanceDao

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        FinanceDatabaseHelper.resetForTesting()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
        dbHelper = FinanceDatabaseHelper(context)
        dao = FinanceDao(dbHelper)
    }

    @After
    fun tearDown() {
        dbHelper.close()
        context.deleteDatabase(FinanceDatabaseHelper.DATABASE_NAME)
    }

    private fun insert(
        amount: Double,
        date: String,
        time: String = "12:00:00",
        groupKey: String = "",
        type: Int = 0,
    ): Long = dao.insertTransaction(
        Transaction(
            type = type,
            categoryName = "餐饮",
            amount = amount,
            date = date,
            dateTime = "$date $time",
            groupKey = groupKey,
        )
    )

    @Test
    fun `未指定组键时写入空串`() {
        val id = insert(38.0, "2026-11-20")
        assertEquals("", dao.getTransactionById(id)?.groupKey)
    }

    @Test
    fun `updateGroupKey 只改组键不动金额与日期`() {
        val a = insert(100.0, "2026-11-20")
        val b = insert(-30.0, "2026-11-18")
        assertEquals(2, dao.updateGroupKey(listOf(a, b), "g-abc"))

        dao.getTransactionById(a)!!.let {
            assertEquals("g-abc", it.groupKey)
            assertEquals(100.0, it.amount, 0.001)
            assertEquals("2026-11-20", it.date)
        }
        dao.getTransactionById(b)!!.let {
            assertEquals("g-abc", it.groupKey)
            assertEquals(-30.0, it.amount, 0.001)
        }
    }

    @Test
    fun `按组取成员按时间升序且不含别组`() {
        val key = "g-1"
        val late = insert(100.0, "2026-11-20", groupKey = key)
        val early = insert(-30.0, "2026-11-18", groupKey = key)
        insert(9.0, "2026-11-19", groupKey = "g-2")

        val members = dao.findByGroupKey(key)
        assertEquals(listOf(early, late), members.map { it.id })
    }

    @Test
    fun `countByGroupKeys 一次返回每组笔数`() {
        val k1 = "g-1"
        val k2 = "g-2"
        insert(1.0, "2026-11-01", groupKey = k1)
        insert(2.0, "2026-10-01", groupKey = k1) // 跨月也计入整组
        insert(3.0, "2026-11-02", groupKey = k2)
        insert(4.0, "2026-11-03")

        val counts = dao.countByGroupKeys(listOf(k1, k2, "g-missing"))
        assertEquals(2, counts[k1])
        assertEquals(1, counts[k2])
        assertEquals(null, counts["g-missing"])
    }

    @Test
    fun `合并候选按日期过滤且时间倒序`() {
        insert(1.0, "2026-11-20", time = "09:00:00")
        insert(2.0, "2026-11-20", time = "18:00:00")
        insert(3.0, "2026-05-01")

        val rows = dao.getTransactionsSince("2026-11-01")
        assertEquals(2, rows.size)
        assertEquals(2.0, rows[0].amount, 0.001) // 同一天里时间更晚的在前
        assertTrue(rows.all { it.date >= "2026-11-01" })
    }

    @Test
    fun `组键为空时按组查询返回空列表`() {
        insert(1.0, "2026-11-01")
        assertTrue(dao.findByGroupKey("").isEmpty())
    }
}
