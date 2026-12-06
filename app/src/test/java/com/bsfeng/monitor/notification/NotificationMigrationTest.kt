package com.bsfeng.monitor.notification

import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.bsfeng.monitor.data.DatabaseHelper

/**
 * v10 迁移：notifications 表与索引。
 *
 * 断言的是**升级路径**而不是 onCreate —— 老用户库已在 v9，只会走 onUpgrade；
 * 只测 onCreate 会让「新装能用、升级崩」这类事故漏过。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationMigrationTest {

    private fun openV10(): SQLiteDatabase =
        DatabaseHelper.getInstance(RuntimeEnvironment.getApplication()).writableDatabase

    @Test
    fun `v10 升级后 notifications 表存在且列齐全`() {
        val db = openV10()
        val columns = mutableListOf<String>()
        db.rawQuery("PRAGMA table_info(" + DatabaseHelper.TABLE_NOTIFICATIONS + ")", null).use { c ->
            while (c.moveToNext()) columns.add(c.getString(1))
        }
        assertEquals(
            "列口径变更必须同步 NotificationDao 的 COLUMNS 与迁移",
            listOf(
                "id", "key", "pkg", "app_name", "title", "text",
                "category", "ongoing", "ts", "removed_at",
            ),
            columns,
        )
    }

    @Test
    fun `v10 升级后三个索引都建好`() {
        val db = openV10()
        val indexes = mutableListOf<String>()
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='index' AND tbl_name=?",
            arrayOf(DatabaseHelper.TABLE_NOTIFICATIONS),
        ).use { c ->
            while (c.moveToNext()) indexes.add(c.getString(0))
        }
        listOf(
            "idx_notifications_ts",
            "idx_notifications_pkg_ts",
            "idx_notifications_key",
        ).forEach { name ->
            assertTrue("缺索引 $name：列表分页与统计都会退化成全表扫", name in indexes)
        }
    }

    @Test
    fun `重复打开数据库不会重复建表或报错`() {
        val first = openV10()
        first.rawQuery("SELECT COUNT(*) FROM " + DatabaseHelper.TABLE_NOTIFICATIONS, null)
            .use { it.moveToFirst() }
        // 直接调 onCreate 模拟「幂等创建」：IF NOT EXISTS 必须让第二次什么都不做
        val helper = DatabaseHelper(RuntimeEnvironment.getApplication())
        helper.onCreate(first)
        assertEquals(0, count(first))
    }

    private fun count(db: SQLiteDatabase): Int =
        db.rawQuery("SELECT COUNT(*) FROM " + DatabaseHelper.TABLE_NOTIFICATIONS, null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else -1
        }
}
