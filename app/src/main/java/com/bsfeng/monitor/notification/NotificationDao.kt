package com.bsfeng.monitor.notification

import android.content.ContentValues
import com.bsfeng.monitor.data.DatabaseHelper

/**
 * 通知正文表的数据访问对象。
 *
 * 与 [com.bsfeng.monitor.record.RecordStore] 同为 ContentValues / rawQuery 风格：本表是
 * v10 新增的旁路数据（正文不上报，元信息才进 records），不引入 ORM。
 *
 * 时间口径统一为**含两端** `fromMs <= ts <= toMs`，与 RecordStore.queryByDate 一致，
 * 避免"统计页 3 条、列表页 2 条"这类边界口径漂移。
 */
class NotificationDao(private val db: DatabaseHelper) {

    private companion object {
        /** 显式列名：表结构以后可能加列，读路径写死列表可让新列不参与解析、也不打乱列序。 */
        const val COLUMNS =
            "id, key, pkg, app_name, title, text, category, ongoing, ts, removed_at"
        val TABLE = DatabaseHelper.TABLE_NOTIFICATIONS
    }

    /**
     * 插入一条通知。
     *
     * @return 新行的自增 id；失败返回 -1（调用方只在需要回填日志时用得到，不抛异常——
     * 采集链路是通知监听回调，抛出去只会被系统吞掉，还不如让上一条通知照常落库）。
     */
    fun insert(entry: NewNotification): Long {
        val cv = ContentValues().apply {
            put("key", entry.key)
            put("pkg", entry.pkg)
            put("app_name", entry.appName)
            put("title", entry.title)
            put("text", entry.text)
            put("category", entry.category)
            put("ongoing", if (entry.ongoing) 1 else 0)
            put("ts", entry.ts)
        }
        return db.writableDatabase.insert(TABLE, null, cv)
    }

    /**
     * 标记某条通知已被清除（移除）。
     *
     * 只写 `removed_at`，不动正文：清除事件只带 key，正文在插入时已经落好；
     * 也**只标记还没被清除的行**（`removed_at IS NULL`）——同一条通知的取消回调可能重复到达，
     * 保留第一次的清除时刻才能算准"这条通知显示了多久"。
     */
    fun markRemoved(key: String, atMs: Long) {
        val cv = ContentValues().apply { put("removed_at", atMs) }
        db.writableDatabase.update(TABLE, cv, "key = ? AND removed_at IS NULL", arrayOf(key))
    }

