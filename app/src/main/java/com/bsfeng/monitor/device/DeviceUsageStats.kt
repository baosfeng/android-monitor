package com.bsfeng.monitor.device

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType

/**
 * 一个 App 在窗口内的前台时长（毫秒）。
 *
 * [durationMs] 是同包名多段 session 之和；息屏 / 进程冻结的断层在采集侧
 * （`UsageTracker.GAP_THRESHOLD_MS`）已经切掉，这里不再二次处理。
 */
data class AppUsage(val packageName: String, val appName: String, val durationMs: Long)

/**
 * 一个 App 的分应用流量：移动与 WiFi 分开统计、不互相抵减。
 *
 * 不落库——系统自己保留流量历史，落库只多一份会过期的副本。由流量读取侧填充。
 */
data class AppTraffic(val packageName: String, val appName: String, val mobileBytes: Long, val wifiBytes: Long) {
    val totalBytes: Long get() = mobileBytes + wifiBytes
}

/**
 * 应用时长排行（纯函数，无 Android 依赖，可直接 JVM 单测）。
 *
 * 为什么在内存里聚合而不是下推 SQL：排行需要「appName 取该包名出现次数最多的 label」
 * 与「同值按包名升序」的稳定并列序，SQL 要么上窗口函数、要么回表再算一遍；
 * 一次查询回来直接聚合同样省事，且便于对拍。
 */
object DeviceUsageStats {

    /**
     * 按包名归并 [RecordType.APP_USAGE]，按 [durationMs] 降序返回前 [limit] 个。
     *
     * 并列（时长相等的 App）按 [AppUsage.packageName] 升序，保证同一份数据每次输出一致。
     * 缺 `detail["package_name"]` 的记录无法归属到 App，跳过——它们仍计入 [totalUsageMs]，
     * 因此排行各行之和可能小于总量。`limit <= 0` 返回空列表。
     */
    fun rankUsage(records: List<Record>, limit: Int = 8): List<AppUsage> {
        if (limit <= 0) return emptyList()
        val durationByPackage = LinkedHashMap<String, Long>()
        val labelsByPackage = HashMap<String, LinkedHashMap<String, Int>>()
        // 先按时间序（同刻按 id）过一遍：label 众数并列时先出现的胜出，
        // 于是 appName 与调用方传入顺序无关。
        records.asSequence()
            .filter { it.type == RecordType.APP_USAGE }
            .sortedWith(compareBy({ it.timestamp }, { it.id }))
            .forEach { record ->
                val pkg = record.packageName() ?: return@forEach
                durationByPackage[pkg] = (durationByPackage[pkg] ?: 0L) + (record.duration ?: 0L)
                val labels = labelsByPackage.getOrPut(pkg) { LinkedHashMap() }
                labels[record.label] = (labels[record.label] ?: 0) + 1
            }
        return durationByPackage.map { (pkg, ms) ->
            AppUsage(pkg, appNameOf(pkg, labelsByPackage[pkg]), ms)
        }
            .sortedWith(compareByDescending<AppUsage> { it.durationMs }.thenBy { it.packageName })
            .take(limit)
    }

    /** 全部 [RecordType.APP_USAGE] 的 duration 之和（毫秒）；含缺包名的记录，它们是真实前台时间。 */
    fun totalUsageMs(records: List<Record>): Long =
        records.filter { it.type == RecordType.APP_USAGE }.sumOf { it.duration ?: 0L }

    /** 应用名取该包名出现次数最多的 label；并列取时间序先出现的；label 为空时回落到包名。 */
    private fun appNameOf(pkg: String, labels: Map<String, Int>?): String =
        labels?.entries?.maxByOrNull { it.value }?.key?.takeIf { it.isNotBlank() } ?: pkg

    private fun Record.packageName(): String? =
        detail?.get("package_name")?.trim()?.takeIf { it.isNotEmpty() }
}
