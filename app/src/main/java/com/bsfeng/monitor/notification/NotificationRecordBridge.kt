package com.bsfeng.monitor.notification

import com.bsfeng.monitor.MonitorApp

/**
 * 通知 → records 的桥：只写**元信息**（应用名 + 标题），正文一律不进来。
 *
 * 为什么要单独写一条 records：
 * 1. 实时页 / 概览页读的是 records，通知历史读的是 notifications 表 ——
 *    只写正文表的话，通知在事件流里完全不可见；
 * 2. 统计「今天收了多少条通知」应该和事件流同源，避免两套数字对不上。
 *
 * 元信息（谁发的、什么标题）不含隐私内容，进上报链路是可以接受的；
 * 正文仍然只留本机，见 [NotificationDao] 的 KDoc。
 */
object NotificationRecordBridge {

    fun onPosted(appName: String, title: String) {
        runCatching {
            val app = MonitorApp.instance
            app.container.recordCollector.onNotificationPosted(
                appName = appName,
                title = title,
                timestamp = System.currentTimeMillis(),
            )
        }.onFailure {
            android.util.Log.w("NotificationRecord", "写 records 失败（不影响正文落库）", it)
        }
    }
}
