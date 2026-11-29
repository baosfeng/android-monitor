package com.bsfeng.monitor.ui.components

// Y 轴刻度格式化注入口径的回归：默认仍取整（既有调用点零影响），注入压缩口径后逐行走同一个函数。
// s07 窄卡片的「1.2 万」刻度就是从这里进来的（压缩函数本身在 finance/ui 的 yenCompact）。

import org.junit.Assert.assertEquals
import org.junit.Test

class ChartTickFormatTest {

    @Test
    fun `默认口径仍是整数刻度`() {
        assertEquals(listOf("100", "50", "0"), chartYTickLabels(100f, rows = 2))
        assertEquals(listOf("293", "220", "147", "73", "0"), chartYTickLabels(293f, rows = 4))
    }

    @Test
    fun `注入格式后每个刻度都走同一个函数`() {
        // 注入口径拿到的是**原始值**（未取整）：压缩函数自己决定小数位，
        // 否则 1.2 万这种刻度会被先取整成 12000 再压缩，视觉上少一位精度
        val seen = mutableListOf<Float>()
        chartYTickLabels(12_345f, rows = 2) { value -> seen += value; "x" }
        assertEquals(listOf(12_345f, 6_172.5f, 0f), seen)
    }

    @Test
    fun `零行退化调用也走注入口径`() {
        assertEquals(listOf("c12345"), chartYTickLabels(12_345f, rows = 0) { value -> "c" + value.toInt() })
    }
}