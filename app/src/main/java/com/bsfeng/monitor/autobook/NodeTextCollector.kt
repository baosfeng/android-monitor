package com.bsfeng.monitor.autobook

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 无障碍节点文本收集器（Android 侧）。
 *
 * 只负责「把一屏节点树读成 [NodeText] 列表」，分行与解析分别由
 * [PageLines] 和 [AutoBookParser] 完成 —— 后两者是纯 Kotlin，可被 JVM 单测直接覆盖。
 *
 * 线程约束：必须在无障碍服务主线程调用（AccessibilityNodeInfo 不可跨线程）。
 */
object NodeTextCollector {

    private const val TAG = "AutoBook"

    /** 单次最多遍历的节点数：支付详情页通常 100~300 个节点，600 足够且不会拖慢主线程 */
    const val MAX_NODES = 600

    /**
     * 单次收集的耗时上限：主线程上最多花这么久。
     *
     * **这是 ANR 防线，不是性能优化**。真机 ANR（2026-12-01 20:26）的主线程栈就停在这里：
     * node.getChild(index) 每次都是一次跨进程调用（AccessibilityInteractionClient 里
     * 等锁最长 5 秒），600 个节点的树因此能把主线程钉住十几秒 —— 而主线程同时还要分发
     * 系统广播与触摸事件，超时 8 秒即 ANR。到点就带着已有的文本返回：少几个节点只影响
     * 字段识别率，卡死整机更糟。
     */
    const val BUDGET_MS = 800L

    /**
     * 收集一屏的文本节点（去重 + 限制节点数）。
     *
     * @param root 无障碍根节点；调用方负责回收 root 本身
     * @param ignoreBounds 是否忽略节点的屏幕坐标，默认 false。
     *   ⚠️ **只在诊断时传 true**：部分 App（真机实测微信）会把第三方无障碍服务看到的节点
     *   标记为不可见并把 bounds 归零，此时正常收集会得到空列表。忽略坐标能区分
     *   「树还在、只是被标记不可见」和「树被系统裁掉了」—— 这两种情况的应对完全不同，
     *   详见 docs/记账/微信支付页识别调研.md 的「待真机验证的实验清单」。
     *   忽略坐标后所有节点坐标为 (0,0)，**不能**用于分行解析，只能用来排查。
     */
    fun collect(
        root: AccessibilityNodeInfo?,
        ignoreBounds: Boolean = false,
        budgetMs: Long = BUDGET_MS,
    ): List<NodeText> {
        if (root == null) return emptyList()

        val deadline = System.currentTimeMillis() + budgetMs
        val result = ArrayList<NodeText>(64)
        val seen = HashSet<String>(64)
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        val borrowed = ArrayList<AccessibilityNodeInfo>(64)
        val rect = Rect()

        pending.addLast(root)
        var visited = 0

        var truncated = false
        while (pending.isNotEmpty() && visited < MAX_NODES) {
            // 时间到就收工：每个 getChild 都可能阻塞到 5 秒，节点数上限挡不住跨进程的慢
            if (System.currentTimeMillis() > deadline) {
                truncated = true
                break
            }
            val node = pending.removeLast()
            visited++

            val label = node.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
                ?: node.contentDescription?.toString()?.trim().takeUnless { it.isNullOrEmpty() }

            if (label != null && seen.add(label)) {
                runCatching {
                    node.getBoundsInScreen(rect)
                    if (ignoreBounds || (rect.width() > 0 && rect.height() > 0)) {
                        result.add(NodeText(label, rect.left, rect.top))
                    }
                }
            }

            val childCount = node.childCount
            for (index in 0 until childCount) {
                // 预算在子节点循环里也要检查：一屏 300 个子节点的单次 getChild 累积同样能超
                if (System.currentTimeMillis() > deadline) {
                    truncated = true
                    break
                }
                val child = node.getChild(index) ?: continue
                borrowed.add(child)
                pending.addLast(child)
            }
            if (truncated) break
        }
        if (truncated) {
            Log.d(TAG, "节点收集超预算（${budgetMs}ms）：已读 $visited 个节点，按已有文本返回")
        }

        // getChild 返回的是新实例，必须显式回收，否则每屏泄漏数百个节点
        for (node in borrowed) {
            runCatching { node.recycle() }
        }
        return result
    }

    /** 一步到位：根节点 → 视觉行文本 */
    fun collectLines(root: AccessibilityNodeInfo?): List<String> =
        PageLines.toLines(collect(root))
}
