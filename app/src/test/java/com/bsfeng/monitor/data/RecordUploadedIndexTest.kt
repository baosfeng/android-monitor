package com.bsfeng.monitor.data

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 待传队列索引的回归守卫。
 *
 * 回归自第三轮审视 P2-3：`EventReporter.pendingCount()` 每拍心跳跑一次
 * `COUNT(*) WHERE uploaded = 0`，而 `uploaded` 没有索引 —— 真机 1.7 万行时是整表扫。
 * 索引一旦被删（或 onCreate 忘了建），下面的执行计划断言会红。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RecordUploadedIndexTest {

    @Test
    fun `待传计数命中 uploaded 索引`() {
        val db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication()).readableDatabase

        val indexes = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='index' AND tbl_name='records'",
            null,
        ).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
        assertTrue("records 缺待传索引，实际：$indexes", indexes.contains("idx_records_uploaded_ts"))

        val plan = StringBuilder()
        db.rawQuery(
            "EXPLAIN QUERY PLAN SELECT COUNT(*) FROM records WHERE uploaded IS NULL OR uploaded = 0",
            null,
        ).use { c ->
            while (c.moveToNext()) plan.append(c.getString(c.columnCount - 1)).append(' ')
        }
        assertTrue("待传计数应走索引，实际计划：$plan", plan.contains("idx_records_uploaded_ts"))
    }
}
