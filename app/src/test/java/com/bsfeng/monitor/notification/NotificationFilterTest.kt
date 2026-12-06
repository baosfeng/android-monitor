package com.bsfeng.monitor.notification

import com.bsfeng.monitor.notification.NotificationFilter.Reason
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 通知入库判定。
 *
 * 每条用例都钉住一条规则，并且都验证了「它不会被更高优先级规则盖掉」——
 * 否则实现里顺序一乱、常量改错（比如把 30 秒写成 30 毫秒），测试照样绿。
 */
class NotificationFilterTest {

    private val pkg = "com.example.im"
    private val now = 1_000_000L

    /** 去重查询桩：只有 [lastAt] 对应的 pkg + title 有历史，其余返回 null。 */
    private fun recentOf(lastAt: Long?, atPkg: String = pkg, atTitle: String = "新消息"): (String, String) -> Long? =
        { p, t -> if (p == atPkg && t == atTitle) lastAt else null }

    private fun decide(
        title: String? = "新消息",
        text: String? = "在吗",
        isOngoing: Boolean = false,
        pkgName: String = pkg,
        atMs: Long = now,
        recent: (String, String) -> Long? = { _, _ -> null },
    ): Reason = NotificationFilter.shouldRecord(pkgName, title, text, isOngoing, null, atMs, recent)

    // ───────────────────────────── 常驻通知 ─────────────────────────────

    @Test
    fun `常驻通知返回 ONGOING`() {
        // 正文故意留空、包名故意用系统 UI：优先级最高，必须盖掉后面两条规则
        assertEquals(Reason.ONGOING, decide(title = "正在播放", text = null, isOngoing = true))
        assertEquals(Reason.ONGOING, decide(title = null, text = null, isOngoing = true))
        assertEquals(Reason.ONGOING, decide(pkgName = "com.android.systemui", isOngoing = true))
    }

    // ───────────────────────────── 空通知 ─────────────────────────────

    @Test
    fun `标题正文都空白返回 EMPTY`() {
        assertEquals(Reason.EMPTY, decide(title = null, text = null))
        assertEquals(Reason.EMPTY, decide(title = "", text = ""))
        // 纯空白 / 换行也算空
        assertEquals(Reason.EMPTY, decide(title = "   ", text = "\n\t "))
    }

    @Test
    fun `只有一边有内容是 KEEP 而不是 EMPTY`() {
        assertEquals(Reason.KEEP, decide(title = "新消息", text = null))
        assertEquals(Reason.KEEP, decide(title = null, text = "在吗"))
        assertEquals(Reason.KEEP, decide(title = "新消息", text = "   "))
    }

    // ───────────────────────────── 系统 UI ─────────────────────────────

    @Test
    fun `系统 UI 包名返回 SYSTEM_UI`() {
        assertEquals(Reason.SYSTEM_UI, decide(pkgName = "android"))
        assertEquals(Reason.SYSTEM_UI, decide(pkgName = "com.android.systemui"))
    }

    @Test
    fun `名字相近的第三方包不算系统 UI`() {
        // 白名单精确匹配：不能用 contains 之类的前缀匹配把别人的通知一起吞掉
        assertEquals(Reason.KEEP, decide(pkgName = "com.example.android"))
        assertEquals(Reason.KEEP, decide(pkgName = "android.games"))
        assertEquals(Reason.KEEP, decide(pkgName = "com.android.systemui.theme"))
    }

    // ───────────────────────────── 去重 ─────────────────────────────

    @Test
    fun `30 秒内同 pkg 同 title 返回 DEDUPED`() {
        assertEquals(Reason.DEDUPED, decide(atMs = now, recent = recentOf(now - 1)))
        assertEquals(Reason.DEDUPED, decide(atMs = now, recent = recentOf(now - 29_999)))
    }

    @Test
    fun `刚好 30 秒与超过 30 秒不算重复`() {
        // 边界写死在这里：窗口一旦被改成 30 毫秒或 300 秒，这条立刻变红
        assertEquals(Reason.KEEP, decide(atMs = now, recent = recentOf(now - 30_000)))
        assertEquals(Reason.KEEP, decide(atMs = now, recent = recentOf(now - 60_000)))
        assertEquals(NotificationFilter.DEDUP_WINDOW_MS, 30_000L)
    }

    @Test
    fun `不同 pkg 或不同 title 不算重复`() {
        assertEquals(Reason.KEEP, decide(atMs = now, recent = recentOf(now - 100, atPkg = "com.other.app")))
        assertEquals(Reason.KEEP, decide(atMs = now, recent = recentOf(now - 100, atTitle = "旧消息")))
    }

    @Test
    fun `从未出现过的通知返回 KEEP`() {
        assertEquals(Reason.KEEP, decide(atMs = now, recent = recentOf(null)))
    }

    @Test
    fun `去重查询拿到的是本条 pkg 与 title`() {
        // 防止实现里把 title 传成正文、或干脆不传 pkg
        var seenPkg: String? = null
        var seenTitle: String? = null
        val reason = decide(
            title = "下载进度",
            pkgName = "com.example.downloader",
            recent = { p, t ->
                seenPkg = p
                seenTitle = t
                null
            },
        )
        assertEquals(Reason.KEEP, reason)
        assertEquals("com.example.downloader", seenPkg)
        assertEquals("下载进度", seenTitle)
    }

    @Test
    fun `时间戳比当前更晚时不当作重复`() {
        // 补记 / 时钟回拨会给出「未来」的旧时间；不能因此把新通知吃掉
        assertEquals(Reason.KEEP, decide(atMs = now, recent = recentOf(now + 5_000)))
    }

    // ───────────────────────────── 正常路径 ─────────────────────────────

    @Test
    fun `普通通知返回 KEEP`() {
        assertEquals(Reason.KEEP, decide())
    }

    @Test
    fun `category 不参与判定，不能因此改变结果`() {
        // 参数留着给后续按类过滤；当前传什么都不该影响四种判定
        val recent = recentOf(now - 1_000)
        listOf(null, "msg", "progress", "call").forEach { category ->
            assertEquals(
                Reason.DEDUPED,
                NotificationFilter.shouldRecord(pkg, "新消息", "在吗", false, category, now, recent),
            )
            assertEquals(
                Reason.KEEP,
                NotificationFilter.shouldRecord(pkg, "新消息", "在吗", false, category, now) { _, _ -> null },
            )
        }
    }
}
