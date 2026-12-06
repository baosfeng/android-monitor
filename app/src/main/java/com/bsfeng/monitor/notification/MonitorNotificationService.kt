package com.bsfeng.monitor.notification

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.bsfeng.monitor.MonitorApp
import com.bsfeng.monitor.feature.Feature
import com.bsfeng.monitor.feature.FeatureFlags
import com.bsfeng.monitor.util.DebugConfig

/**
 * 通知监听服务 —— 通知历史的唯一采集入口。
 *
 * ## 为什么是 NotificationListenerService 而不是无障碍
 *
 * 无障碍只看得到**当前前台窗口**，通知栏内容拿不到；而通知恰好是「消息到达」的唯一
 * 汇总点（微信/支付宝/银行/快递全走这里）。两者互补：无障碍负责界面内的事件，
 * 本服务负责界面外到达的事件。
 *
 * ## 正文去向（隐私红线）
 *
 * 正文（Notification.EXTRA_TEXT）**只落 notifications 表，不进 records**：
 * records 是上报链路（EventReporter）的数据源，正文进 records 等于默认给了上传风险。
 * 且落库前一律过 [NotificationSanitizer]（验证码/卡号/手机号掩码）。
 *
 * ## 开关口径
 *
 * 三级闸门，任一关掉都不落库：
 * 1. 功能开关 [Feature.NOTIFICATION]（默认关闭，需用户显式开启）；
 * 2. 通知侧细粒度开关 [NotificationConfig]（记录 / 自动记账 / 存正文）；
 * 3. 自己发的通知不记（避免自我循环）。
 *
 * ## 断连自愈
 *
 * HyperOS 上监听会被系统掐掉（与无障碍被冻结同源，见 docs/踩坑/进程被系统冻结）。
 * 系统不会重新绑定，必须在 [onListenerDisconnected] 里主动 requestRebind。
 */
class MonitorNotificationService : NotificationListenerService() {

    private companion object {
        const val TAG = "NotificationSvc"

        /** 去重表上限：覆盖近几分钟的活跃通知足够，超出的老条目对去重已无意义。 */
        const val DEDUP_CACHE_MAX = 256
    }

    /**
     * 最近一次同 (pkg, title) 的投递时刻，供 [NotificationFilter] 的短窗去重。
     *
     * 用有界 LRU 而不是 HashMap：通知标题是外部输入（聊天内容、营销文案），
     * 长时间运行下会无限增长。丢掉的旧条目只影响去重精度，不影响正确性。
     */
    private val recentByKey = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>): Boolean =
            size > DEDUP_CACHE_MAX
    }

    private val dao: NotificationDao? by lazy {
        runCatching { (application as MonitorApp).container.notificationDao }
            .onFailure { Log.w(TAG, "取不到 NotificationDao，通知不落库", it) }
            .getOrNull()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.i(TAG, "通知监听已连接")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.w(TAG, "通知监听被断开，请求重新绑定")
        // 系统不会自动重绑：不调这个方法就永久失联，直到用户手动关开权限。
        runCatching { requestRebind(ComponentName(this, MonitorNotificationService::class.java)) }
            .onFailure { Log.w(TAG, "requestRebind 失败（系统限流或服务已被移除）", it) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (!shouldHandle(sbn)) return

        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val now = System.currentTimeMillis()

        val dedupSlot = sbn.packageName + "\u0000" + title.orEmpty()
        val reason = NotificationFilter.shouldRecord(
            pkg = sbn.packageName,
            title = title,
            text = text,
            isOngoing = sbn.isOngoing,
            category = notification.category,
            nowMs = now,
            recent = { pkg, t -> recentByKey[pkg + "\u0000" + t] },
        )
        recentByKey[dedupSlot] = now
        if (reason != NotificationFilter.Reason.KEEP) {
            DebugConfig.log("通知跳过: " + sbn.packageName + " reason=" + reason)
            return
        }

        val appName = resolveAppName(sbn.packageName)
        val sanitized = NotificationSanitizer.sanitize(title, text)

        // 正文开关关掉时只留空串，正文永远不落库
        val storedText = if (NotificationConfig.storeText) sanitized.text else ""
        val entry = NewNotification(
            key = sbn.key.orEmpty(),
            pkg = sbn.packageName,
            appName = appName,
            title = sanitized.title,
            text = storedText,
            category = notification.category.orEmpty(),
            ongoing = sbn.isOngoing,
            ts = if (sbn.postTime > 0) sbn.postTime else now,
        )

        dao?.insert(entry)
        NotificationRecordBridge.onPosted(appName, sanitized.title)

        // 支付类通知 → 自动记账草稿（与无障碍链路汇到同一个浮窗）
        if (NotificationConfig.autoBook) {
            NotificationAutoBookBridge.onPosted(
                pkg = sbn.packageName,
                title = sanitized.title,
                text = sanitized.text,
                nowMs = now,
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (!shouldHandle(sbn)) return
        dao?.markRemoved(sbn.key.orEmpty(), System.currentTimeMillis())
    }

    /**
     * 闸门：功能开关 → 细粒度配置 → 排除自己发的通知。
     *
     * 放在回调最前面，避免关掉功能后还在做字符串处理（高频回调上的无谓开销）。
     */
    private fun shouldHandle(sbn: StatusBarNotification): Boolean {
        if (!FeatureFlags.get().isEnabled(Feature.NOTIFICATION)) return false
        if (!NotificationConfig.enabled) return false
        // 自己发的通知（常驻心跳等）不记，否则会自我循环
        if (sbn.packageName == packageName) return false
        return true
    }

    /**
     * 包名 → 应用名。取不到时回落包名（系统应用常有这种情况）。
     *
     * 不做内存缓存：应用可能刚装上或改名，缓存反而更难自洽。
     */
    private fun resolveAppName(pkg: String): String = runCatching {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}
