package com.bsfeng.monitor.device

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import android.util.Log
import com.bsfeng.monitor.util.SpecialAccessState

private const val TAG = "NetworkTrafficReader"

/** 一个 uid 在窗口内的原始流量（尚未映射到包名）。移动与 WiFi 分开记，不互相抵减。 */
data class RawTraffic(val uid: Int, val mobileBytes: Long, val wifiBytes: Long)

/**
 * 按 uid 读取时间窗内的移动 / WiFi 流量（[NetworkStatsManager.querySummary]）。
 *
 * **为什么要它**：设备使用页要回答「谁在跑流量」，而系统本身已经在 [NetworkStatsManager] 里
 * 按 uid 存了每个网络的历史累计值 —— 落库只会多一份会过期的副本（见实施计划「不建新表」）。
 *
 * **口径**：`rxBytes + txBytes`；移动与 WiFi 各查一次、分开相加，不是「WiFi 优先」也不是取最大值。
 * `querySummary` 给的是桶内累计值（不是瞬时速率），所以时间窗由调用方按自然日切。
 *
 * **绝不抛**：没有 `PACKAGE_USAGE_STATS`、系统返回 null、`SecurityException`（授权刚被撤销）、
 * 厂商裁剪服务导致的其他异常，一律返回空表 —— 报表缺一块比设备使用页整屏崩更可接受。
 *
 * **线程**：本类不切线程。`querySummary` 是跨进程调用，调用方应在 IO 线程执行（仓库层负责）。
 */
class NetworkTrafficReader(private val context: Context) {

    /**
     * 读 `[startMs, endMs)` 内每个 uid 的流量；无权限 / 无数据返回空表。
     *
     * 返回顺序按 uid 升序：同一份数据多次查询结果可复现；「谁最费流量」的排序留给上层，
     * 不把展示口径埋进采集层。
     */
    fun read(startMs: Long, endMs: Long): List<RawTraffic> {
        // 空窗口 / 反向窗口：系统侧没有意义，调用方传错时返回空而不是让异常穿出去
        if (endMs <= startMs) return emptyList()
        // 先判授权再查询：没有 PACKAGE_USAGE_STATS 时 querySummary 会抛 SecurityException，
        // 而调用方需要的只是「没有数据」这一个结果
        if (!SpecialAccessState.hasUsageAccess(context)) return emptyList()
        val mobile = queryByTransport(NetworkCapabilities.TRANSPORT_CELLULAR, startMs, endMs)
        val wifi = queryByTransport(NetworkCapabilities.TRANSPORT_WIFI, startMs, endMs)
        if (mobile.isEmpty() && wifi.isEmpty()) return emptyList()
        return (mobile.keys + wifi.keys).sorted().map { uid ->
            RawTraffic(uid, mobile[uid] ?: 0L, wifi[uid] ?: 0L)
        }
    }

    /**
     * 单个 transport 的 uid → 字节数。
     *
     * 「系统拿不到服务」「系统返回 null」与「这一类网络确实没有数据」对上层是同一件事：
     * 该列记 0，不因此丢掉另一列（只走了 Wi-Fi 的手机上移动流量必须仍然是 0 而不是整表为空）。
     */
    private fun queryByTransport(transport: Int, startMs: Long, endMs: Long): Map<Int, Long> {
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return emptyMap()
        return try {
            val stats = manager.querySummary(transport, null, startMs, endMs) ?: return emptyMap()
            stats.use { summarizeBuckets(it) }
        } catch (e: SecurityException) {
            // 授权在这一刻被用户撤销（设置页改过）：与「没开权限」同样处理
            Log.w(TAG, "读取流量被拒（无使用情况访问）：transport=$transport")
            emptyMap()
        } catch (e: Exception) {
            // RemoteException / 厂商裁剪服务 / 非法参数：报表缺一块，不能让设备使用页整屏崩
            Log.w(TAG, "读取流量失败：transport=$transport err=" + e.javaClass.simpleName)
            emptyMap()
        }
    }

    /** 遍历桶，摊平成 `[uid, rx+tx]` 行后交给纯函数聚合（聚合口径可 JVM 单测）。 */
    private fun summarizeBuckets(stats: NetworkStats): Map<Int, Long> {
        val bucket = NetworkStats.Bucket()
        val rows = ArrayList<LongArray>(64)
        while (stats.hasNextBucket()) {
            if (!stats.getNextBucket(bucket)) break
            // 负 uid 是系统哨兵值（UID_REMOVED / UID_TETHERING / UID_ALL 的聚合行），不是真实应用；
            // 混进来会和逐 uid 行重复计数
            if (bucket.uid < 0) continue
            rows += longArrayOf(bucket.uid.toLong(), bucket.rxBytes + bucket.txBytes)
        }
        return aggregateBuckets(rows)
    }
}

/**
 * 桶列表 → uid → 字节数。每个元素是 `[uid, bytes]`（bytes 已含 rx+tx），同一 uid 的多桶直接相加。
 *
 * 抽成顶层纯函数的原因：[NetworkStats] 只能在真机 / Robolectric 里造，而「合并、负值钳制」
 * 恰恰是最容易写错的一环，放在 JVM 上直接回放。
 *
 * uid 收成 Int：Linux uid 是 32 位整数，系统给的也是 int。负值桶由调用方过滤，
 * 这里只负责「读不懂的行跳过」。
 */
internal fun aggregateBuckets(buckets: List<LongArray>): Map<Int, Long> {
    val sums = LinkedHashMap<Int, Long>(buckets.size)
    for (row in buckets) {
        if (row.size < 2) continue
        val uid = row[0].toInt()
        // 负字节（计数回滚 / 内核计数器重置）按 0 记：让它抵减已有累计会把整个 App 的流量抹掉
        val bytes = row[1].coerceAtLeast(0L)
        sums[uid] = (sums[uid] ?: 0L) + bytes
    }
    return sums
}