    /**
     * 一页通知（时间倒序），供通知列表按页取。
     *
     * 用 **(ts, id) 复合游标**而不是 OFFSET：同一毫秒可能连写多条（同一次 notif 更新、
     * 或系统批量补发），只按 ts 断页会把并列的几条漏在页缝里（`ts < ?` 直接跳过它们），
     * 按 `ts <= ?` 又会把上一页最后一条重复吐出来。这里与 RecordStore.queryPageBefore 同口径：
     * 断点条件 `ts < ? OR (ts = ? AND id < ?)`，扫描范围恒为"命中这一页的行"。
     *
     * @param limit 页大小；<= 0 返回空列表
     * @param beforeTs 上一页最后一条的 ts；与 [beforeId] 同时为 null 表示第一页
     * @param beforeId 上一页最后一条的 id；与 [beforeTs] 一起构成复合游标
     */
    fun queryPage(limit: Int, beforeTs: Long?, beforeId: Long?): List<NotificationEntry> {
        if (limit <= 0) return emptyList()
        val args = mutableListOf<String>()
        val sql = buildString {
            append("SELECT ").append(COLUMNS).append(" FROM ").append(TABLE)
            if (beforeTs != null && beforeId != null) {
                append(" WHERE ts < ? OR (ts = ? AND id < ?)")
                args += beforeTs.toString()
                args += beforeTs.toString()
                args += beforeId.toString()
            }
            append(" ORDER BY ts DESC, id DESC LIMIT ?")
            args += limit.toString()
        }
        return db.readableDatabase.rawQuery(sql, args.toTypedArray()).use { cursor ->
            val iId = cursor.getColumnIndexOrThrow("id")
            val iKey = cursor.getColumnIndexOrThrow("key")
            val iPkg = cursor.getColumnIndexOrThrow("pkg")
            val iAppName = cursor.getColumnIndexOrThrow("app_name")
            val iTitle = cursor.getColumnIndexOrThrow("title")
            val iText = cursor.getColumnIndexOrThrow("text")
            val iCategory = cursor.getColumnIndexOrThrow("category")
            val iOngoing = cursor.getColumnIndexOrThrow("ongoing")
            val iTs = cursor.getColumnIndexOrThrow("ts")
            val iRemovedAt = cursor.getColumnIndexOrThrow("removed_at")
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        NotificationEntry(
                            id = cursor.getLong(iId),
                            key = cursor.getString(iKey) ?: "",
                            pkg = cursor.getString(iPkg) ?: "",
                            appName = cursor.getString(iAppName) ?: "",
                            title = cursor.getString(iTitle) ?: "",
                            text = cursor.getString(iText) ?: "",
                            category = cursor.getString(iCategory) ?: "",
                            ongoing = cursor.getInt(iOngoing) != 0,
                            ts = cursor.getLong(iTs),
                            // 可空列：null = 还在通知栏，不能被读成 ts=0 的"早已清除"
                            removedAt = if (cursor.isNull(iRemovedAt)) null else cursor.getLong(iRemovedAt),
                        )
                    )
                }
            }
        }
    }

    /**
     * 时间窗内的通知条数（含两端）。
     *
     * 只 COUNT，不把行读回内存：统计页每切一次档位都会问一次，把正文一起拉回来纯属浪费。
     */
    fun countBetween(fromMs: Long, toMs: Long): Int =
        db.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE WHERE ts >= ? AND ts <= ?",
            arrayOf(fromMs.toString(), toMs.toString()),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    /**
     * 时间窗内通知最多的 [limit] 个 App，按条数降序（并列按包名升序，保证分页/快照可复现）。
     *
     * appName 用相关子查询取**该包名最新一条**（ts 倒序、id 兜底同一毫秒），
     * 而不是 GROUP BY 里随便挑一个：SQLite 对裸列取值不保证是哪一行，
     * 应用改名后会一半新名一半旧名（真机统计页出现同名两行就是这么来的）。
     * 子查询走 idx_notifications_pkg_ts，命中行数 = 该 App 的最新一条。
     */
    fun topAppsBetween(fromMs: Long, toMs: Long, limit: Int): List<NotificationAppCount> {
        if (limit <= 0) return emptyList()
        val sql = buildString {
            append("SELECT n.pkg, COUNT(*) AS cnt, ")
            append("(SELECT app_name FROM ").append(TABLE).append(" m WHERE m.pkg = n.pkg ")
            append("ORDER BY m.ts DESC, m.id DESC LIMIT 1) AS app_name ")
            append("FROM ").append(TABLE).append(" n ")
            append("WHERE n.ts >= ? AND n.ts <= ? ")
            append("GROUP BY n.pkg ORDER BY cnt DESC, n.pkg ASC LIMIT ?")
        }
        return db.readableDatabase.rawQuery(
            sql,
            arrayOf(fromMs.toString(), toMs.toString(), limit.toString()),
        ).use { cursor ->
            val iPkg = cursor.getColumnIndexOrThrow("pkg")
            val iCount = cursor.getColumnIndexOrThrow("cnt")
            val iAppName = cursor.getColumnIndexOrThrow("app_name")
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        NotificationAppCount(
                            pkg = cursor.getString(iPkg) ?: "",
                            appName = cursor.getString(iAppName) ?: "",
                            count = cursor.getInt(iCount),
                        )
                    )
                }
            }
        }
    }

    /**
     * 删除 ts 早于 [beforeMs] 的行（保留期清理，调用方按"保留 N 天"算出 cutOff）。
     *
     * 通知正文含验证码与聊天内容，留得越久泄露面越大，所以这里按时间硬删、不区分是否已上报
     * （正文本就不上报）。@return 实际删除行数（用于日志核对清理是否真的生效）。
     */
    fun deleteOlderThan(beforeMs: Long): Int =
        db.writableDatabase.delete(TABLE, "ts < ?", arrayOf(beforeMs.toString()))

    /** 清空全表（用户主动清空通知记录 / 测试用例隔离）。@return 实际删除行数。 */
    fun deleteAll(): Int = db.writableDatabase.delete(TABLE, null, null)
}

/**
 * 待插入的通知（还没有 id）。
 *
 * 与 [NotificationEntry] 分开：插入时 id 由 SQLite 生成、removedAt 必然为 null，
 * 放在同一个类里就得允许两个永远无意义的字段存在，调用方容易被误导。
 */
data class NewNotification(
    val key: String, val pkg: String, val appName: String,
    val title: String, val text: String, val category: String,
    val ongoing: Boolean, val ts: Long,
)
