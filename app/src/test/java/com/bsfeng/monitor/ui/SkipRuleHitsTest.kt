package com.bsfeng.monitor.ui

import android.content.Context
import com.bsfeng.monitor.data.DatabaseHelper
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.RecordAggregates
import com.bsfeng.monitor.record.RecordStore
import com.bsfeng.monitor.ui.live.DAY_MS
import com.bsfeng.monitor.ui.live.startOfDay
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 「累计命中」三个数字的口径锁定。
 *
 * 回归自第三轮审视 P2-5：旧实现 `queryByTypeAndAction(…, 0L, now)` 从 epoch 0 拉全表并把
 * 每条 Record（含 detail JSON）实体化，只为拿 total / today / 近 7 天分桶。改成 SQL 计数后，
 * 桶边界（近 7 天含今天、末桶到今天结束）与「全量含安装以来」这两个口径必须一字不差。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SkipRuleHitsTest {

    private lateinit var store: RecordStore
    private lateinit var aggregates: RecordAggregates

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        val helper = DatabaseHelper(context)
        helper.writableDatabase.delete("records", null, null)
        store = RecordStore(helper)
        aggregates = RecordAggregates(helper)
    }

    @Test
    fun `累计命中与近七天分桶只数 AD_SKIPPED`() {
        val now = 1_800_000_000_000L
        val todayStart = startOfDay(now)
        // 今天 2 条、昨天 1 条、6 天前 1 条、8 天前 1 条（最后这条只进 total，不进 7 天桶）
        insert("t-1", todayStart + 1_000L)
        insert("t-2", now - 60_000L)
        insert("y-1", todayStart - 1_000L)
        insert("d6-1", todayStart - 6 * DAY_MS + 1_000L)
        insert("d8-1", todayStart - 8 * DAY_MS + 1_000L)
        // 同类型不同 action 不该被计入
        store.insert(Record(id = "other", type = RecordType.SCREEN, action = "SHOWN", timestamp = now, label = "x"))

        val hits = loadSkipHits(store, aggregates, now)

        assertEquals("累计命中含安装以来全部 AD_SKIPPED", 5, hits.total)
        assertEquals("今日命中", 2, hits.today)
        // 索引 0 = 6 天前 … 索引 5 = 昨天，索引 6 = 今天；8 天前那条不进桶
        assertEquals(listOf(1f, 0f, 0f, 0f, 0f, 1f, 2f), hits.daily7)
    }

    private fun insert(id: String, ts: Long) {
        store.insert(Record(id = id, type = RecordType.SCREEN, action = "AD_SKIPPED", timestamp = ts, label = "测试应用"))
    }
}
