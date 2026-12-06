package com.bsfeng.monitor.record

import android.content.Context
import com.bsfeng.monitor.data.DatabaseHelper
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 回归自第三轮审视 P2-4：30 天档每 15s 用 queryByDate 把整月记录（含 detail JSON）读回内存再排序，
 * 而界面只用 take(loadedCount) 的前几页。改用 keyset 分页后，这里钉住三条口径：
 * 分 3 页取完 100 条无重复无遗漏、时间倒序、早于窗口下界的行不进页。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RecordStorePagingTest {

    private lateinit var helper: DatabaseHelper
    private lateinit var store: RecordStore

    private val base = 1_700_000_000_000L

    /**
     * 每条共享一个毫秒的条数。
     *
     * 取 3 而不是 2：页大小 34 与「每毫秒 2 条」的最大公约数是 2，页边界永远落在组末，
     * 恰好掩盖「只按 timestamp 断页」的漏行 bug；3 条一组才能让边界落在组中间。
     */
    private val TIES_PER_MS = 3

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        helper = DatabaseHelper(context)
        // 测试库与其它用例共用 monitor.db：先清空，避免上一条用例的残留混进页里
        helper.writableDatabase.delete("records", null, null)
        store = RecordStore(helper)
    }

    private fun insertScreen(index: Int, timestamp: Long = base + index / TIES_PER_MS) {
        store.insert(
            Record(
                id = "page-" + index.toString().padStart(3, '0'),
                type = RecordType.SCREEN,
                action = "UNLOCKED",
                timestamp = timestamp,
                label = "屏幕",
            )
        )
    }

    @Test
    fun `分页取 3 页后无重复无遗漏且时间倒序`() {
        val inserted = (0 until 100).map { index ->
            // 多条共用一个毫秒：一次屏幕变化会连写 SCREEN / APP_USAGE 等多条，
            // 只按 timestamp 断页会把并列的那几条漏在页缝里
            insertScreen(index)
            "page-" + index.toString().padStart(3, '0')
        }

        val pages = mutableListOf<List<Record>>()
        var cursor: RecordPageCursor? = null
        repeat(3) {
            val page = store.queryPageBefore(
                endInclusive = base + 1_000,
                limit = 34,
                floorInclusive = base,
                after = cursor,
            )
            pages += page
            cursor = page.lastOrNull()?.let { RecordPageCursor(it.timestamp, it.id) }
        }

        assertEquals("三页行数", listOf(34, 34, 32), pages.map { it.size })
        val rows = pages.flatten()
        val ids = rows.map { it.id }
        assertEquals("无重复", 100, ids.toSet().size)
        assertEquals("无遗漏", inserted.toSet(), ids.toSet())
        assertEquals("按时间倒序（并列时按 id 倒序）", inserted.sortedDescending(), ids)
        val timestamps = rows.map { it.timestamp }
        assertEquals("时间戳单调不增", timestamps.sortedDescending(), timestamps)
    }

    @Test
    fun `早于窗口下界的记录不进页`() {
        repeat(3) { insertScreen(it) }
        // 窗口外（更早）的 5 条：翻页不能把它们带出来
        repeat(5) { insertScreen(100 + it, timestamp = base - 10_000L) }

        val page = store.queryPageBefore(
            endInclusive = base + 1_000,
            limit = 10,
            floorInclusive = base,
        )

        assertEquals("只要窗口内的 3 条", 3, page.size)
        assertEquals(listOf("page-002", "page-001", "page-000"), page.map { it.id })
    }

    @Test
    fun `action 过滤与结束边界都按参数生效`() {
        insertScreen(0)
        insertScreen(1)
        store.insert(
            Record(
                id = "other-action",
                type = RecordType.SCREEN,
                action = "OFF",
                timestamp = base + 1,
                label = "屏幕",
            )
        )

        val unlocked = store.queryPageBefore(
            endInclusive = base + 1_000,
            limit = 10,
            action = "UNLOCKED",
        )

        assertEquals("只回 action 命中的两行", 2, unlocked.size)
        // 终点含：timestamp == endInclusive 的两条（并列毫秒）必须都在这一页里
        val atBoundary = store.queryPageBefore(endInclusive = base, limit = 10)
        assertEquals(listOf("page-001", "page-000"), atBoundary.map { it.id })
    }
}
