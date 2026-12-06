package com.bsfeng.monitor.notification

/**
 * 一条已落库的通知。正文是**脱敏后**的文本。
 *
 * 为什么不直接复用采集层的 StatusBarNotification：那是系统对象，进程一退就没了，
 * 而且原文（验证码 / 聊天内容）不该在进程外存活。这里只留"能统计 + 能展示"的最小集合。
 */
data class NotificationEntry(
    val id: Long,
    val key: String,
    val pkg: String,
    val appName: String,
    val title: String,
    val text: String,
    val category: String,
    val ongoing: Boolean,
    val ts: Long,
    val removedAt: Long?,
)

/**
 * 某 App 的通知计数（统计用）。
 *
 * appName 取该包名**最新一条**通知里的值：应用改名 / 首次采集时名为空，用最新值能让统计页
 * 与列表页显示同一个名字，不会同一条通知在两个页面叫不同名字。
 */
data class NotificationAppCount(val pkg: String, val appName: String, val count: Int)

/** 某天的通知汇总 */
data class NotificationDaySummary(val total: Int, val apps: List<NotificationAppCount>)
