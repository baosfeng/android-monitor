package com.bsfeng.monitor.notification

// 通知入库前的筛选：常驻 / 空通知 / 系统 UI / 30 秒内重复，四种都不该打扰用户。
// 判定顺序即优先级，见 [shouldRecord] 的 KDoc —— 顺序换了结果就变，改前先看 NotificationFilterTest。

/** 通知入库判定：决定一条通知值不值得落库。 */
object NotificationFilter {

    /** 判定结论。除 [KEEP] 外的四种都是「不入库」。 */
    enum class Reason { KEEP, ONGOING, EMPTY, SYSTEM_UI, DEDUPED }

    /** 去重窗口：进度条类通知（下载 / 音乐 / 打车）每秒刷新一次，30 秒内的同标题算同一条。 */
    const val DEDUP_WINDOW_MS = 30_000L

    /**
     * 系统 UI 包名：这些包的通知是「状态栏自己在说话」（投屏、USB、电量），
     * 既不是 App 行为也不是打扰，落库只会把统计的「谁最吵」榜刷满。
     */
    private val SYSTEM_UI_PACKAGES = setOf("android", "com.android.systemui")

    /**
     * 判定一条通知该不该入库。
     *
     * 顺序即优先级，先命中先返回：
     * 1. 常驻通知（播放器 / 前台服务）—— 存在感来自「一直在」，不算打扰；
     * 2. 标题正文都空白 —— 没有可读内容，存下来也没法展示；
     * 3. 系统 UI —— 见 [SYSTEM_UI_PACKAGES]；
     * 4. 同 pkg + 同 title 在 [DEDUP_WINDOW_MS] 内出现过 —— 防进度条刷屏。
     *
     * @param pkg 发通知的包名
     * @param title 通知标题，可为 null
     * @param text 通知正文，可为 null
     * @param isOngoing 是否为常驻通知
     * @param category Notification.CATEGORY_*，可为 null；当前不参与判定，留给后续按类过滤
     * @param nowMs 本条通知的投递时间（系统时间，不是落库时间）
     * @param recent 查询「最近一次同 pkg + title 的时间戳」，没有返回 null
     */
    fun shouldRecord(
        pkg: String,
        title: String?,
        text: String?,
        isOngoing: Boolean,
        category: String?,
        nowMs: Long,
        recent: (pkg: String, title: String) -> Long?,
    ): Reason {
        if (isOngoing) return Reason.ONGOING
        if (title.isNullOrBlank() && text.isNullOrBlank()) return Reason.EMPTY
        if (pkg in SYSTEM_UI_PACKAGES) return Reason.SYSTEM_UI

        val key = title.orEmpty()
        val lastAt = recent(pkg, key)
        // 时间戳比 now 还晚（补记、时钟回拨）时不当作重复：宁可多存一条，也别把新通知吃掉
        if (lastAt != null && nowMs >= lastAt && nowMs - lastAt < DEDUP_WINDOW_MS) return Reason.DEDUPED

        return Reason.KEEP
    }
}
