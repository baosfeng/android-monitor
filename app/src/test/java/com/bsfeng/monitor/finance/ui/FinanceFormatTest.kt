package com.bsfeng.monitor.finance.ui

// 金额文本的三条硬口径：千分位、负数符号前置、压缩档只给窄空间用。
// 负数符号为什么前置：结余为负是常见状态（本月支出 > 收入），`¥-39` 读起来像「负号属于数字」。

import org.junit.Assert.assertEquals
import org.junit.Test

class FinanceFormatTest {

    @Test
    fun positiveKeepsCurrencyFirst() {
        assertEquals("¥2,468", yen(2468.0))
        assertEquals("¥2,468.50", yen(2468.5, 2))
    }

    @Test
    fun negativePutsSignBeforeCurrency() {
        assertEquals("-¥39", yen(-39.0))
        assertEquals("-¥1,234.50", yen(-1234.5, 2))
    }

    @Test
    fun zeroIsNotNegative() {
        assertEquals("¥0", yen(0.0))
        assertEquals("¥0", yen(-0.0))
    }

    @Test
    fun compactNegativeFollowsSameRule() {
        assertEquals("-¥1.2万", yenCompact(-12345.0))
    }
}
