package com.bsfeng.monitor.ui

// s01 概览「设备使用」卡的数据装配（原型 s01-device / OverviewDeviceCard）。
//
// 为什么概览自己要查一遍：概览 VM 只统计事件量，没有 APP_USAGE 时长、充电区间与流量聚合。
// 这里一次查 8 天 APP_USAGE（今日 + 昨日 + 近 7 日迷你柱共用同一批记录）、今日 CHARGING、
// 今日 SCREEN(UNLOCKED)，流量走 NetworkStatsManager。查询失败时对应字段留 null / 0，
// 卡片写「—」而不是伪造一个数字。

import android.content.Context
import com.bsfeng.monitor.core.di.serviceContainer
import com.bsfeng.monitor.device.BatterySessionStats
import com.bsfeng.monitor.device.NetworkTrafficReader
import com.bsfeng.monitor.device.UsageAggregation
import com.bsfeng.monitor.domain.model.RecordType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * 概览设备卡的一次快照。
 *
 * [weekScreenMs] 是近 7 日（含今天）逐日屏幕时长，末位 = 今天；
 * [trafficBytes] 为 null 表示没有「用量访问」权限或读失败，卡片显示「—」。
 */
internal data class DeviceCardState(
    val todayScreenMs: Long = 0L,
    val yesterdayScreenMs: Long = 0L,
    val weekScreenMs: List<Long> = List(7) { 0L },
    val chargeMsToday: Long = 0L,
    val chargeCountToday: Int = 0,
    val trafficBytes: Long? = null,
    /** 读完第一轮（无论成败）后置 true：之前不渲染数字，避免闪一下 0。 */
    val loaded: Boolean = false,
) {
    /** 今天没有 APP_USAGE 记录即视为无数据（不画 0 值假图表）。 */
    val hasData: Boolean get() = todayScreenMs > 0L

    /** 今日与昨日的屏幕时长差；正数=今天用得更久。 */
    val deltaMinutes: Long get() = (todayScreenMs - yesterdayScreenMs) / 60_000L
}

/** 查一次概览设备卡所需的数据；任何一块失败都只影响它自己。 */
internal suspend fun loadDeviceCard(context: Context): DeviceCardState = withContext(Dispatchers.IO) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val now = System.currentTimeMillis()
    val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
    // 8 天：近 7 日迷你柱 + 昨日对比（今天占第 8 天）
    val weekStart = today.minusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
    val store = context.applicationContext.serviceContainer.recordStore

    val usageDaily = runCatching {
        val records = store.queryByType(RecordType.APP_USAGE, weekStart, now)
        UsageAggregation.dailyTotals(records, 8, now, zone).map { it.durationMs }
    }.getOrDefault(List(8) { 0L })

    val charge = runCatching {
        val records = store.queryByType(RecordType.CHARGING, todayStart, now)
        val sessions = BatterySessionStats.summarize(records, now).sessions
        // 跨越零点的进行中充电段只统计今天这一段
        val ms = sessions.sumOf { maxOf(0L, it.endMs - maxOf(it.startMs, todayStart)) }
        ms to sessions.count { it.startMs >= todayStart || it.endMs > todayStart }
    }.getOrDefault(0L to 0)

    val traffic = runCatching {
        NetworkTrafficReader(context.applicationContext).read(todayStart, now)
            .sumOf { it.mobileBytes + it.wifiBytes }
    }.getOrNull()

    DeviceCardState(
        todayScreenMs = usageDaily.lastOrNull() ?: 0L,
        yesterdayScreenMs = usageDaily.getOrNull(6) ?: 0L,
        weekScreenMs = usageDaily.takeLast(7),
        chargeMsToday = charge.first,
        chargeCountToday = charge.second,
        trafficBytes = traffic,
        loaded = true,
    )
}
