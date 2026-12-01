package com.bsfeng.monitor.skip

import android.view.accessibility.AccessibilityNodeInfo

/**
 * 根节点包名校验：**点之前必须证明这棵树确实是目标 App 的**。
 *
 * ## 为什么需要它（真机事故 2026-12-01 22:29:55）
 *
 * 一次权限弹窗被记成「跳过 权限控制器 开屏广告」，`matched_text="跳过广告"`：
 *
 * - 弹窗里根本没有「跳过广告」这四个字；
 * - 那四个字来自**我们自己的概览页 KPI 卡**（"跳过广告"）。
 *
 * 成因是引擎全程只看「窗口事件的 packageName」，从不看**节点树自己的包名**：
 * 权限弹窗是 `com.android.permissioncontroller` 的窗口，但 `rootInActiveWindow` 在弹窗
 * 覆盖时可能返回底层 Activity（我们自己的）的树。于是：
 * 窗口事件声明 pkg = permissioncontroller（不在全局排除名单里）→ 引擎开始扫描 →
 * 扫到的却是自己 App 的树 → 命中我们自己界面上的「跳过广告」文案 → 真的点了它。
 *
 * ## 口径
 *
 * 树的包名与「窗口事件声明的包名」**不一致就整棵放弃**，不点、不记录。这挡住了
 * 「窗口事件与节点树来自不同 App」的所有变体（弹窗、悬浮窗、输入法、Toast 上的浮层）。
 *
 * 单节点包名可能为空（部分 ROM 不填），这种节点放行、以上下文为准：整体判定已经由根节点做过，
 * 逐节点再严格会让正常 App 的命中全部失效。
 */
internal object RootPackageGuard {

    /** 校验结果：放行，或拒绝（带可读原因，进日志）。 */
    sealed interface Verdict {
        data object Pass : Verdict
        data class Reject(val reason: String) : Verdict
    }

    /**
     * @param expectedPackage 窗口事件声明的包名（引擎当前监控的 App）
     * @param root 即将用于匹配的根节点
     */
    fun check(expectedPackage: String, root: AccessibilityNodeInfo?): Verdict {
        if (root == null) return Verdict.Reject("根节点为空")
        val actual = runCatching { root.packageName?.toString() }.getOrNull()
        if (actual.isNullOrBlank()) {
            // 取不到包名的 ROM：无法证明也不能证伪。放行会重演本缺陷，拒绝又会让这些机型完全跳过失效。
            // 取「拒绝 + 明确日志」：宁可少跳一次广告，也不要在用户的支付/设置页上乱点。
            return Verdict.Reject("根节点包名不可读，无法确认是 " + expectedPackage)
        }
        if (actual != expectedPackage) {
            return Verdict.Reject("根节点实际包名=" + actual + "，与窗口事件声明的 " + expectedPackage + " 不一致")
        }
        return Verdict.Pass
    }
}
