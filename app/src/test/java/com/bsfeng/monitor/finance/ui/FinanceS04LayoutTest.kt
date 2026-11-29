package com.bsfeng.monitor.finance.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.theme.monitorMonoKpi
import com.bsfeng.monitor.ui.theme.monitorMonoNumber
import com.bsfeng.monitor.ui.theme.monitorMonoValue
import com.bsfeng.monitor.ui.theme.monitorTypography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * s04 记账首页「面板归属 / 段落顺序 / 行与徽标尺寸」的回归（纯函数 + 常量，无时间、无随机）。
 *
 * 原型口径（.open-design/src/screens/s04-记账.html）：
 * - 交易明细 pane 是**纯列表**（115-175）：页头 → 月份条 → 子 Tab 条 → 「交易明细」标题 → 日期分组；
 * - KPI 三值卡（227-240）、多周期总花费（241-256）、双入口（259-272）、三图卡（274-288）都在统计 pane（177-289），
 *   顺序即 DOM 顺序：查询卡 → KPI → 多周期 → 双入口 → 三图卡；
 * - .list-row min-height 48px（20-base.html:224）；.tx-auto 高 18px、左右 6px（s04:42）。
 */
class FinanceS04LayoutTest {

    @Test
    fun `交易明细 pane 只保留页头与明细列表`() {
        assertEquals(listOf("head", "month", "listhead"), FINANCE_DETAIL_PANE_ITEMS)
        // KPI 卡 / 双入口卡的 item key 不应再出现在明细 pane 的页头清单里
        assertFalse(FINANCE_DETAIL_PANE_ITEMS.contains("kpis"))
        assertFalse(FINANCE_DETAIL_PANE_ITEMS.contains("entries"))
        assertEquals(FINANCE_DETAIL_PANE_ITEMS.size, FINANCE_MAIN_HEADER_ITEMS)
    }

    @Test
    fun `统计汇总 pane 的段落顺序与原型 DOM 顺序一致`() {
        // 原型 s04:177-289：查询卡 → 本月 KPI → 当前档位三值卡 → 双入口。
        // 原「三图卡」段（近 7 天 / 年度趋势 / 分类占比）已删除，能力移到统计分析页按档承担。
        assertEquals(
            listOf("periodcard", "statskpis", "multiperiod", "entries"),
            FINANCE_STATS_PANE_SECTIONS,
        )
    }

    @Test
    fun `本月 KPI 卡排在多周期总花费之前`() {
        // 原型 s04:212 的 s04-kpis 在 s04:225 的「当前档位」三值卡之前；反过来视线第一落点会变成档位数字
        val kpi = FINANCE_STATS_PANE_SECTIONS.indexOf("statskpis")
        val multi = FINANCE_STATS_PANE_SECTIONS.indexOf("multiperiod")
        assertTrue("KPI 卡应先于多周期总花费出现", kpi >= 0 && multi >= 0 && kpi < multi)
    }

    @Test
    fun `统计 pane 以时间单位查询卡开头并以双入口收尾`() {
        assertEquals("periodcard", FINANCE_STATS_PANE_SECTIONS.first())
        // 收尾从「三图卡」改成「双入口」：跨维度图卡已删，双入口是原型 DOM 里最后一块
        assertEquals("entries", FINANCE_STATS_PANE_SECTIONS.last())
    }

    @Test
    fun `记账交易行高取下限四十八像素`() {
        // 原型 .list-row{min-height:48px}；--row-min-h 是 52px 的通用行高，全站共用、不在这里改
        assertEquals(48f, TX_ROW_MIN_H.value, 0.01f)
        assertTrue(TX_ROW_MIN_H < 52.dp)
    }

    @Test
    fun `自动徽标高度与内边距按原型收窄`() {
        assertEquals(18f, TX_AUTO_BADGE_H.value, 0.01f)
        assertEquals(6f, TX_AUTO_BADGE_PAD_X.value, 0.01f)
        // 公共 Badge 的最小高是 20dp：本页这版必须比它矮，否则等于没改
        assertTrue(TX_AUTO_BADGE_H < 20.dp)
    }

