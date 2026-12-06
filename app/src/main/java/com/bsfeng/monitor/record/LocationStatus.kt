package com.bsfeng.monitor.record

// 从 LocationCollector 拆出：采集状态快照（只读 API，供设置页自检与日志）。
// 只暴露数据，不碰 UI：设置页要展示什么由调用方决定。

/**
 * 最近一次采样失败的原因。
 *
 * 枚举而不是自由文本：设置页可以据此给出可执行的提示（未授权 -> 去开权限；精度不足 -> 换个地方再试），
 * 而日志里仍会带自由文本细节（[LocationStatus.lastFailureDetail]）。
 */
enum class LocationFailureReason {
    /** 上一次采样成功（或还没有失败过）。 */
    NONE,

    /** 未授权（只有前台定位时后台也拿不到点，见 [LocationPermissionStatus]）。 */
    PERMISSION,

    /** 按模式节流中 / 已有主动定位在飞 / 首次成功前退避未到：都不是故障，只是这次不发令。 */
    THROTTLED,

    /** 主动定位在预算内没拿到可用点（Doze / 室内 / provider 全关）。 */
    ACTIVE_FIX_TIMEOUT,

    /** 点位精度不够（低置信且没有更优位置可覆盖，或差到直接丢弃）。 */
    LOW_CONFIDENCE,

    /** 没有可用的 LocationManager / 订阅源（极少见：模拟器或 ROM 裁剪）。 */
    SOURCE_UNAVAILABLE,

    /** 底层抛异常（SecurityException / IllegalArgumentException），已兜底。 */
    EXCEPTION,
}

/**
 * 前台服务侧的可观测信号（壳化判据的输入，同时供自检展示）。
 *
 * 为什么把它并进 [LocationStatus] 而不是让展示层自己读 [LocationGateState]：
 * 展示层只拿到「门禁态非 null」就会显示「一切正常」，而真机壳化时那个字段照样是 SLEEPING ——
 * 自检必须与心跳读**同一份**健康判定，否则面板与行为会再次分裂。
 */
data class ServiceSignals(
    /** 服务健康档（[ServiceHealthJudge.judge] 的结果）。 */
    val health: ServiceHealth = ServiceHealth.NOT_RUNNING,
    /** ticker 已经多少毫秒没拍过（0 = 从没拍过 / 服务没跑）。 */
    val tickerIdleMs: Long = 0L,
    /** 服务成功进前台的累计次数；0 = 从没进过前台。 */
    val startForegroundCount: Int = 0,
    /** 最近观测到的前台身份；null = 读不到。 */
    val foregroundAlive: Boolean? = null,
)

/**
 * 采集器的只读状态快照。
 *
 * [msSinceLastSuccess] 是「掉线」最直接的度量：用户看到「最后成功定位 3 分钟前」比看到
 * 「没有任何点」可诊断得多。[subscriptionActive] / [subscriptionIntervalMs] 用来判断
 * 持续订阅通道是否真的活着（静默超时会被重建，见 LocationSubscriptionSupervisor）。
 */
data class LocationStatus(
    val lastSuccessAtMs: Long? = null,
    val msSinceLastSuccess: Long? = null,
    val lastFailure: LocationFailureReason = LocationFailureReason.NONE,
    val lastFailureDetail: String? = null,
    val subscriptionActive: Boolean = false,
    val subscriptionIntervalMs: Long? = null,
    val subscriptionSilentMs: Long? = null,
    val mode: SampleMode = SampleMode.STILL,
    val intervalMs: Long = LocationPace.STILL_INTERVAL_MS,
    val lastProvider: String? = null,
    val lastAccuracyMeters: Float? = null,
    val confidence: FixConfidence? = null,
    val service: ServiceSignals = ServiceSignals(),
) {
    /** 一行可读摘要，供 LocationCollector 日志与设置页自检直接使用。 */
    fun summary(): String {
        val subscription = if (subscriptionActive) "活跃" else "未建立"
        val intervalSuffix = subscriptionIntervalMs?.let { "(" + (it / 1000) + "s)" } ?: ""
        val lastSuccess = msSinceLastSuccess?.let { (it / 1000).toString() + "s 前" } ?: "从未"
        val provider = lastProvider?.let { " provider=" + it } ?: ""
        val accuracy = lastAccuracyMeters?.let { " accuracy=" + it } ?: ""
        val confidenceText = confidence?.let { " 置信=" + it } ?: ""
        return "订阅=" + subscription + intervalSuffix +
            " 模式=" + mode + " 间隔=" + (intervalMs / 1000) + "s" +
            " 上次成功=" + lastSuccess +
            " 失败原因=" + lastFailure + provider + accuracy + confidenceText
    }
}

