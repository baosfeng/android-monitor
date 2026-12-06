package com.bsfeng.monitor.ui.device

// s29 设备使用页的数据入口。
//
// 三块数据三个来源（不建新表，全是已有数据的聚合视图，口径见
// docs/superpowers/plans/2026-12-06-设备使用与事件钻取.md）：
//   应用时长 = records 里 APP_USAGE 的 duration 之和（DeviceUsageStats）；
//   分应用流量 = NetworkStatsManager 按 uid 汇总后映射包名（NetworkTrafficReader + TrafficPackageResolver）；
//   充电区间 / 放电速率 = CHARGING STARTED/STOPPED + BATTERY CHANGED（BatterySessionStats）。
//
// 档位与窗口：今日 / 近 7 日 / 近 30 日都按**自然日**切（今天 0 点到现在、往前 6/29 天的 0 点），
// 不用「最近 24 小时」—— 用户看到的「今日」要与日历一致，跨零点后归零。
// 电池卡固定近 7 日：电是跨天连续量，按「今日」切会把整晚待机切成两半。

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bsfeng.monitor.core.di.serviceContainer
import com.bsfeng.monitor.device.AppTraffic
import com.bsfeng.monitor.device.AppUsage
import com.bsfeng.monitor.device.BatterySessionStats
import com.bsfeng.monitor.device.BatterySummary
import com.bsfeng.monitor.device.ChargeSession
import com.bsfeng.monitor.device.DeviceUsageStats
import com.bsfeng.monitor.device.NetworkTrafficReader
import com.bsfeng.monitor.device.RawTraffic
import com.bsfeng.monitor.device.TrafficPackageResolver
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.util.SpecialAccessState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** 统计档位：今日 / 近 7 日 / 近 30 日。[key] 只用于锚点与列表 key，不上屏。 */
enum class UsagePeriod(val key: String, val label: String) {
    DAY("day", "今日"),
    WEEK("week", "近 7 日"),
    MONTH("month", "近 30 日"),
}

/**
 * 页面状态。
 *
 * [usage] / [traffic] 只放排行前 [RANK_LIMIT] 行；「其余 N 个应用」由
 * [usageRestCount] + [usageRestMs] 单独给，避免为了算一句说明把全量明细塞进 UI 状态。
 * 电池固定近 7 日（与档位无关），档位只影响 KPI 里的「充电」两格。
 */
data class DeviceUsageUiState(
    val period: UsagePeriod = UsagePeriod.DAY,
    val loading: Boolean = true,
    val error: String? = null,
    val usage: List<AppUsage> = emptyList(),
    val traffic: List<AppTraffic> = emptyList(),
    val battery: BatterySummary = EMPTY_BATTERY,
    val totalUsageMs: Long = 0L,
    /** 排行之外还有几个应用（按包名去重），以及它们合计多久。 */
    val usageRestCount: Int = 0,
    val usageRestMs: Long = 0L,
    /** 本档窗口内的充电时长与次数（近 30 日要单独查 CHARGING 才够长）。 */
    val chargeDurationMs: Long = 0L,
    val chargeCount: Int = 0,
    /** 仍未闭合的充电段数（一直插着电：时长不可信，KPI 只把闭合段计入时长）。 */
    val chargeOpenCount: Int = 0,
    /** 本档窗口内的流量合计：移动 / WiFi 分开（无授权时都是 0，不报错）。 */
    val trafficMobileBytes: Long = 0L,
    val trafficWifiBytes: Long = 0L,
    /** 是否已授予「使用情况访问」：没有授权时流量为空且不报错，空态才给授权 CTA。 */
    val hasUsageAccess: Boolean = false,
    /** 本次查询的时刻：相对时间文案（今天 / 昨天）与开放区间共用同一把尺。 */
    val loadedAt: Long = 0L,
) {
    /** 三块都空才算空态：只有流量没数据不算空（时长与电池仍能看）。 */
    val isEmpty: Boolean get() = usage.isEmpty() && traffic.isEmpty() && battery.sessions.isEmpty()
}

