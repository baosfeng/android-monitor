package com.bsfeng.monitor.finance

// 纯 JVM：订单折叠 / 净额 / 组键。Robolectric 侧的 DAO 与迁移见 FinanceDaoTest / FinanceDatabaseMigrationTest。

import com.bsfeng.monitor.finance.model.Transaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionGroupingTest {

    private fun expense(id: Long, amount: Double, date: String, groupKey: String = "") = Transaction(
        id = id,
        type = 0,
        categoryName = "餐饮",
        amount = amount,
        date = date,
        dateTime = "$date 12:00:00",
        groupKey = groupKey,
    )

    /** 熊猫导入的退款形态：type=0 + 负数金额 */
    private fun refundEntry(id: Long, amount: Double, date: String, groupKey: String = "") =
        expense(id, -amount, date, groupKey)

    @Test
    fun `空列表折叠为空`() {
        assertTrue(TransactionGrouping.fold(emptyList()).isEmpty())
    }

    @Test
    fun `未分组的每笔各占一行`() {
        val entries = TransactionGrouping.fold(
            listOf(expense(1, 38.0, "2026-11-20"), expense(2, 120.0, "2026-11-19"))
        )
        assertEquals(2, entries.size)
        assertFalse(entries[0].isGroup)
        assertEquals(1, entries[0].totalCount)
        assertEquals(-38.0, entries[0].netAmount, 0.001)
    }

    @Test
    fun `同组多笔折叠成一行且净额扣掉退款`() {
        val key = "g-test-1"
        // 输入按 date_time DESC：退款在后（11-20）在前排，支出原单在 11-18
        val entries = TransactionGrouping.fold(
            listOf(
                refundEntry(1, 30.0, "2026-11-20", key),
                expense(2, 100.0, "2026-11-18", key),
            )
        )
        assertEquals(1, entries.size)
        val row = entries[0]
        assertTrue(row.isGroup)
        assertEquals(2, row.totalCount)
        assertEquals(2, row.members.size)
        // 代表行 = 组内**最早**那笔（订单起点）：退款永远晚于原单，不能把退款顶成主行
        assertEquals(2L, row.representative.id)
        assertEquals(-70.0, row.netAmount, 0.001)
        assertEquals("-¥70.00", row.net.text)
        assertEquals(-1, row.net.direction)
    }

    @Test
    fun `跨月组只数本屏成员但徽标显示整组笔数`() {
        val key = "g-cross"
        val entries = TransactionGrouping.fold(
            listOf(refundEntry(3, 30.0, "2026-11-05", key)), // 本月只有退款这一笔（负数支出）
            mapOf(key to 2),
        )
        assertEquals(1, entries.size)
        assertEquals(2, entries[0].totalCount)
        assertEquals(1, entries[0].members.size)
        // 本月净额 = 退款 +30，不是整组的 -70 —— 否则与当月统计对不上
        assertEquals(30.0, entries[0].netAmount, 0.001)
        assertEquals(1, entries[0].net.direction)
    }

    @Test
    fun `收入与支出混在一组时净额按方向合计`() {
        val key = "g-mix"
        val entries = TransactionGrouping.fold(
            listOf(
                expense(1, 50.0, "2026-11-10", key),
                Transaction(id = 2, type = 1, amount = 80.0, date = "2026-11-10", groupKey = key),
            )
        )
        assertEquals(30.0, entries[0].netAmount, 0.001)
        assertEquals("+¥30.00", entries[0].net.text)
    }

    @Test
    fun `净额为零时用中性文本`() {
        val net = TransactionGrouping.netAmountOf(0.0)
        assertEquals("¥0.00", net.text)
        assertEquals(0, net.direction)
        // 浮点误差不能把它算成支出
        assertEquals(0, TransactionGrouping.netAmountOf(0.1 + 0.2 - 0.3).direction)
    }

    @Test
    fun `组键连续生成不重复且不依赖成员 id`() {
        val a = TransactionGrouping.newGroupKey(seed = 1_700_000_000_000, random = 7)
        val b = TransactionGrouping.newGroupKey(seed = 1_700_000_000_000, random = 8)
        assertNotEquals(a, b)
        assertTrue(a.startsWith("g"))
        assertTrue(b.startsWith("g"))
    }

    @Test
    fun `groupKeysOf 只留非空且去重`() {
        val keys = TransactionGrouping.groupKeysOf(
            listOf(
                expense(1, 1.0, "2026-11-01", "k1"),
                expense(2, 1.0, "2026-11-01", "k1"),
                expense(3, 1.0, "2026-11-01"),
            )
        )
        assertEquals(listOf("k1"), keys)
    }
}
