package com.bsfeng.monitor.finance.ui

// yenCompact 的口径回归：≥1 万 / ≥1 亿 两位压缩、不足 1 万与 yen 逐字一致、负数与边界。
// 它是 Y 轴刻度与柱顶直标的唯一窄空间口径（KPI / 列表仍走精确 yen），错一位就是读数失真。

import org.junit.Assert.assertEquals
import org.junit.Test

class FinanceFormatCompactTest {

    @Test
    fun `不足一万与精确 yen 逐字一致`() {
        assertEquals("¥0", yenCompact(0.0))
        assertEquals("¥38", yenCompact(38.0))
        assertEquals("¥9,999", yenCompact(9999.0))
        // 与精确档同口径：.5 进位后撞到万位也照 yen 的写法，不做第二次压缩
        assertEquals(yen(9999.5, 0), yenCompact(9999.5))
    }

    @Test
    fun `一万起走万并保留一位小数`() {
        assertEquals("¥1万", yenCompact(10_000.0))
        assertEquals("¥1.2万", yenCompact(12_345.0))
        assertEquals("¥1.5万", yenCompact(15_000.0))
        assertEquals("¥999.9万", yenCompact(9_999_000.0))
    }

    @Test
    fun `一亿起走亿且整数不带小数点`() {
        assertEquals("¥1亿", yenCompact(100_000_000.0))
        assertEquals("¥1.2亿", yenCompact(123_450_000.0))
        assertEquals("¥2亿", yenCompact(199_999_999.0))
    }

    @Test
    fun `四舍五入撞到上一档时进位不写一万万`() {
        // 9999.96 万 → 按一位小数会变成「10000.0 万」，读不出来，必须进位成 1 亿
        assertEquals("¥1亿", yenCompact(99_999_600.0))
    }

    @Test
    fun `负数保留 ¥- 前缀`() {
        assertEquals("¥-38", yenCompact(-38.0))
        assertEquals("¥-1.2万", yenCompact(-12_345.0))
        assertEquals("¥-1.2亿", yenCompact(-123_450_000.0))
    }

    @Test
    fun `负零与精确档同口径`() {
        // -0.0 在 %,.0f 下是 "-0"：压缩档不另立规矩，与 yen 保持一致
        assertEquals(yen(-0.0, 0), yenCompact(-0.0))
    }

    @Test
    fun `极大值不溢出`() {
        // 亿档不再叠千分位：刻度上「9000亿」比「9,000亿」少两位，窄空间优先
        assertEquals("¥9000亿", yenCompact(9.0e11))
    }
}