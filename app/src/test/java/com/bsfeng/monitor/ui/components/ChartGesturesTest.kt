package com.bsfeng.monitor.ui.components

// 图表命中口径的纯函数回归：均分命中 chartIndexAt、环形命中 ringIndexAt、分组命中 groupedBarGroupAt。
// 这三个换算是「点击 / 拖动读数指哪一根」的唯一来源，绘制侧另有一套几何时必须与它们对齐。

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChartGesturesTest {

    @Test
    fun `均分命中首末桶与越界夹取`() {
        assertEquals(0, chartIndexAt(0f, 100, 5))
        assertEquals(2, chartIndexAt(50f, 100, 5))
        assertEquals(4, chartIndexAt(100f, 100, 5))
        // 拖到绘图区外：夹到首末桶，不返回 null（均分图形没有「空白区」）
        assertEquals(0, chartIndexAt(-20f, 100, 5))
        assertEquals(4, chartIndexAt(180f, 100, 5))
    }

    @Test
    fun `均分命中退化输入不炸`() {
        assertEquals(0, chartIndexAt(50f, 100, 0))
        assertEquals(0, chartIndexAt(50f, 0, 5))
    }

    @Test
    fun `环命中按顺时针分片走角度`() {
        // 100×100、环宽 20 → 半径 40、命中带 30..50；四点各落在 12 点 / 3 点 / 9 点方向
        val segs = listOf(1f, 2f, 1f)
        assertEquals("12 点方向 = 0°，落在第一片", 0, ringIndexAt(50f, 10f, 100f, 100f, 20f, segs))
        assertEquals("3 点方向 = 90°（累计 25% → 75% 之间）", 1, ringIndexAt(90f, 50f, 100f, 100f, 20f, segs))
        assertEquals("9 点方向 = 270°（累计 75% → 100%）", 2, ringIndexAt(10f, 50f, 100f, 100f, 20f, segs))
    }

    @Test
    fun `环命中只认环带那一圈`() {
        val segs = listOf(1f, 1f)
        assertNull("中心空洞不算点中分片", ringIndexAt(50f, 50f, 100f, 100f, 20f, segs))
        assertNull("环外不算点中分片", ringIndexAt(99f, 1f, 100f, 100f, 20f, segs))
        assertNull("空数据不给下标", ringIndexAt(50f, 10f, 100f, 100f, 20f, emptyList()))
        assertNull("零尺寸不给下标", ringIndexAt(0f, 0f, 0f, 0f, 20f, segs))
        assertNull("全 0 分片不给下标", ringIndexAt(50f, 10f, 100f, 100f, 20f, listOf(0f, 0f)))
    }

    @Test
    fun `环命中角度加总到 360 时归到末片`() {
        // 三片各 1/3：12 点略偏左（角度 ≈ 360）时必须命中最后一片，不能落空
        assertEquals(2, ringIndexAt(49.99f, 9.99f, 100f, 100f, 20f, listOf(1f, 1f, 1f)))
    }

    @Test
    fun `分组命中按组宽与组间距换算`() {
        // 宽 100、5 组：组间距 8、组宽 (100 - 8×6)/5 = 10.4
        assertEquals(0, groupedBarGroupAt(10f, 100f, 5))
        assertEquals(2, groupedBarGroupAt(50f, 100f, 5))
        // 组间距落在最后一组之后：夹到末组，不返回 null
        assertEquals(4, groupedBarGroupAt(99f, 100f, 5))
        assertNull("没有组就没有下标", groupedBarGroupAt(10f, 100f, 0))
    }
}