package com.bsfeng.monitor.notification

import android.util.Log
import com.bsfeng.monitor.autobook.AutoBookParser
import com.bsfeng.monitor.autobook.AutoBookRules
import com.bsfeng.monitor.service.MonitorAccessibilityService

/**
 * 支付类通知 → 自动记账草稿。
 *
 * ## 为什么需要这一层
 *
 * 无障碍识别的是**支付结果页**：用户点完付款、页面跳出来那一刻才能读到。
 * 但常见的漏记场景恰好是「付完直接切走 App」—— 页面没停留、无障碍抓不到。
 * 而支付通知在通知栏里一定会来，且带着金额与商户名。
 *
 * 这条链路是**补充**而不是替代：两条链路汇到同一个 [AutoBookParser] 与同一张确认浮窗，
 * 去重靠 sourceId（不含当前时间），所以同一笔被两边都看到也只弹一次、只落一条。
 *
 * ## 拦截口径
 *
 * 只对 [AutoBookRules.forPackage] 命中的包（支付宝 / 微信）放行，且必须同时满足：
 * - 通知里出现金额（解析器自己判定，这里不做二次猜测）；
 * - 解析出草稿（[AutoBookParser.parseNotification]，requireBillPage = false）。
 *
 * 命中后**不改任何状态**，只是把草稿交给无障碍服务的浮窗链路 —— 用户仍需点确认。
 * 无障碍服务没在运行时直接丢弃：没有浮窗载体，静默落库会让用户对账本失控。
 */
object NotificationAutoBookBridge {

    private const val TAG = "NotificationAutoBook"

    /**
     * @param pkg 发通知的包名（尚未判断是不是支付类）
     * @param title 脱敏后的标题
     * @param text 脱敏后的正文
     */
    fun onPosted(pkg: String, title: String, text: String, nowMs: Long) {
        val rule = AutoBookRules.forPackage(pkg) ?: return
        // 解析器需要「行」而不是「一段文本」：通知的标题与正文天然就是两行
        val lines = listOfNotNull(title.takeIf { it.isNotBlank() }, text.takeIf { it.isNotBlank() })
        if (lines.isEmpty()) return

        val draft = runCatching { AutoBookParser.parseNotification(rule, lines, nowMs) }
            .onFailure { Log.w(TAG, "通知解析失败: " + it.message) }
            .getOrNull() ?: return

        val service = MonitorAccessibilityService.instance
        if (service == null) {
            Log.i(TAG, "无障碍服务未运行，通知草稿丢弃: " + rule.channel)
            return
        }
        Log.i(TAG, "通知命中支付: channel=" + rule.channel + "，交给浮窗确认")
        runCatching { service.showDraftFromNotification(draft) }
            .onFailure { Log.w(TAG, "浮窗展示失败", it) }
    }
}
