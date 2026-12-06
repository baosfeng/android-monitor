package com.bsfeng.monitor.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 流量聚合口径的纯 JVM 测试（不碰 Android）：只回放 [aggregateBuckets]。
 *
 * 覆盖「空桶 / 多 uid / 同 uid 多桶 / 同 uid 正负冲突 / 行长不足」五类输入 ——
 * 这一层是把系统桶变成报表数字的唯一算术，写错不会崩，只会让排行悄悄错。
 */
class NetworkTrafficReaderTest {

    @Test
    fun `空桶返回空表`() {
        assertTrue(aggregateBuckets(emptyList()).isEmpty())
    }

    @Test
    fun `多个 uid 各自累加`() {
        val merged = aggregateBuckets(
            listOf(bucket(10001, 1_000), bucket(10002, 2_000), bucket(10001, 500)),
        )
        assertEquals(mapOf(10001 to 1_500L, 10002 to 2_000L), merged)
    }

    @Test
    fun `同一 uid 多桶合并为一条`() {
        // 移动 / WiFi 各回一个桶时同一 uid 会出现多条，报表必须是一条累计
        val merged = aggregateBuckets(listOf(bucket(10055, 3), bucket(10055, 4), bucket(10055, 5)))
        assertEquals(1, merged.size)
        assertEquals(12L, merged[10055])
    }

    @Test
    fun `同一 uid 的负值桶不抵消已累计`() {
        // 内核计数回滚 / 应用重装后，系统可能给出负的差值；它不该把前面的正数抹掉
        val merged = aggregateBuckets(listOf(bucket(10066, 800), bucket(10066, -300)))
        assertEquals(800L, merged[10066])
    }

    @Test
    fun `长度不足的行被跳过`() {
        val merged = aggregateBuckets(listOf(bucket(7, 9), longArrayOf(8)))
        assertEquals(mapOf(7 to 9L), merged)
    }

    private fun bucket(uid: Int, bytes: Long) = longArrayOf(uid.toLong(), bytes)
}

/**
 * uid → 包名的选包口径（同文件第二个类：这是同一条「采集 → 映射」链路上的纯函数，不值得再开一个文件）。
 */
class TrafficPackageResolverTest {

    @Test
    fun `共享 uid 取字典序首包`() {
        assertEquals("com.a", primaryPackage(listOf("com.c", "com.a", "com.b")))
    }

    @Test
    fun `查不到包名返回 null`() {
        assertNull(primaryPackage(null))
        assertNull(primaryPackage(emptyList()))
        assertNull(primaryPackage(listOf("", " ")))
    }
}
