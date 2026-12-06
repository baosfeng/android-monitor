package com.bsfeng.monitor.ui.device

// s29 设备使用页的数据入口。
//
// 三块数据三个来源（不建新表，全是已有数据的聚合视图，口径见
// docs/superpowers/plans/2026-12-06-设备使用与事件钻取.md）：
//   应用时长 = records 里 APP_USAGE 的 duration 之和（DeviceUsageStats + UsageAggregation）；
//   分应用流量 = NetworkStatsManager 按 uid 汇总后映射包名（NetworkTrafficReader + TrafficPackageResolver）；
//   充电区间 / 放电速率 = CHARGING STARTED/STOPPED + BATTERY CHANGED（BatterySessionStats）。
//
// 档位与窗口：今日 / 近 7 日 / 近 30 日都按**自然日**切（今天 0 点到现在、往前 6/29 天的 0 点），
// 不用「最近 24 小时」—— 用户看到的「今日」要与日历一致，跨零点后归零。
// 电池卡固定近 7 日：电是跨天连续量，按「今日」切会把整晚待机切成两半。
//
// 读库次数固定 4 次（APP_USAGE / CHARGING / BATTERY 各一次 + 流量一次），与档位无关：
// 一律查满 30 日，再在内存里按本档窗口切。省下的不是毫秒数，是「切档要重扫一遍全表」这件事本身。

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bsfeng.monitor.core.di.serviceContainer
import com.bsfeng.monitor.device.AppTraffic
import com.bsfeng.monitor.device.AppUsage
import com.bsfeng.monitor.device.BatterySessionStats
import com.bsfeng.monitor.device.BatterySummary
import com.bsfeng.monitor.device.DailyTotal
import com.bsfeng.monitor.device.DeviceUsageStats
import com.bsfeng.monitor.device.MIN_DRAIN_RATE_PER_HOUR
import com.bsfeng.monitor.device.NetworkTrafficReader
import com.bsfeng.monitor.device.PartTotals
import com.bsfeng.monitor.device.RawTraffic
import com.bsfeng.monitor.device.TrafficPackageResolver
import com.bsfeng.monitor.device.UsageAggregation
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
enum class UsagePeriod(val key: String, val label: String, val days: Int) {
    DAY("day", "今日", 1),
    WEEK("week", "近 7 日", 7),
    MONTH("month", "近 30 日", 30),
}

/**
 * 页面状态。
 *
 * [usage] 只放排行前 [APP_RANK_DATA_LIMIT] 行：「展开其余应用」要能真的摊开，
 * 所以数据侧留得比首屏 5 行多一些；再往后的应用用 [usageDistinctCount] 与
 * [totalUsageMs] 合成一句「其余 N 个应用」，不把全量明细塞进 UI 状态。
 * 电池固定近 7 日（与档位无关），档位只影响三格 KPI 与两张卡。
 */
data class DeviceUsageUiState(
    val period: UsagePeriod = UsagePeriod.DAY,
    val loading: Boolean = true,
    val error: String? = null,
    /** 应用时长排行（前 [APP_RANK_DATA_LIMIT] 名）。 */
    val usage: List<AppUsage> = emptyList(),
    /** 本档窗口内有前台记录的应用总数（「其余 N 个」的分母，含排行之外的）。 */
    val usageDistinctCount: Int = 0,
    /** 分应用流量排行（前 [TRAFFIC_RANK_LIMIT] 名）。 */
    val traffic: List<AppTraffic> = emptyList(),
    /** 充电与耗电卡：固定近 7 日口径。 */
    val battery: BatterySummary = EMPTY_BATTERY,
    /** 本档窗口内的前台时长合计。 */
    val totalUsageMs: Long = 0L,
    /** 近 7 日前台时长合计：今日档的「较 7 日均值」徽标拿它算均值。 */
    val weekTotalUsageMs: Long = 0L,
    /** 本档窗口内按本地小时聚合的 24 格（热条与今日档趋势柱共用）。 */
    val hourlyMs: List<Long> = List(UsageAggregation.HOURS_PER_DAY) { 0L },
    /** 本档窗口内按自然日聚合（今日 1 点 / 7 日 7 点 / 30 日 30 点，缺失天补 0）。 */
    val dailyMs: List<DailyTotal> = emptyList(),
    /** 上午（6–11）/ 下午（12–17）/ 晚上（18–23）三段合计；凌晨只进合计。 */
    val partTotals: PartTotals = PartTotals(0L, 0L, 0L),
    /** 本档窗口内使用时长最高的那个小时（0..23）；没有记录时为 null。 */
    val peakHourIndex: Int? = null,
    /** 本档窗口内的充电时长与次数（近 30 日要单独查一段）。 */
    val chargeDurationMs: Long = 0L,
    val chargeCount: Int = 0,
    /** 仍未闭合的充电段数（一直插着电：时长不可信，KPI 只把闭合段计入时长）。 */
    val chargeOpenCount: Int = 0,
    /** 近 7 日充电柱（按自然日切开，只算已闭合的段）。 */
    val batteryDailyMs: List<Long> = emptyList(),
    /** 近 7 日充电合计（= [batteryDailyMs] 之和）。 */
    val batteryTotalMs: Long = 0L,
    /** 本档窗口内的放电速率（掉电为负值）；采样不足时 null。 */
    val drainRatePerHour: Double? = null,
    /** 本档窗口内观测到的最低电量：只报窗口内的值，不拿近 7 日的数冒充今日。 */
    val lowestLevel: Int? = null,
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

    /** 今日档的「较 7 日均值」差值（毫秒）；7 / 30 日档没有这个含义。 */
    val dayDeltaVsWeekAverageMs: Long?
        get() = if (period == UsagePeriod.DAY) totalUsageMs - weekTotalUsageMs / UsagePeriod.WEEK.days else null

    /** 7 日窗口里是否有「今天以前」的数据：没有就说明还没形成对比基数，不显示差值徽标。 */
    val hasWeekHistory: Boolean get() = weekTotalUsageMs > totalUsageMs
}

