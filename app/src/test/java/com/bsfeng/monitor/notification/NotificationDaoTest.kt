package com.bsfeng.monitor.notification

import com.bsfeng.monitor.data.DatabaseHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * [NotificationDao] 的读写口径：复合游标分页、时间窗计数、Top App 排序、保留期清理。
 *
 * 每个用例开头清表：本表与 records 同在 monitor.db，Robolectric 同一测试进程里 Application
 * 可能复用，残留行会让"计数"类断言变成"上次还剩多少"。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationDaoTest {

    private lateinit var dao: NotificationDao

    @Before
    fun setUp() {
        val helper = DatabaseHelper(RuntimeEnvironment.getApplication())
        dao = NotificationDao(helper)
        dao.deleteAll()
    }

    private fun notif(
        key: String,
        ts: Long,
        pkg: String = "com.demo.chat",
        appName: String = "聊天",
        title: String = "",
        text: String = "",
        category: String = "msg",
        ongoing: Boolean = false,
    ) = NewNotification(
        key = key, pkg = pkg, appName = appName, title = title, text = text,
        category = category, ongoing = ongoing, ts = ts,
    )

    @Test
    fun `插入后能按原值查回`() {
        val id = dao.insert(
            notif(
                key = "k1", ts = 1000L, title = "标题", text = "验证码 12** 已脱敏",
                category = "msg", ongoing = true,
            )
        )
        assertNotNull(id)
        assertEquals("insert 必须返回自增 id", true, id > 0)

        val page = dao.queryPage(10, null, null)
        assertEquals(1, page.size)
        val e = page.single()
        assertEquals(id, e.id)
        assertEquals("k1", e.key)
        assertEquals("com.demo.chat", e.pkg)
        assertEquals("聊天", e.appName)
        assertEquals("标题", e.title)
        assertEquals("验证码 12** 已脱敏", e.text)
        assertEquals("msg", e.category)
        assertEquals("ongoing 要按布尔读回，不能读成 0/1 的 Int", true, e.ongoing)
        assertEquals(1000L, e.ts)
        assertNull("新插入的行 removed_at 必须为 null", e.removedAt)
    }

    /**
     * 复合游标：同一毫秒 3 条 + 更早的 1 条，页大小 2，恰好把同毫秒那一组劈开跨页。
     *
     * 构造：ts=1000 依次插入 k-a / k-b / k-c（id 1/2/3），再插入 ts=2000 的 k-d（id 4）。
     * 第一页 = [k-d, k-c]（ts DESC, id DESC），游标 = (1000, 3)。
     * 若实现只按 ts 断页（ts < 1000），第二页会漏掉 id 1、2 两条；
     * 若写成 ts <= 1000，第二页会把 k-c 重复吐出来。
     */
    @Test
    fun `分页复合游标不重不漏`() {
        dao.insert(notif(key = "k-a", ts = 1000L))
        dao.insert(notif(key = "k-b", ts = 1000L))
        dao.insert(notif(key = "k-c", ts = 1000L))
        dao.insert(notif(key = "k-d", ts = 2000L))

        val first = dao.queryPage(2, null, null)
        assertEquals(listOf("k-d", "k-c"), first.map { it.key })

        val second = dao.queryPage(2, first.last().ts, first.last().id)
        assertEquals("同毫秒的其余两条必须靠 id 兜底取回", listOf("k-b", "k-a"), second.map { it.key })

        val third = dao.queryPage(2, second.last().ts, second.last().id)
        assertEquals("取完应立即为空", emptyList<NotificationEntry>(), third)

        val allIds = (first + second).map { it.id }
        assertEquals("四条通知一条不多一条不少", 4, allIds.toSet().size)
        assertEquals(4, allIds.size)
    }

    @Test
    fun `时间窗计数含两端且不含窗外`() {
        dao.insert(notif(key = "before", ts = 999L))
        dao.insert(notif(key = "atFrom", ts = 1000L))
        dao.insert(notif(key = "middle", ts = 1500L))
        dao.insert(notif(key = "atTo", ts = 2000L))
        dao.insert(notif(key = "after", ts = 2001L))

        assertEquals("两端都要算进来", 3, dao.countBetween(1000L, 2000L))
        assertEquals("整窗含全部", 5, dao.countBetween(0L, 3000L))
        assertEquals("空窗为 0", 0, dao.countBetween(3000L, 4000L))
    }

    @Test
    fun `topApps按条数降序且appName取最新一条`() {
        // com.demo.chat 3 条，最新一条（ts=300）叫"聊天新版"
        dao.insert(notif(key = "c1", ts = 100L, pkg = "com.demo.chat", appName = "聊天旧版"))
        dao.insert(notif(key = "c2", ts = 300L, pkg = "com.demo.chat", appName = "聊天新版"))
        dao.insert(notif(key = "c3", ts = 200L, pkg = "com.demo.chat", appName = "聊天旧版"))
        // com.demo.mail 2 条
        dao.insert(notif(key = "m1", ts = 150L, pkg = "com.demo.mail", appName = "邮件"))
        dao.insert(notif(key = "m2", ts = 250L, pkg = "com.demo.mail", appName = "邮件"))
        // 窗外的一条不能进榜
        dao.insert(notif(key = "x1", ts = 5000L, pkg = "com.demo.ads", appName = "广告"))

        val top = dao.topAppsBetween(0L, 1000L, 10)
        assertEquals(listOf("com.demo.chat", "com.demo.mail"), top.map { it.pkg })
        assertEquals(listOf(3, 2), top.map { it.count })
        assertEquals(
            "应用改名后统计页要显示最新名字，而不是 GROUP BY 随便挑到的那条",
            "聊天新版",
            top.first { it.pkg == "com.demo.chat" }.appName,
        )

        assertEquals("limit 要真的截断", listOf("com.demo.chat"), dao.topAppsBetween(0L, 1000L, 1).map { it.pkg })
    }

    @Test
    fun `deleteOlderThan只删早于保留期的行`() {
        dao.insert(notif(key = "old1", ts = 100L))
        dao.insert(notif(key = "old2", ts = 200L))
        dao.insert(notif(key = "edge", ts = 1000L))
        dao.insert(notif(key = "new", ts = 3000L))

        assertEquals("边界前的两条删除", 2, dao.deleteOlderThan(1000L))
        assertEquals("边界这条保留（严格小于）", 2, dao.countBetween(0L, 10_000L))
        assertEquals(listOf("new", "edge"), dao.queryPage(10, null, null).map { it.key })
        assertEquals("再删一次没有可删的行", 0, dao.deleteOlderThan(1000L))
    }

    @Test
    fun `markRemoved写清除时间且不覆盖首次时间`() {
        dao.insert(notif(key = "k1", ts = 1000L))
        assertNull(dao.queryPage(1, null, null).single().removedAt)

        dao.markRemoved("k1", 5000L)
        assertEquals(5000L, dao.queryPage(1, null, null).single().removedAt)

        // 重复的取消回调：保留第一次的清除时刻，否则"显示了多久"会被越算越短/越长
        dao.markRemoved("k1", 9000L)
        assertEquals(5000L, dao.queryPage(1, null, null).single().removedAt)
    }

    @Test
    fun `deleteAll返回实际删除行数`() {
        dao.insert(notif(key = "k1", ts = 1000L))
        dao.insert(notif(key = "k2", ts = 2000L))

        assertEquals(2, dao.deleteAll())
        assertEquals(0, dao.countBetween(0L, 10_000L))
        assertEquals("空表再清一次返回 0", 0, dao.deleteAll())
    }
}
