package com.bsfeng.monitor.record

/**
 * 提示型唤醒的观察窗占用策略（纯逻辑，无 Android 依赖）。
 *
 * **为什么需要它**：显著运动 / 硬件运动检测只说明「设备不再静止」，拿起手机、放口袋、
 * 桌面被碰都会触发。旧实现在每次提示到来时把观察窗续到 `now + 90 秒`，而人在动的时候
 * 这类触发每 30 秒就来一次 —— 于是 90 秒的「窗口」实际变成 16Hz 加速度计**常开**：
 * 真机 sensorservice 记录 20:26:50 开、20:34:07 才关，连续 7 分多钟；同一时段线程 CPU
 * 2 分钟 1.5 秒，其中传感器回调唤醒是主要来源。
 *
 * **规则**（三条都要，缺一条就回到常开）：
 * 1. 开窗需要「没在窗内」且「冷却已过」—— 冷却按**窗结束时刻**算，不是按上次提示；
 * 2. 窗内续期只认**步态证据**：判出 GAIT 说明人真的在走，这时延长观察是必要的
 *    （门禁要靠它升到 PROBING）；只是「又动了一下」不再续期；
 * 3. 窗结束后进入冷却，熄屏口袋里的连续抖动最多把占空比压到约 1/4。
 *
 * 冷却取 5 分钟而不是更长：人真正出门的那一次提示必须still能开窗（步态判据只需 5 秒），
 * 5 分钟只是不让「拿起来放下去」这类无意义抖动串成一条长窗。
 */
class ObservationWindow(
    private val windowMs: Long = WINDOW_MS,
    private val cooldownMs: Long = COOLDOWN_MS,
) {

    /** 当前窗口的到期时刻（墙钟）；0 = 没有窗。 */
    var untilMs: Long = 0L
        private set

    /** 上一次窗口的结束时刻（墙钟）；0 = 还没开过。冷却从这里算。 */
    private var lastClosedAtMs: Long = 0L

    /** 是否处于观察窗内。 */
    fun isActive(nowMs: Long): Boolean = nowMs in 1 until untilMs

    /**
     * 提示到来（显著运动 / 硬件运动检测 / 抖动确认）。
     *
     * @return true = 需要按新窗口重配传感器（调用方据此 syncSensors）
     */
    fun onHint(nowMs: Long): Boolean {
        if (isActive(nowMs)) return false
        // 上一窗刚结束时，把它的结束时刻补记下来（窗是自己到期关闭的，没有回调）
        if (untilMs > 0L && lastClosedAtMs < untilMs) lastClosedAtMs = untilMs
        if (lastClosedAtMs > 0L && nowMs - lastClosedAtMs < cooldownMs) return false
        untilMs = nowMs + windowMs
        return true
    }

    /**
     * 窗内拿到步态证据：延长观察。
     *
     * 只有 GAIT 能续期 —— 人真的在走的时候，一次 90 秒窗可能不够走到「连续步态 30 秒」
     * 的升级门槛（中间夹着等红灯），续期比反复开关窗便宜。
     */
    fun extendOnGait(nowMs: Long): Boolean {
        if (!isActive(nowMs)) return false
        if (untilMs - nowMs > windowMs / 2) return false
        untilMs = nowMs + windowMs
        return true
    }

    /** 窗口到期：记下结束时刻，让冷却从此刻起算。 */
    fun onExpired(nowMs: Long) {
        if (untilMs <= 0L || nowMs < untilMs) return
        lastClosedAtMs = untilMs
        untilMs = 0L
    }

    /** 强制关闭（进入 SLEEPING / 服务销毁）：立刻开始冷却。 */
    fun clear(nowMs: Long) {
        if (untilMs > 0L) lastClosedAtMs = maxOf(lastClosedAtMs, minOf(nowMs, untilMs))
        untilMs = 0L
    }

    companion object {
        /** 窗口时长：与原实现一致（90 秒覆盖「拿起手机就出门」的主路径）。 */
        const val WINDOW_MS = 90_000L

        /** 冷却时长：5 分钟。 */
        const val COOLDOWN_MS = 5 * 60_000L
    }
}