/** 排行数据侧上限：首屏 5 行，展开后最多摊到 20 行。 */
internal const val APP_RANK_DATA_LIMIT = 20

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
        val weekStart = windowStart(UsagePeriod.WEEK, todayStart, zone)
        val monthStart = windowStart(UsagePeriod.MONTH, todayStart, zone)

        // ① 应用时长：一次查满 30 日，档位窗口与「近 7 日合计」都在内存里切
        val usageAll = recordStore.queryByType(RecordType.APP_USAGE, monthStart, now)
        val periodUsage = inWindow(usageAll, start)
        val weekUsage = inWindow(usageAll, weekStart)
        val usage = DeviceUsageStats.rankUsage(periodUsage, APP_RANK_DATA_LIMIT)
        val totalUsageMs = DeviceUsageStats.totalUsageMs(periodUsage)
        val hourly = UsageAggregation.hourlyBuckets(periodUsage, zone)

        // ② 充电 / 耗电：卡固定近 7 日；KPI 的两格按档位窗口算
        val chargingAll = recordStore.queryByType(RecordType.CHARGING, monthStart, now)
        val batteryAll = recordStore.queryByType(RecordType.BATTERY, monthStart, now)
        val periodBattery = BatterySessionStats.summarize(inWindow(chargingAll + batteryAll, start), now)
        val battery = if (start <= weekStart) {
            periodBattery
        } else {
            BatterySessionStats.summarize(inWindow(chargingAll + batteryAll, weekStart), now)
        }
        // 「充电」KPI = 本档窗口内开始 / 结束的区间（跨零点的那段归属开始日，与电池卡同口径）
        val periodSessions = periodBattery.sessions
        val closedSessions = periodSessions.filter { !it.isOpen }
        // 近 7 日充电柱含进行中的段：summarize 已把开放区间的 endMs 截到 now，
        // 所以「今天」那根只会涨到当前时刻，不会像未截断时那样涨到「143 小时」。
        val batteryDailyMs = BatterySessionStats.dailyChargeMs(
            battery.sessions,
            UsagePeriod.WEEK.days,
            now,
            zone,
        )

        val traffic = readTraffic(start, now)
        return DeviceUsageUiState(
            period = period,
            loading = false,
            error = null,
            usage = usage,
            usageDistinctCount = distinctPackages(periodUsage),
            traffic = traffic.top,
            trafficMobileBytes = traffic.mobileBytes,
            trafficWifiBytes = traffic.wifiBytes,
            battery = battery,
            totalUsageMs = totalUsageMs,
            weekTotalUsageMs = DeviceUsageStats.totalUsageMs(weekUsage),
            hourlyMs = hourly,
            dailyMs = UsageAggregation.dailyTotals(periodUsage, period.days, now, zone),
            partTotals = UsageAggregation.partTotals(hourly),
            peakHourIndex = UsageAggregation.peakIndex(hourly),
            // 含进行中的段（endMs 已截到 now）：合计与时间轴的实色段、充电柱最后一根同口径，
            // 不会出现「段在长、合计不涨」
            chargeDurationMs = periodSessions.sumOf { it.durationMs },
            chargeCount = periodSessions.size,
            chargeOpenCount = periodSessions.count { it.isOpen },
            batteryDailyMs = batteryDailyMs,
            batteryTotalMs = batteryDailyMs.sum(),
            // 速率接近 0 时不写「0.0%/h」：一直插电的窗口里几乎没有放电采样，
            // 那个 0 是「测不出来」，不是「不掉电」——给 null 让界面显示「—」
            drainRatePerHour = periodBattery.dischargeRatePerHour
                ?.takeIf { kotlin.math.abs(it) >= MIN_DRAIN_RATE_PER_HOUR },
            lowestLevel = periodBattery.lowestLevel,
            hasUsageAccess = SpecialAccessState.hasUsageAccess(getApplication()),
            loadedAt = now,
        )
    }

    /** 本档窗口起点：今天 0 点 / 往前 6 天 / 往前 29 天的 0 点（按日历回推，DST 日不会偏一天）。 */
    private fun windowStart(period: UsagePeriod, todayStart: Long, zone: ZoneId): Long {
        val daysBack = period.days - 1L
        if (daysBack == 0L) return todayStart
        return LocalDate.now(zone).minusDays(daysBack).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** 只留下窗口内的记录（列表本身已是 30 日窗口，这里按档位再收一次）。 */
    private fun inWindow(records: List<Record>, fromMs: Long): List<Record> =
        records.filter { it.timestamp >= fromMs }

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
        // KPI 要的是全量合计（含查不到包名的 uid），排行只取前 TRAFFIC_RANK_LIMIT 行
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
            top = all.take(TRAFFIC_RANK_LIMIT),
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
