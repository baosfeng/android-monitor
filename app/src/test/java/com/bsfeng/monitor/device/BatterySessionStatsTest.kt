package com.bsfeng.monitor.device

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 充电区间 / 放电速率（纯逻辑）。
 *
 * 反向验证（改坏实现时应看到的红）：
 * - 速率改成 (end - start) / 分钟数 → 「一对 STARTED/STOPPED」那条会得到 3600 而不是 60；
 * - 开口区间不取窗口内最后一条 level → 「缺 STOPPED」那条 endLevel 会停在 25、速率变 0；
 * - 去掉「采样不在任何充电段内」的排除 → 边充边用采样那条速率为 10.9 而不是 -8；
 * - 跨度判据写成 <= 10 分钟 → 「恰好十分钟」那条会返回 null；
 * - 去掉 windowEnd 过滤 → 「窗口外记录」那条的最低电量会变成 10。
 */
class BatterySessionStatsTest {

    /** 2023-11-15T23:50:00Z：后面 +20 分钟正好跨过一个自然日，与本地时区无关。 */
    private val base = 1_700_009_220_000L
    private val minute = 60_000L
    private val hour = 3_600_000L

    @Test
    fun `空列表没有任何区间与速率`() {
        val summary = BatterySessionStats.summarize(emptyList(), windowEnd = base)

        assertTrue(summary.sessions.isEmpty())
        assertNull(summary.dischargeRatePerHour)
        assertNull(summary.lowestLevel)
        assertNull(summary.lowestAtMs)
    }

    @Test
    fun `只有STOPPED没有STARTED不成区间`() {
        val summary = BatterySessionStats.summarize(
            listOf(charging("STOPPED", base, level = 50)),
            windowEnd = base + hour,
        )

        assertTrue(summary.sessions.isEmpty())
        assertNull(summary.dischargeRatePerHour)
    }

    @Test
    fun `一对STARTED与STOPPED按每小时百分点算速率`() {
        val summary = BatterySessionStats.summarize(
            listOf(
                charging("STARTED", base, level = 20),
                charging("STOPPED", base + hour, level = 80),
            ),
            windowEnd = base + 2 * hour,
        )

        val session = summary.sessions.single()
        assertEquals(base, session.startMs)
        assertEquals(base + hour, session.endMs)
        assertEquals(20, session.startLevel)
        assertEquals(80, session.endLevel)
        assertEquals(hour, session.durationMs)
        assertFalse(session.isOpen)
        assertEquals(60.0, session.ratePerHour, 1e-9)
    }

    @Test
    fun `充电段跨零点仍按真实跨度算速率`() {
        val summary = BatterySessionStats.summarize(
            listOf(
                charging("STARTED", base, level = 20),
                charging("STOPPED", base + 20 * minute, level = 30),
            ),
            windowEnd = base + hour,
        )

        val session = summary.sessions.single()
        assertEquals(20 * minute, session.durationMs)
        assertEquals(30.0, session.ratePerHour, 1e-9)
    }

    @Test
    fun `缺STOPPED的区间用窗口末端截断并标记开口`() {
        val summary = BatterySessionStats.summarize(
            listOf(
                charging("STARTED", base + 10 * minute, level = 25),
                battery(base + 40 * minute, 40),
            ),
            windowEnd = base + hour,
        )

        val session = summary.sessions.single()
        assertEquals(base + 10 * minute, session.startMs)
        assertEquals(base + hour, session.endMs)
        assertEquals(25, session.startLevel)
        assertEquals("末端应取窗口内最后一条 level", 40, session.endLevel)
        assertEquals(50 * minute, session.durationMs)
        assertTrue(session.isOpen)
        // (40 - 25) / (50min / 60min) = 18
        assertEquals(18.0, session.ratePerHour, 1e-9)
    }

    @Test
    fun `边充边用时速率按0处理`() {
        val summary = BatterySessionStats.summarize(
            listOf(
                charging("STARTED", base, level = 50),
                charging("STOPPED", base + 30 * minute, level = 45),
            ),
            windowEnd = base + hour,
        )

        val session = summary.sessions.single()
        assertEquals(45, session.endLevel)
        assertEquals(30 * minute, session.durationMs)
        assertEquals(0.0, session.ratePerHour, 1e-9)
    }

    @Test
    fun `放电速率按首尾电量差除以时长且掉电为负`() {
        val summary = BatterySessionStats.summarize(
            listOf(battery(base, 80), battery(base + 30 * minute, 65)),
            windowEnd = base + hour,
        )

        // (65 - 80) / 0.5h = -30（计划口径是「首尾电量差」，不取绝对值）
        assertEquals(-30.0, summary.dischargeRatePerHour!!, 1e-9)
        assertEquals(65, summary.lowestLevel)
        assertEquals(base + 30 * minute, summary.lowestAtMs)
    }

