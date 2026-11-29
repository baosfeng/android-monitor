package com.bsfeng.monitor.ui.components

// 图表窄空间读数的口径回归：与记账 `yenCompact` 共用同一套算法（这里是不带 ¥ 的那一半）。
// 刻度宽度只有 34dp，六位数金额必须压缩，否则会压到绘图区上。

import org.junit.Assert.assertEquals
import org.junit.Test

class ChartCompactNumberTest {

    @Test
    fun `不足一万保留千分位原样`() {
        assertEquals("0", chartCompactNumber(0.0))
        assertEquals("38", chartCompactNumber(38.0))
        assertEquals("1,234", chartCompactNumber(1234.0))
        assertEquals("9,999", chartCompactNumber(9999.0))
    }

    @Test
    fun `一万起走万并保留一位小数`() {
        assertEquals("1万", chartCompactNumber(10_000.0))
        assertEquals("1.2万", chartCompactNumber(12_345.0))
        assertEquals("999.9万", chartCompactNumber(9_999_000.0))
    }

    @Test
    fun `一亿起走亿且整数不带小数点`() {
        assertEquals("1亿", chartCompactNumber(100_000_000.0))
        assertEquals("1.2亿", chartCompactNumber(123_450_000.0))
        assertEquals("2亿", chartCompactNumber(199_999_999.0))
    }

    @Test
    fun `万档四舍五入撞到一亿时进位`() {
        assertEquals("1亿", chartCompactNumber(99_999_600.0))
    }

    @Test
    fun `负数带前导负号`() {
        assertEquals("-38", chartCompactNumber(-38.0))
        assertEquals("-1.2万", chartCompactNumber(-12_345.0))
        assertEquals("-1.2亿", chartCompactNumber(-123_450_000.0))
    }
}
