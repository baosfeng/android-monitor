package com.bsfeng.monitor.record

import android.content.Context
import com.bsfeng.monitor.data.DatabaseHelper
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * APP_USAGE 合并必须把 `uploaded` 清 0。
 *
 * 回归自第三轮审视 P1-1：合并分支只写 `duration`，一条已被 `markUploaded` 的行
 * 在 5 分钟窗口内继续合并进来的时长永远不会进入下一次上报 —— 服务端只看到首次上传
 * 那一刻的值，本地与远端都无提示。合并即「脏行」，必须重新进待传队列。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RecordStoreMergeUploadTest {

    private lateinit var helper: DatabaseHelper
    private lateinit var store: RecordStore

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        helper = DatabaseHelper(context)
        // 测试库与其它用例共用 monitor.db：先清空，避免上一条用例的残留影响计数
        helper.writableDatabase.delete("records", null, null)
        store = RecordStore(helper)
    }

    @Test
    fun `合并已上传的记录时 uploaded 回退到 0`() {
        val t0 = 1_000_000L
        store.insert(
            Record(
                id = "merge-1",
                type = RecordType.APP_USAGE,
                action = "USAGE",
                timestamp = t0,
                duration = 1_000L,
                label = "微信",
            )
        )
        store.markUploaded(listOf("merge-1"))
        assertTrue("前置：这一行应已被标记为已上传", store.getUnuploaded().isEmpty())

        val merged = store.insertOrMerge(
            Record(
                id = "merge-2",
                type = RecordType.APP_USAGE,
                action = "USAGE",
                timestamp = t0 + 60_000L,
                duration = 2_000L,
                label = "微信",
            )
        )
        assertTrue("5 分钟内的同 App 记录应合并到上一行", merged)

        val pending = store.getUnuploaded()
        assertEquals("合并改变了行内容，必须重新进入待传队列", 1, pending.size)
        assertEquals("合并后的时长", 3_000L, pending.first().duration)
    }
}