/** 排行条数（原型 s29「Top 8」）。 */
internal const val RANK_LIMIT = 8

/** 读库失败时给用户看的概括；异常原文只进日志，不上屏。 */
private const val LOAD_ERROR_TEXT = "设备数据读取失败"

private val EMPTY_BATTERY = BatterySummary(
    sessions = emptyList(),
    dischargeRatePerHour = null,
    lowestLevel = null,
    lowestAtMs = null,
)

class DeviceUsageViewModel(app: Application) : AndroidViewModel(app) {

    private val recordStore = app.serviceContainer.recordStore
    private val trafficReader = NetworkTrafficReader(app)
    private val packageResolver = TrafficPackageResolver(app)

    private val _state = MutableStateFlow(DeviceUsageUiState())
    val state: StateFlow<DeviceUsageUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    /** 切档：先改档位再查（段控件的选中态立刻跟随），查询结果回来时按档位对齐。 */
    fun setPeriod(period: UsagePeriod) {
        if (_state.value.period == period) return
        _state.value = _state.value.copy(period = period)
        refresh()
    }

    /** 重新加载当前档位（错态重试 / 从系统授权页回来后调用）。 */
    fun refresh() {
        val period = _state.value.period
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { query(period) } }
            result.onSuccess { snapshot ->
                // 期间用户又切了档：这次结果作废（不能拿旧档的数据盖新档的选中态）
                _state.update { current ->
                    if (current.period == period) snapshot else current
                }
            }.onFailure {
                _state.update { current ->
                    if (current.period == period) {
                        current.copy(loading = false, error = LOAD_ERROR_TEXT)
                    } else {
                        current
                    }
                }
            }
        }
    }

    private fun query(period: UsagePeriod): DeviceUsageUiState {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val todayStart = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val start = windowStart(period, todayStart, zone)

        // ① 应用时长（含缺包名的记录：它们是真实前台时间，计入总量但不进排行）
        val usageRecords = recordStore.queryByType(RecordType.APP_USAGE, start, now)
        val usage = DeviceUsageStats.rankUsage(usageRecords, RANK_LIMIT)
        val totalUsageMs = DeviceUsageStats.totalUsageMs(usageRecords)
        val distinctAppCount = distinctPackages(usageRecords)
        val rankedMs = usage.sumOf { it.durationMs }

        // ② 充电 / 耗电：卡固定近 7 日；KPI 的「充电」按档位窗口算（近 30 日要额外查一段）
        // 电池窗口 = 「近 7 日」档的窗口：卡与 WEEK 档同口径，不再单独定义第二个窗口常量
        val batteryStart = windowStart(UsagePeriod.WEEK, todayStart, zone)
        val batteryRecords = recordStore.queryByType(RecordType.CHARGING, batteryStart, now) +
            recordStore.queryByType(RecordType.BATTERY, batteryStart, now)
        val battery = BatterySessionStats.summarize(batteryRecords, now)
        // 「充电」KPI = 本档窗口内**开始**的充电区间（跨零点的那段归属开始日，与电池卡同口径）
        val periodSessions = when (period) {
            UsagePeriod.DAY, UsagePeriod.WEEK -> battery.sessions.filter { it.startMs >= start }
            UsagePeriod.MONTH -> chargeSessionsBetween(start, now)
        }

        val traffic = readTraffic(start, now)
        return DeviceUsageUiState(
            period = period,
            loading = false,
            error = null,
            usage = usage,
            traffic = traffic.top,
            trafficMobileBytes = traffic.mobileBytes,
            trafficWifiBytes = traffic.wifiBytes,
            battery = battery,
            totalUsageMs = totalUsageMs,
            usageRestCount = (distinctAppCount - usage.size).coerceAtLeast(0),
            usageRestMs = (totalUsageMs - rankedMs).coerceAtLeast(0L),
            // 只累加已闭合区间：一直插着电的那段 durationMs 会一路涨到「143 小时」，
            // 而它其实早就满了 —— 这类区间上屏只表示「进行中」，不进合计时长
            chargeDurationMs = periodSessions.filter { !it.isOpen }.sumOf { it.durationMs },
            chargeCount = periodSessions.size,
            chargeOpenCount = periodSessions.count { it.isOpen },
            hasUsageAccess = SpecialAccessState.hasUsageAccess(getApplication()),
            loadedAt = now,
        )
    }

    /** 本档窗口起点：今天 0 点 / 往前 6 天 / 往前 29 天的 0 点（按日历回推，DST 日不会偏一天）。 */
    private fun windowStart(period: UsagePeriod, todayStart: Long, zone: ZoneId): Long {
        val daysBack = when (period) {
            UsagePeriod.DAY -> 0L
            UsagePeriod.WEEK -> 6L
            UsagePeriod.MONTH -> 29L
        }
        if (daysBack == 0L) return todayStart
        return LocalDate.now(zone).minusDays(daysBack).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** 近 30 日档的充电区间：单独查一段更长的 CHARGING（电池卡仍只用近 7 日）。 */
    private fun chargeSessionsBetween(startMs: Long, endMs: Long): List<ChargeSession> {
        val charging = recordStore.queryByType(RecordType.CHARGING, startMs, endMs)
        if (charging.isEmpty()) return emptyList()
        val battery = recordStore.queryByType(RecordType.BATTERY, startMs, endMs)
        return BatterySessionStats.summarize(charging + battery, endMs).sessions
            .filter { it.startMs >= startMs }
    }

    /**
     * 分应用流量：uid 汇总 → 包名 → 移动 / WiFi 分开。
     *
     * 先按 transport 各解析一次再合并，而不是把两列先相加：`resolve` 的口径是
     * 「一个 uid 一份字节」，混在一起就再也拆不回移动 / WiFi。
     * 无权限 / 系统返回空时 [NetworkTrafficReader.read] 给空表 → 这里返回空快照且不报错。
     */
    private fun readTraffic(startMs: Long, endMs: Long): TrafficSnapshot {
        val raw: List<RawTraffic> = trafficReader.read(startMs, endMs)
        if (raw.isEmpty()) return TrafficSnapshot(emptyList(), 0L, 0L)
        val mobile = packageResolver.resolve(raw.associate { it.uid to it.mobileBytes })
        val wifi = packageResolver.resolve(raw.associate { it.uid to it.wifiBytes })
        // KPI 要的是全量合计（含查不到包名的 uid），排行只取前 RANK_LIMIT 行
        val all = (mobile.keys + wifi.keys)
            .distinct()
            .map { pkg ->
                AppTraffic(
                    packageName = pkg,
                    appName = packageResolver.appNameOf(pkg),
                    mobileBytes = mobile[pkg] ?: 0L,
                    wifiBytes = wifi[pkg] ?: 0L,
                )
            }
            .filter { it.totalBytes > 0L }
            .sortedWith(compareByDescending<AppTraffic> { it.totalBytes }.thenBy { it.packageName })
        return TrafficSnapshot(
            top = all.take(RANK_LIMIT),
            mobileBytes = raw.sumOf { it.mobileBytes.coerceAtLeast(0L) },
            wifiBytes = raw.sumOf { it.wifiBytes.coerceAtLeast(0L) },
        )
    }

    /** 一次流量查询的结果：排行前 N 行 + 全量合计（KPI 用全量，排行只放前 N）。 */
    private data class TrafficSnapshot(
        val top: List<AppTraffic>,
        val mobileBytes: Long,
        val wifiBytes: Long,
    )

    /** 有包名的应用数（排行「其余 N 个」的分母）。 */
    private fun distinctPackages(records: List<Record>): Int = records.asSequence()
        .filter { it.type == RecordType.APP_USAGE }
        .mapNotNull { it.detail?.get("package_name")?.trim()?.takeIf { pkg -> pkg.isNotEmpty() } }
        .distinct()
        .count()
}
