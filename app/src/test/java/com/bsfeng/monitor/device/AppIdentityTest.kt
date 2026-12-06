package com.bsfeng.monitor.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 应用身份色槽位（包名 → 稳定颜色身份）。
 *
 * 反向验证（改坏实现时应看到的红）：
 * - 把散列换成「按调用顺序取色」→ 稳定性那条会红（同一个包名两次调用结果不同）；
 * - 把 chart 槽位取模改成固定 Chart1 → 分散度那条会红；
 * - 品牌包名映射写错大小写 → 微信 / 小红书 / 抖音三条会落到 chart 槽位。
 */
class AppIdentityTest {

    @Test
    fun `品牌应用映射到专属槽位`() {
        assertEquals(AppIdentity.Wechat, AppIdentities.of("com.tencent.mm"))
        assertEquals(AppIdentity.Xhs, AppIdentities.of("com.xingin.xhs"))
        assertEquals(AppIdentity.Douyin, AppIdentities.of("com.ss.android.ugc.aweme"))
        assertTrue(AppIdentities.of("com.tencent.mm").isBrand)
        assertEquals(0, AppIdentities.of("com.tencent.mm").chartSlot)
    }

    @Test
    fun `未登记包名落到 chart 槽位且同一包名稳定`() {
        val first = AppIdentities.of("com.example.reader")
        val second = AppIdentities.of("com.example.reader")

        assertEquals(first, second)
        assertFalse(first.isBrand)
        assertTrue(first.chartSlot in 1..AppIdentity.CHART_SLOTS)
    }

    @Test
    fun `不同包名会分散到多个 chart 槽位`() {
        val slots = (0 until 200).map { AppIdentities.of("com.demo.app" + it).chartSlot }.toSet()

        // 不要求均匀，只要求「不是全挤在一格」：16 格里至少用掉 8 格
        assertTrue("实际只用到 " + slots.size + " 格", slots.size >= 8)
    }

    @Test
    fun `空包名与 null 不崩且落在 chart 槽位`() {
        val fromNull = AppIdentities.of(null)
        val fromBlank = AppIdentities.of("")

        assertFalse(fromNull.isBrand)
        assertTrue(fromNull.chartSlot in 1..AppIdentity.CHART_SLOTS)
        assertEquals(fromNull, fromBlank)
    }

    @Test
    fun `不同品牌应用不会共用同一个槽位`() {
        assertNotEquals(AppIdentities.of("com.xingin.xhs"), AppIdentities.of("com.ss.android.ugc.aweme"))
        assertNotEquals(AppIdentities.of("com.tencent.mm"), AppIdentities.of("com.taobao.taobao"))
    }
}
