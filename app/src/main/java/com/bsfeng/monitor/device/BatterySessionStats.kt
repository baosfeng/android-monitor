package com.bsfeng.monitor.device

import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType

/**
 * 一段充电区间：`CHARGING STARTED` 与紧邻的 `CHARGING STOPPED` 配对。
 *
 * [isOpen] 表示窗口末端被截断（区间内没等到 STOPPED），此时 [endMs] = 窗口末端。
 */
data class ChargeSession(
    val startMs: Long,
    val endMs: Long,
    val startLevel: Int,
    val endLevel: Int,
    val isOpen: Boolean,
) {
    val durationMs: Long get() = endMs - startMs

    /**
     * 每小时充进多少百分点。
     *
     * 边充边用（[endLevel] <= [startLevel]）按 0 处理：照算会得到负速率或 0 速率，
     * 上屏只会给出「越充越少」这类误导性结论。时长为 0 时同样返回 0。
     */
    val ratePerHour: Double
        get() {
            if (durationMs <= 0L || endLevel <= startLevel) return 0.0
            return (endLevel - startLevel) / (durationMs / 3_600_000.0)
        }
}

/**
 * 电池概况。
 *
 * [sessions] 时间倒序（最近的充电段在前）；[dischargeRatePerHour] 是「首尾电量差 / 小时」，
 * 掉电时为**负值**（口径逐字按计划：不取绝对值），采样不足时 null；
 * [lowestLevel] / [lowestAtMs] 是窗口内观测到的最低电量及其时刻。
 */
data class BatterySummary(
    val sessions: List<ChargeSession>,
    val dischargeRatePerHour: Double?,
    val lowestLevel: Int?,
    val lowestAtMs: Long?,
)

/**
 * 充电区间 / 放电速率（纯函数，无 Android 依赖）。
 *
 * 输入是调用方按窗口查回的 [Record]；[summarize] 只认 `CHARGING` 的 STARTED / STOPPED
 * 与 `BATTERY` 的 CHANGED（两者都带 `detail["level"]`，电量百分比字符串），其余类型不参与。
 */
object BatterySessionStats {

    /** 放电速率的最小跨度：更短的窗口里 1% 的电量台阶会把速率放大成噪声。 */
    const val MIN_DISCHARGE_SPAN_MS = 10 * 60_000L

    private const val ACTION_STARTED = "STARTED"
    private const val ACTION_STOPPED = "STOPPED"
    private const val ACTION_CHANGED = "CHANGED"

    private val SESSION_ORDER =
        compareByDescending<ChargeSession> { it.startMs }.thenByDescending { it.endMs }

    /**
     * 汇总 [windowEnd] 之前的充电段、放电速率与最低电量。
     *
     * 晚于 [windowEnd] 的记录直接丢弃：开放区间要靠窗口末端截断，混进窗口外的记录会让
     * [ChargeSession.endLevel] 与最低电量取到未来值。
     */
    fun summarize(records: List<Record>, windowEnd: Long): BatterySummary {
        val windowed = records.filter { it.timestamp <= windowEnd }
            .sortedWith(compareBy({ it.timestamp }, { it.id }))

        val sessions = buildSessions(windowed, windowEnd)
        val dischargeSamples = batterySamples(windowed)
            .filter { (ts, _) -> sessions.none { ts in it.startMs..it.endMs } }
        val lowest = lowestLevel(windowed)

        return BatterySummary(
            sessions = sessions.sortedWith(SESSION_ORDER),
            dischargeRatePerHour = dischargeRate(dischargeSamples),
            lowestLevel = lowest?.second,
            lowestAtMs = lowest?.first,
        )
    }

    // ─────────────────────────── 充电区间 ───────────────────────────

    private fun buildSessions(records: List<Record>, windowEnd: Long): List<ChargeSession> {
        val sessions = mutableListOf<ChargeSession>()
        var openStartMs = -1L
        var openStartLevel = 0
        for (record in records) {
            if (record.type != RecordType.CHARGING) continue
            when (record.action) {
                ACTION_STARTED -> if (openStartMs < 0L) {
                    // 重复的 STARTED（重连广播）不另起一段：中间没有 STOPPED 的插拔看不出边界，
                    // 另起一段会把一次长充电拆成两段、各算一次速率。
                    openStartMs = record.timestamp
                    openStartLevel = record.levelOrNull()
                        ?: lastLevelAtOrBefore(records, record.timestamp)
                        ?: 0
                }

                ACTION_STOPPED -> if (openStartMs >= 0L) {
                    sessions += ChargeSession(
                        startMs = openStartMs,
                        endMs = record.timestamp,
                        startLevel = openStartLevel,
                        endLevel = record.levelOrNull()
                            ?: lastLevelAtOrBefore(records, record.timestamp)
                            ?: openStartLevel,
                        isOpen = false,
                    )
                    openStartMs = -1L
                }
            }
        }
        if (openStartMs >= 0L) {
            sessions += ChargeSession(
                startMs = openStartMs,
                endMs = windowEnd,
                startLevel = openStartLevel,
                endLevel = lastLevelAtOrBefore(records, windowEnd) ?: openStartLevel,
                isOpen = true,
            )
        }
        return sessions
    }

    // ─────────────────────────── 放电速率与最低电量 ───────────────────────────

    /** 未充电期间的 BATTERY CHANGED 采样，时间升序。 */
    private fun batterySamples(records: List<Record>): List<Pair<Long, Int>> =
        records.filter { it.type == RecordType.BATTERY && it.action == ACTION_CHANGED }
            .mapNotNull { record -> record.levelOrNull()?.let { record.timestamp to it } }

    /** 首尾电量差 / 时长；采样 < 2 条或跨度 < [MIN_DISCHARGE_SPAN_MS] 返回 null。 */
    private fun dischargeRate(sortedSamples: List<Pair<Long, Int>>): Double? {
        if (sortedSamples.size < 2) return null
        val (startMs, startLevel) = sortedSamples.first()
        val (endMs, endLevel) = sortedSamples.last()
        val span = endMs - startMs
        if (span < MIN_DISCHARGE_SPAN_MS) return null
        return (endLevel - startLevel) / (span / 3_600_000.0)
    }

    /** 窗口内最低电量（BATTERY / CHARGING 里带 level 的记录）；并列取最早一条。 */
    private fun lowestLevel(records: List<Record>): Pair<Long, Int>? {
        var best: Pair<Long, Int>? = null
        for (record in records) {
            if (record.type != RecordType.BATTERY && record.type != RecordType.CHARGING) continue
            val level = record.levelOrNull() ?: continue
            if (best == null || level < best.second) best = record.timestamp to level
        }
        return best
    }

    /** 时间序上不晚于 [atMs] 的最后一条带合法 level 的 BATTERY / CHARGING 记录的电量。 */
    private fun lastLevelAtOrBefore(records: List<Record>, atMs: Long): Int? {
        for (i in records.indices.reversed()) {
            val record = records[i]
            if (record.timestamp > atMs) continue
            if (record.type != RecordType.BATTERY && record.type != RecordType.CHARGING) continue
            record.levelOrNull()?.let { return it }
        }
        return null
    }

    /** `detail["level"]` 是电量百分比字符串；缺失或非数字返回 null（不猜成 0）。 */
    private fun Record.levelOrNull(): Int? = detail?.get("level")?.trim()?.toIntOrNull()
}