/**
 * 采集健康状态的可变持有者（采集器内部用）。
 *
 * 抽成独立类只为让 [LocationCollector] 保持在 400 行以内：这些字段是四条链路
 * （订阅 / 缓存 / 主动定位 / 心跳）都要读写的共享状态，集中在一处好审。
 * 全部读写加锁：订阅回调在主线程、心跳在另一条线程。
 */
internal class LocationHealthState {

    private val lock = Any()

    @Volatile
    var lastAccepted: LocationSample? = null
        private set

    @Volatile
    var lastSuccessAtMs: Long? = null
        private set

    /**
     * 最近一次**拿到可用点**的时刻（落库与否都算）。
     *
     * 与 [lastSuccessAtMs] 分开的理由是实测出来的：人睡觉不动时，每次定位拿到的点都与上一点
     * 重合（<50m 抖动），质量闸按设计拒绝落库 —— 那是正常，不是链路失败。兜底窗口若按
     * 「落库成功」判，就会把常态的抖动拒绝读成失败，窗口永远收紧在 5 分钟，整夜每 5 分钟
     * 发一次定位（真机 09:38→09:58 连续 5 拍、每拍 network 请求）。
     */
    @Volatile
    var lastFixAtMs: Long? = null
        private set

    @Volatile
    var failure: LocationFailureReason = LocationFailureReason.NONE
        private set

    @Volatile
    var failureDetail: String? = null
        private set

    /**
     * 记录一次被接受的采样（成功时间 + 对照点）。
     *
     * @param updateReference false 用于「原地确认点」：它只证明链路还活着、人还在原地，
     *   不配替换质量闸的对照点（否则一个 network 粗点会把更优的 GPS 位置顶掉，
     *   后续按粗点算位移，轨迹整体漂移）。成功时间照常刷新，避免每拍都再落一条确认点。
     */
    fun onAccepted(sample: LocationSample, nowMs: Long, updateReference: Boolean = true) = synchronized(lock) {
        if (updateReference) lastAccepted = sample
        lastSuccessAtMs = nowMs
        lastFixAtMs = nowMs
        failure = LocationFailureReason.NONE
        failureDetail = null
    }

    /** 记录一次「链路拿到了可用点」：落库与否都算，见 [lastFixAtMs]。 */
    fun onFixAcquired(nowMs: Long) = synchronized(lock) {
        lastFixAtMs = nowMs
    }

    /** 记录一次失败（只为可观测，不影响控制流）。 */
    fun onFailure(reason: LocationFailureReason, detail: String) {
        failure = reason
        failureDetail = detail
    }

    /**
     * 进程启动时回填「上次成功采样时刻」（来自库里的最近一条 LOCATION）。
     *
     * 为什么需要：`lastSuccessAtMs` 只在 [onAccepted] 里写，是**纯进程内状态** —— 进程重启
     * （装包 / 系统回收 / 用户杀进程）后归零，自检面板会显示「还没有成功定位」，哪怕 5 分钟前
     * 刚采到点；诊断上「重启后的 -1」与「真的从没采到」也无法区分（真机观测时踩到过）。
     *
     * 三条边界：
     * - **只在 null 时写**：已经有本进程的成功时刻就不要被旧库值覆盖，否则断档判定会凭空多出一段；
     * - 传 null（库里没有 LOCATION 记录 / 查询失败）**什么都不做**，保持 null 语义，绝不塞 0；
     * - 只回填时刻、不回填 [lastAccepted]：库里的点没有精度上下文，拿它当质量闸的对照点会伪造精度。
     */
    fun seedLastSuccessAtMs(fromStoreMs: Long?) {
        if (fromStoreMs == null || fromStoreMs <= 0L) return
        synchronized(lock) {
            if (lastSuccessAtMs == null) lastSuccessAtMs = fromStoreMs
        }
    }

    /** 断档后清掉对照点（旧点 30 分钟后本来就 stale，不该再拦住新点）。 */
    fun resetAccepted() = synchronized(lock) {
        lastAccepted = null
    }

    /** 生成只读快照。 */
    fun snapshot(
        nowMs: Long,
        mode: SampleMode,
        intervalMs: Long,
        subscription: LocationSubscriptionSupervisor.Snapshot?,
        service: ServiceSignals = ServiceSignals(),
    ): LocationStatus {
        val last = lastAccepted
        return LocationStatus(
            lastSuccessAtMs = lastSuccessAtMs,
            msSinceLastSuccess = lastSuccessAtMs?.let { nowMs - it },
            lastFailure = failure,
            lastFailureDetail = failureDetail,
            subscriptionActive = subscription?.active == true,
            subscriptionIntervalMs = subscription?.intervalMs?.takeIf { it > 0L },
            subscriptionSilentMs = subscription?.silentMs,
            mode = mode,
            intervalMs = intervalMs,
            lastProvider = last?.provider,
            lastAccuracyMeters = last?.accuracyMeters,
            confidence = last?.let { LocationQuality.confidenceOf(it.provider, it.accuracyMeters) },
            service = service,
        )
    }
}