    @Test
    fun `充电期间的电量采样不参与放电速率`() {
        val summary = BatterySessionStats.summarize(
            listOf(
                charging("STARTED", base, level = 50),
                battery(base + 10 * minute, 60),
                charging("STOPPED", base + 30 * minute, 90),
                battery(base + 60 * minute, 88),
                battery(base + 120 * minute, 80),
            ),
            windowEnd = base + 2 * hour,
        )

        assertEquals(1, summary.sessions.size)
        assertEquals(80.0, summary.sessions.single().ratePerHour, 1e-9)
        // 只剩 +60min(88) 与 +120min(80) 两个采样：(80 - 88) / 1h = -8
        assertEquals(-8.0, summary.dischargeRatePerHour!!, 1e-9)
    }

    @Test
    fun `放电采样不足时返回null`() {
        assertNull(
            BatterySessionStats.summarize(listOf(battery(base, 80)), windowEnd = base + hour)
                .dischargeRatePerHour,
        )
        // 两条但跨度只有 5 分钟
        assertNull(
            BatterySessionStats.summarize(
                listOf(battery(base, 80), battery(base + 5 * minute, 79)),
                windowEnd = base + hour,
            ).dischargeRatePerHour,
        )
    }

    @Test
    fun `放电跨度恰好十分钟仍给速率`() {
        val summary = BatterySessionStats.summarize(
            listOf(battery(base, 80), battery(base + 10 * minute, 75)),
            windowEnd = base + hour,
        )

        assertEquals(-30.0, summary.dischargeRatePerHour!!, 1e-9)
    }

    @Test
    fun `充电区间按时间倒序`() {
        val summary = BatterySessionStats.summarize(
            listOf(
                charging("STARTED", base, level = 10),
                charging("STOPPED", base + 10 * minute, level = 30),
                charging("STARTED", base + hour, level = 40),
                charging("STOPPED", base + hour + 10 * minute, level = 50),
            ),
            windowEnd = base + 2 * hour,
        )

        assertEquals(2, summary.sessions.size)
        assertEquals(base + hour, summary.sessions[0].startMs)
        assertEquals(base, summary.sessions[1].startMs)
    }

    @Test
    fun `窗口之外的记录不参与汇总`() {
        val summary = BatterySessionStats.summarize(
            listOf(
                charging("STARTED", base, level = 60),
                charging("STOPPED", base + 30 * minute, level = 90),
                battery(base + 90 * minute, 10),
            ),
            windowEnd = base + hour,
        )

        assertEquals(1, summary.sessions.size)
        assertEquals(60, summary.lowestLevel)
        assertEquals(base, summary.lowestAtMs)
        assertNull("窗口外只剩一条采样，不足以算速率", summary.dischargeRatePerHour)
    }

    @Test
    fun `重复的STARTED不拆段`() {
        val summary = BatterySessionStats.summarize(
            listOf(
                charging("STARTED", base, level = 20),
                charging("STARTED", base + 10 * minute, level = 30),
                charging("STOPPED", base + hour, level = 70),
            ),
            windowEnd = base + 2 * hour,
        )

        val session = summary.sessions.single()
        assertEquals(base, session.startMs)
        assertEquals(20, session.startLevel)
        assertEquals(hour, session.durationMs)
        assertEquals(50.0, session.ratePerHour, 1e-9)
    }

    @Test
    fun `缺失level时回落到最近一次电量`() {
        val summary = BatterySessionStats.summarize(
            listOf(
                battery(base, 40),
                chargingWithoutLevel("STARTED", base + 10 * minute),
                chargingWithoutLevel("STOPPED", base + 40 * minute),
            ),
            windowEnd = base + hour,
        )

        val session = summary.sessions.single()
        assertEquals(40, session.startLevel)
        assertEquals(40, session.endLevel)
        assertEquals(30 * minute, session.durationMs)
        assertEquals(0.0, session.ratePerHour, 1e-9)
    }

    private fun charging(action: String, ts: Long, level: Int): Record = Record(
        id = "charging-$action-$ts",
        type = RecordType.CHARGING,
        action = action,
        timestamp = ts,
        label = "充电",
        detail = mapOf("level" to level.toString()),
    )

    private fun chargingWithoutLevel(action: String, ts: Long): Record = Record(
        id = "charging-$action-$ts",
        type = RecordType.CHARGING,
        action = action,
        timestamp = ts,
        label = "充电",
    )

    private fun battery(ts: Long, level: Int): Record = Record(
        id = "battery-$ts",
        type = RecordType.BATTERY,
        action = "CHANGED",
        timestamp = ts,
        label = "电量",
        detail = mapOf("level" to level.toString()),
    )
}
