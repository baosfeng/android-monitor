package com.bsfeng.monitor.finance.ui

// s07 卡片口径的回归：图例上限、本周柱图 / 读数的日期文案。
// 纯函数与常量：无 Android 依赖，JVM 直跑。

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FinanceStatsCardsNoteTest {

    @Test
    fun `图例上限取原型六行`() {
        // 原型 s07 的分类构成图例是 6 行（餐饮/交通/购物/娱乐/居住/医疗）
        assertEquals(6, CATEGORY_LIMIT)
        // s04 的「分类占比」跨维度卡已删除（口径由 s07 承担），这里只剩 s07 自己的上限断言
        assertTrue(CATEGORY_LIMIT >= 1)
    }

    @Test
    fun `本周柱图 X 轴取两位日号`() {
        assertEquals("08", dayLabelOf("2026-10-08"))
        assertEquals("18", dayLabelOf("2026-10-18"))
    }

    @Test
    fun `本周读数文案带月与日`() {
        assertEquals("10月08日", monthDayLabelOf("2026-10-08"))
        assertEquals("10月18日", monthDayLabelOf("2026-10-18"))
        // 不合法日期原样返回，不猜一个月出来
        assertEquals("脏数据", monthDayLabelOf("脏数据"))
    }
}