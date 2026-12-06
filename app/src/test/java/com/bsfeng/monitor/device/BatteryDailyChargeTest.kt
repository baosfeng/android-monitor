package com.bsfeng.monitor.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 充电段的自然日切片（s29 电池卡的 7 根充电柱）。
 *
 * 反向验证（改坏实现时应看到的红）：
 * - 改成「整段记给开始日」→ 跨零点那条的第一天会变成 50 分钟；
 * - 去掉 [nowMs] 裁剪 → 开放区间那条的第二段会多出未来的一段时间；
 * - 去掉缺失天补零 → 只有中间一天有数据时返回的长度会小于 days。
 */
class BatteryDailyChargeTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun `跨零点的充电段按自然日切开`() {
        val session = ChargeSession(
            startMs = at(2026, 12, 1, 23, 40),
            endMs = at(2026, 12, 2, 0, 30),
            startLevel = 50,
            endLevel = 62,
            isOpen = false,
        )

        val days = BatterySessionStats.dailyChargeMs(listOf(session), 2, at(2026, 12, 2, 12, 0), zone)

        assertEquals(20 * MINUTE, days[0])
        assertEquals(30 * MINUTE, days[1])
    }

    @Test
    fun `缺失天补零且长度等于天数`() {
        val session = ChargeSession(
            startMs = at(2026, 12, 3, 9, 0),
            endMs = at(2026, 12, 3, 10, 0),
            startLevel = 20,
            endLevel = 50,
            isOpen = false,
        )

        val days = BatterySessionStats.dailyChargeMs(listOf(session), 7, at(2026, 12, 6, 23, 0), zone)

        assertEquals(7, days.size)
        // 12/3 是窗口里往前第 3 天（12/6 为最后一天）
        assertEquals(60 * MINUTE, days[3])
        assertEquals(0L, days[0])
        assertEquals(0L, days[6])
    }

    @Test
    fun `开放区间裁剪到当前时刻`() {
        // 22:00 开始充电，窗口末端（现在）是 23:00 —— 只该记 1 小时，不把之后的 3 小时算进去
        val session = ChargeSession(
            startMs = at(2026, 12, 6, 22, 0),
            endMs = at(2026, 12, 7, 2, 0),
            startLevel = 30,
            endLevel = 90,
            isOpen = true,
        )

        val days = BatterySessionStats.dailyChargeMs(listOf(session), 1, at(2026, 12, 6, 23, 0), zone)

        assertEquals(60 * MINUTE, days.single())
    }

    @Test
    fun `天数非正返回空`() {
        assertTrue(BatterySessionStats.dailyChargeMs(emptyList(), 0, at(2026, 12, 6, 23, 0), zone).isEmpty())
        assertTrue(BatterySessionStats.dailyChargeMs(emptyList(), -3, at(2026, 12, 6, 23, 0), zone).isEmpty())
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private companion object {
        const val MINUTE = 60_000L
    }
}
