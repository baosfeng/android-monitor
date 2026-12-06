package com.bsfeng.monitor.device

import android.content.Context
import android.util.Log
import com.bsfeng.monitor.util.AppUtils

private const val TAG = "TrafficPackageResolver"

/**
 * uid → 包名 → 应用显示名。
 *
 * 流量是系统按 **uid** 统计的，报表要按**应用**展示，两者的桥只有 [android.content.pm.PackageManager]。
 * 查不到包名的 uid（系统服务、已卸载应用、共享 uid 的成员）**直接跳过**：它们没有可展示的名字，
 * 硬塞一个「未知」只会让排行里多一堆看不懂的行。
 */
class TrafficPackageResolver(private val context: Context) {

    /**
     * uid → 字节数 换成 包名 → 字节数。
     *
     * 返回按流量降序（同量按包名），排行页可直接取头部；查不到包名的 uid 不出现。
     * 与读取层一致，本函数不抛：映射失败只是少几行，不该让整页失败。
     */
    fun resolve(uidBytes: Map<Int, Long>): Map<String, Long> {
        val byPackage = LinkedHashMap<String, Long>(uidBytes.size)
        uidBytes.forEach { (uid, bytes) ->
            val packageName = primaryPackage(packagesOf(uid)) ?: return@forEach
            byPackage[packageName] = (byPackage[packageName] ?: 0L) + bytes
        }
        return byPackage.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .associate { it.key to it.value }
    }

    /**
     * 包名 → 应用显示名，查不到时回落包名本身。
     *
     * 复用 [AppUtils.getAppName] 而不是自己再查一次：它与前台轮询是同一条路径，带 64 条 LRU 缓存
     * （一张报表要映射上百个 uid，没有缓存就是上百次跨进程查询），名字失效时机（安装 / 卸载 / 替换）
     * 也已由 RecordReceiver 统一清理。自带缓存是这里唯一不该重复实现的部分。
     */
    fun appNameOf(packageName: String): String = AppUtils.getAppName(packageName)

    private fun packagesOf(uid: Int): List<String>? = try {
        context.packageManager.getPackagesForUid(uid)?.toList()
    } catch (e: Exception) {
        // 包可见性 / 厂商裁剪：拿不到就当这个 uid 没有包名，不阻断整张表
        Log.w(TAG, "getPackagesForUid 失败：uid=$uid err=" + e.javaClass.simpleName)
        null
    }
}

/**
 * 一个 uid 对应多个包时（共享 uid，如 GMS / 系统组件）取字典序首包。
 *
 * 为什么只记一次：把同一份字节加到每个包（或给每个包都记全额）会让排行总量虚高，
 * 而「这份字节到底属于哪个包」系统层面已无法区分；取首包至少保证总和与 uid 口径一致、
 * 且结果可复现（[android.content.pm.PackageManager.getPackagesForUid] 不保证顺序）。
 */
internal fun primaryPackage(packages: List<String>?): String? =
    packages?.sorted()?.firstOrNull { it.isNotBlank() }
