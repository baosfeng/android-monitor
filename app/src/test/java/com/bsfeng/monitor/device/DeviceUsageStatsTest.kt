package com.bsfeng.monitor.device

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 应用时长排行（纯逻辑）。
 *
 * 反向验证（改坏实现时应看到的红）：
 * - 去掉「按包名累计」直接按记录出行 → 同 App 多段合并那条会断成 3 行；
 * - 并列序改成只按时长（去掉 thenBy 包名）→ 并列那条的顺序不再稳定；
 * - 把 totalUsageMs 的类型过滤去掉 → 混入 SCREEN 那条的总时长变成 35_000 以外；
 * - appName 改成取第一条 label → label 漂移那条会取到 "WeChat" 而不是众数 "微信"。
 */
class DeviceUsageStatsTest {

    private val base = 1_700_009_220_000L
    private val minute = 60_000L

    @Test
    fun `空列表输出空排行与零时长`() {
        assertTrue(DeviceUsageStats.rankUsage(emptyList()).isEmpty())
        assertEquals(0L, DeviceUsageStats.totalUsageMs(emptyList()))
    }

    @Test
    fun `单条使用记录直接成为唯一一行`() {
        val records = listOf(usage(ts = base, pkg = "com.tencent.mm", label = "微信", durationMs = 90_000L))

        assertEquals(listOf(AppUsage("com.tencent.mm", "微信", 90_000L)), DeviceUsageStats.rankUsage(records))
        assertEquals(90_000L, DeviceUsageStats.totalUsageMs(records))
    }

    @Test
    fun `同一App多段session相加且应用名取出现次数最多的label`() {
        // 同一个包先叫「微信」两段、中途 label 漂移成英文一次
        val records = listOf(
            usage(ts = base, pkg = "com.tencent.mm", label = "微信", durationMs = 30_000L),
            usage(ts = base + minute, pkg = "com.tencent.mm", label = "微信", durationMs = 20_000L),
            usage(ts = base + 2 * minute, pkg = "com.tencent.mm", label = "WeChat", durationMs = 10_000L),
        )

        assertEquals(listOf(AppUsage("com.tencent.mm", "微信", 60_000L)), DeviceUsageStats.rankUsage(records))
        assertEquals(60_000L, DeviceUsageStats.totalUsageMs(records))
    }

    @Test
    fun `应用名并列时取时间上先出现的label`() {
        val records = listOf(
            usage(ts = base + minute, pkg = "com.x", label = "新名", durationMs = 10_000L),
            usage(ts = base, pkg = "com.x", label = "旧名", durationMs = 10_000L),
        )

        assertEquals("旧名", DeviceUsageStats.rankUsage(records).single().appName)
    }

    @Test
    fun `时长相同按包名升序保证稳定输出`() {
        val records = listOf(
            usage(ts = base, pkg = "com.c", label = "C", durationMs = 10_000L),
            usage(ts = base + minute, pkg = "com.a", label = "A", durationMs = 10_000L),
            usage(ts = base + 2 * minute, pkg = "com.b", label = "B", durationMs = 10_000L),
        )

        assertEquals(
            listOf("com.a", "com.b", "com.c"),
            DeviceUsageStats.rankUsage(records).map { it.packageName },
        )
    }

    @Test
    fun `TopN按limit截断并保留时长最长的`() {
        val records = listOf(
            usage(ts = base, pkg = "com.short", label = "短", durationMs = 30_000L),
            usage(ts = base + minute, pkg = "com.long", label = "长", durationMs = 50_000L),
            usage(ts = base + 2 * minute, pkg = "com.mid", label = "中", durationMs = 40_000L),
        )

        assertEquals(
            listOf("com.long", "com.mid"),
            DeviceUsageStats.rankUsage(records, limit = 2).map { it.packageName },
        )
        assertEquals(3, DeviceUsageStats.rankUsage(records).size)
        assertTrue(DeviceUsageStats.rankUsage(records, limit = 0).isEmpty())
    }

    @Test
    fun `非使用类型与缺包名的记录不进排行但仍计入总时长`() {
        val records = listOf(
            usage(ts = base, pkg = "com.a", label = "A", durationMs = 20_000L),
            usage(ts = base + minute, pkg = null, label = "无包名", durationMs = 15_000L),
            Record(
                id = "screen",
                type = RecordType.SCREEN,
                action = "UNLOCKED",
                timestamp = base + 2 * minute,
                duration = 99_000L,
                label = "亮屏",
            ),
        )

        assertEquals(listOf("com.a"), DeviceUsageStats.rankUsage(records).map { it.packageName })
        assertEquals(35_000L, DeviceUsageStats.totalUsageMs(records))
    }

    @Test
    fun `label为空时应用名回落到包名`() {
        val records = listOf(usage(ts = base, pkg = "com.q", label = "", durationMs = 5_000L))

        assertEquals("com.q", DeviceUsageStats.rankUsage(records).single().appName)
    }

    private fun usage(ts: Long, pkg: String?, label: String, durationMs: Long): Record = Record(
        id = "usage-$ts",
        type = RecordType.APP_USAGE,
        action = "USAGE",
        timestamp = ts,
        duration = durationMs,
        label = label,
        detail = pkg?.let { mapOf("package_name" to it) },
    )
}