    @Test
    fun `KPI 数值走等宽族十七像素半粗`() {
        // 原型 .s04-kv：font-family var(--font-mono) + --text-base 17px + 600
        assertEquals(FontFamily.Monospace, monitorMonoValue.fontFamily)
        assertEquals(17f, monitorMonoValue.fontSize.value, 0.01f)
        assertEquals(FontWeight.SemiBold, monitorMonoValue.fontWeight)
    }

    @Test
    fun `预算环心大字走等宽族二十一像素粗体`() {
        // 原型 .s04-ring-txt b：font-mono + --text-lg 21px + 700
        assertEquals(FontFamily.Monospace, monitorMonoKpi.fontFamily)
        assertEquals(21f, monitorMonoKpi.fontSize.value, 0.01f)
        assertEquals(FontWeight.Bold, monitorMonoKpi.fontWeight)
    }

    @Test
    fun `分组标题第三组起用星期而不是前天`() {
        val today = LocalDate.now()
        assertTrue("今天", groupLabel(today.toString()).endsWith(" · 今天"))
        assertTrue("昨天", groupLabel(today.minusDays(1).toString()).endsWith(" · 昨天"))
        // 原型 s04:119/155/164 的第三组是星期（今天 / 昨天 / 周一），不再写「前天」
        val expectedWeekday = listOf("一", "二", "三", "四", "五", "六", "日")[today.minusDays(2).dayOfWeek.value - 1]
        assertEquals(" · 周" + expectedWeekday, groupLabel(today.minusDays(2).toString()).substringAfter(" 日"))
        assertFalse(groupLabel(today.minusDays(2).toString()).contains("前天"))
    }

    @Test
    fun `预算环描边按原型收窄到九dp`() {
        // 原型 s04 预算环宽 ≈8.7px（104 直径），RingChart 默认 14dp 会把孔径压没
        assertEquals(9f, FINANCE_RING_STROKE.value, 0.01f)
        assertTrue(FINANCE_RING_STROKE < 14.dp)
    }

    @Test
    fun `列表 meta 用十四像素档而不是十二像素档`() {
        // 原型 .meta = --text-sm 14px（20-base.html:177）；12sp 的 labelSmall 比它小一档。
        // 「最近 3 天 · N 笔」这行改走 bodySmall（14sp），本类只钉住档位，屏内调用点见 FinanceMainListHead。
        assertEquals(14f, monitorTypography.bodySmall.fontSize.value, 0.01f)
        assertEquals(12f, monitorTypography.labelSmall.fontSize.value, 0.01f)
    }

    @Test
    fun `加载骨架按原型拼成四段`() {
        // 原型 s04:291-300：标题条 + 第一张卡（3 行）+ 第二张卡（2 行）+ 第一组列表（3 行）
        // 单块骨架在数据到达时会整块换成两卡一列表，首屏跳动明显
        assertEquals(4, S04_SKELETON_SEGMENTS.size)
        assertEquals(listOf(1, 3, 2, 3), S04_SKELETON_SEGMENTS)
    }

    @Test
    fun `空态图标按原型自绘为线描卡片`() {
        // 原型 s04:302-307 的 .st-icon svg：24 视口、卡片外框 + 横线 + 右下短横线，stroke 1.7 / fill none（20-base.html:419）
        // VectorGroup.children 是私有实现细节，没法在单测里摸；这里钉住「24 视口 + 1.7 线宽」这两个对外的形态口径，
        // 自绘代码必须用 S04_EMPTY_ICON_STROKE，改线宽就绕不过这条断言。
        assertEquals(24f, S04_EMPTY_ICON.defaultWidth.value, 0.01f)
        assertEquals(24f, S04_EMPTY_ICON.viewportWidth, 0.01f)
        assertEquals(1.7f, S04_EMPTY_ICON_STROKE, 0.01f)
    }

    @Test
    fun `边界态极限金额走等宽族二十八像素粗体`() {
        // 原型 .s04-edge-amt = --text-xl 28px / 700 / 等宽 .num（s04:43,319）；屏内调用点见 S04EdgeBlock
        assertEquals(FontFamily.Monospace, monitorMonoNumber.fontFamily)
        assertEquals(28f, monitorMonoNumber.fontSize.value, 0.01f)
        assertEquals(FontWeight.Bold, monitorMonoNumber.fontWeight)
    }
}