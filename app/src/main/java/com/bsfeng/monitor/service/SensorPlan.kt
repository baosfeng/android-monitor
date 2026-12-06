package com.bsfeng.monitor.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.os.Handler
import android.util.Log
import com.bsfeng.monitor.record.MotionGate

/**
 * 传感器编排的三层：纯计划 [SensorPlan]、一次性 trigger 槽位 [TriggerSensorSlot]、
 * 执行器 [SensorController]（含它和服务之间的 [SensorHost] 接口）。
 *
 * 为什么从 [LocationForegroundService] 拆出来：这三块决策原来和 Handler / Notification 挤在
 * 同一个 1300 行类里，只能上真机看 logcat 才能验证 —— R3-01（观察窗开了却不重配传感器）
 * 正是这种「决策不可测」漏出来的缺陷。现在「门禁态 × 观察窗 × 设备能力 → 该开哪几路」
 * 是纯函数，组合在 SensorPlanTest 里钉死；「注册 → 布尔 → 失败日志一次 → 成对 cancel」
 * 的模板收成一个槽位，新增一路只改一处。
 */
internal data class SensorCapabilities(
    val accelerometer: Boolean,
    val stepCounter: Boolean,
    val significantMotion: Boolean,
    val motionDetect: Boolean,
    val stationaryDetect: Boolean,
)

/** 加速度计的三种注册形态：不注册 / 观察窗（约 16Hz）/ 退化常开（30s batching）。 */
internal enum class AccelPlan { NONE, WINDOW, BATCHED }

/** 一次性 trigger 传感器这一轮该等哪一路。运动 / 静止互斥待命，见 [SensorPlan.triggerFor]。 */
internal enum class TriggerPlan { NONE, MOTION_DETECT, STATIONARY_DETECT }

/**
 * 这一轮该开哪几路：服务只按计划注册 / 注销，不再自己拼 when 分支。
 *
 * 三条判据的由来（改之前先读）：
 * - 观察窗（[MotionGate.State.PROBING] / [MotionGate.State.MOVING] 或提示型唤醒的 90 秒窗）
 *   内加速度计必须 16Hz：这两个态的降级判据本身要加速度证据（静止满 5 分钟 / 步态），
 *   关掉就永远判不出来；真正要治的是「SLEEPING 下被拿起手机骗出 90 秒窗」那条路径；
 * - 非窗时优先只让显著运动待命（一次性硬件触发，功耗≈0），加速度计不注册；
 *   没有这一路才退化为加速度计常开 + 30 秒 batching（唯一的无法避免的唤醒源，靠 batching 摊薄）；
 * - 运动 / 静止检测互斥：两者都是一次性触发，触发条件在整个状态期间一直成立，同时注册会
 *   5 秒一轮自触发（真机 sensorservice 实测），每次都要唤醒 CPU，比原来的定时探测更糟。
 *
 * 步数计不看门禁态、常驻注册：它是唯一「真的走路才产生数据」的硬件证据源，
 * 没有它门禁分不清「拿起手机」与「真的走了 500m」。
 */
internal data class SensorPlan(
    val accel: AccelPlan,
    val stepCounter: Boolean,
    val significantMotion: Boolean,
    val trigger: TriggerPlan,
) {
    companion object {
        fun of(
            state: MotionGate.State,
            windowActive: Boolean,
            capabilities: SensorCapabilities,
        ): SensorPlan {
            // 提示窗只覆盖 SLEEPING；PROBING / MOVING 本身就是「加速度计常开」
            val observe = state != MotionGate.State.SLEEPING || windowActive
            val accel = when {
                observe && capabilities.accelerometer -> AccelPlan.WINDOW
                observe -> AccelPlan.NONE
                capabilities.significantMotion -> AccelPlan.NONE
                capabilities.accelerometer -> AccelPlan.BATCHED
                else -> AccelPlan.NONE
            }
            return SensorPlan(
                accel = accel,
                stepCounter = capabilities.stepCounter,
                // 显著运动零功耗、有就保持待命：它是「拿起手机」的唤醒源，不是活动证据（见 MotionGate）
                significantMotion = capabilities.significantMotion,
                trigger = triggerFor(state, capabilities),
            )
        }

        fun triggerFor(state: MotionGate.State, capabilities: SensorCapabilities): TriggerPlan = when {
            state != MotionGate.State.SLEEPING ->
                if (capabilities.stationaryDetect) TriggerPlan.STATIONARY_DETECT else TriggerPlan.NONE
            capabilities.motionDetect -> TriggerPlan.MOTION_DETECT
            else -> TriggerPlan.NONE
        }
    }
}

/**
 * 一路一次性 trigger 传感器（显著运动 / 运动检测 / 静止检测）的注册生命周期。
 *
 * 一次性语义：触发后系统自动摘除，回调里**先**把 [registered] 置 false 再交业务决定是否补注册；
 * 不补就永远不再触发。三路原来逐字相同（注册 → 布尔 → 失败日志一次 → 成对 cancel），
 * 新增一路要改五处，漏一处就是「注册了不摘」或「失败日志每 30 秒刷一遍」。
 */
internal class TriggerSensorSlot(
    private val label: String,
    private val missingDetail: String,
    private val consequence: String,
    private val tag: String,
    private val manager: () -> SensorManager?,
    private val sensor: () -> Sensor?,
    private val onTriggered: () -> Unit,
) {
    /** 当前是否已向系统注册；一次性触发后由回调置 false。 */
    var registered = false
        private set

    private var sensorType = 0
    private var failureLogged = false

    private val listener = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent) {
            if (event.sensor.type != sensorType) return
            registered = false
            onTriggered()
        }
    }

    /**
     * 确保这一路在待命：已注册直接返回；注册失败只打一次日志（sync 每 30 秒跑一次，重复会刷屏）。
     *
     * @return 是否真的在待命；false 时调用方必须按「本机没有这一路」重新出计划
     */
    fun ensure(): Boolean {
        if (registered) return true
        val mgr = manager()
        val target = sensor()
        if (mgr == null || target == null) {
            logFailureOnce(missingDetail)
            return false
        }
        val ok = runCatching { mgr.requestTriggerSensor(listener, target) }
            .onFailure {
                Log.w(tag, "门禁传感器：" + label + "注册异常（" + it.javaClass.simpleName + "：" + it.message + "）")
            }
            .getOrDefault(false)
        registered = ok
        if (ok) {
            sensorType = target.type
            Log.i(tag, "门禁传感器：" + label + "已注册（" + target.name + "，一次性硬件触发）")
        } else {
            logFailureOnce("注册返回 false（" + target.name + "）")
        }
        return ok
    }

    /** 成对摘除：没注册过不碰系统，重复调用幂等。 */
    fun cancel() {
        if (!registered) return
        registered = false
        val target = sensor() ?: return
        runCatching { manager()?.cancelTriggerSensor(listener, target) }
    }

    private fun logFailureOnce(detail: String) {
        if (failureLogged) return
        failureLogged = true
        Log.w(tag, "门禁传感器：" + label + "不可用（" + detail + "），" + consequence)
    }
}

/**
 * 执行器与服务的接线：执行器只管注册与事件分派，门禁态 / 观察窗 / [com.bsfeng.monitor.record.MotionDetector]
 * 仍是服务的状态，全部经这个接口读写（这样执行器不需要认识 Service，计划也能单独测）。
 */
internal interface SensorHost {
    fun gateState(): MotionGate.State
    fun observationUntilMs(): Long
    fun onWindowExpired(nowMs: Long)
    fun onMotionReset()
    fun onHardwareStepsAvailable()
    fun onAccelerometer(event: SensorEvent)
    fun onStepCounter(total: Long, nowMs: Long)
    fun onSignificantMotion(nowMs: Long)
    fun onMotionDetect(nowMs: Long)
    fun onStationaryDetect(nowMs: Long)
}

/**
 * 传感器注册执行器：按 [SensorPlan] 开合加速度计 / 步数计 / 三路 trigger，并把事件转发给 [SensorHost]。
 *
 * 注册放在服务进入前台之后才构造：onCreate 时还没有前台优先级，部分 ROM（HyperOS 实测）
 * 会直接拒绝传感器注册且不报错 —— 表现为 sensorservice 的连接列表里根本没有本进程。
 */
internal class SensorController(
    context: Context,
    private val handler: Handler,
    private val host: SensorHost,
    private val tag: String,
) {
    private val manager: SensorManager? = runCatching {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }.getOrNull()

    private val accelerometer = defaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val significantMotion = defaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
    private val stepCounter = defaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val motionDetect = defaultSensor(Sensor.TYPE_MOTION_DETECT)
    private val stationaryDetect = defaultSensor(Sensor.TYPE_STATIONARY_DETECT)

    /** 设备能力只读一次：传感器集合不随进程变化，每次 sync 都问一轮 binder 不值当。 */
    private val capabilities = SensorCapabilities(
        accelerometer = accelerometer != null,
        stepCounter = stepCounter != null,
        significantMotion = significantMotion != null,
        motionDetect = motionDetect != null,
        stationaryDetect = stationaryDetect != null,
    )

    /** 已应用的加速度计形态；[AccelPlan.NONE] = 当前没注册。 */
    var currentAccelMode = AccelPlan.NONE
        private set

    private var stepCounterRegistered = false

    /** 步数计失败日志只打一次：sync 每 30 秒跑一次，缺权限时重复打会刷屏。 */
    private var stepCounterFailureLogged = false

    private fun defaultSensor(type: Int): Sensor? = runCatching { manager?.getDefaultSensor(type) }.getOrNull()

    private val accelerometerListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            runCatching { host.onAccelerometer(event) }
                .onFailure { Log.w(tag, "运动判定异常", it) }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val stepCounterListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_STEP_COUNTER) return
            val total = event.values.getOrElse(0) { 0f }.toLong()
            host.onStepCounter(total, System.currentTimeMillis())
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val significantSlot = TriggerSensorSlot(
        label = "显著运动",
        missingDetail = "本机没有显著运动传感器（模拟器常见）",
        consequence = "退化为加速度计常开（30s batching）",
        tag = tag,
        manager = { manager },
        sensor = { significantMotion },
        onTriggered = { host.onSignificantMotion(System.currentTimeMillis()) },
    )

    private val motionSlot = TriggerSensorSlot(
        label = "运动检测",
        missingDetail = "本机没有运动检测传感器",
        consequence = "退回 180 秒定时探测",
        tag = tag,
        manager = { manager },
        sensor = { motionDetect },
        onTriggered = { host.onMotionDetect(System.currentTimeMillis()) },
    )

    private val stationarySlot = TriggerSensorSlot(
        label = "静止检测",
        missingDetail = "本机没有静止检测传感器",
        consequence = "静止判定退回加速度计 5 分钟降级",
        tag = tag,
        manager = { manager },
        sensor = { stationaryDetect },
        onTriggered = { host.onStationaryDetect(System.currentTimeMillis()) },
    )

    private val resync = Runnable { syncTriggers() }

    /**
     * 按当前门禁态与观察窗重配全部传感器：门禁迁移 / 证据回调 / 每拍末尾都走这里。
     */
    fun sync(nowMs: Long = System.currentTimeMillis()) {
        val state = host.gateState()
        val windowActive = host.observationUntilMs() > nowMs
        // 窗自己到期时补记结束时刻（冷却从窗结束算起）；跟踪态由 applyGateState 显式清窗
        if (state == MotionGate.State.SLEEPING && !windowActive) host.onWindowExpired(nowMs)

        var caps = capabilities
        var plan = SensorPlan.of(state, windowActive, caps)
        if (plan.significantMotion && !significantSlot.ensure()) {
            // 待命失败（模拟器 / ROM 裁剪）就按「本机没有这一路」重出计划：加速度计必须退化到
            // BATCHED，否则 accel 会停在 NONE —— 没有显著运动的机型上再也拿不到加速度样本。
            caps = caps.copy(significantMotion = false)
            plan = SensorPlan.of(state, windowActive, caps)
        }
        applyAccel(plan.accel)
        setStepCounterActive(plan.stepCounter)
        syncTriggers(plan.trigger)
    }

    /** 运动 / 静止检测互斥待命：静止态只等「开始移动」，移动态只等「停下来」。 */
    fun syncTriggers(plan: TriggerPlan = SensorPlan.triggerFor(host.gateState(), capabilities)) {
        when (plan) {
            TriggerPlan.MOTION_DETECT -> {
                stationarySlot.cancel()
                motionSlot.ensure()
            }
            TriggerPlan.STATIONARY_DETECT -> {
                motionSlot.cancel()
                stationarySlot.ensure()
            }
            TriggerPlan.NONE -> {
                motionSlot.cancel()
                stationarySlot.cancel()
            }
        }
    }

    /**
     * 节流窗内的重复触发：延后补注册而不是立刻补 —— 触发条件仍成立时立刻补会 5 秒一轮自触发。
     */
    fun resyncIn(delayMs: Long) {
        handler.removeCallbacks(resync)
        handler.postDelayed(resync, delayMs.coerceAtLeast(1_000L))
    }

    /** 服务销毁：所有注册成对摘除，观察窗由服务自己清（它持有 [com.bsfeng.monitor.record.ObservationWindow]）。 */
    fun release() {
        handler.removeCallbacks(resync)
        runCatching { manager?.unregisterListener(accelerometerListener) }
        runCatching { manager?.unregisterListener(stepCounterListener) }
        significantSlot.cancel()
        motionSlot.cancel()
        stationarySlot.cancel()
        currentAccelMode = AccelPlan.NONE
        stepCounterRegistered = false
    }

    private fun applyAccel(mode: AccelPlan) {
        if (currentAccelMode == mode) return
        val mgr = manager
        if (currentAccelMode != AccelPlan.NONE) {
            runCatching { mgr?.unregisterListener(accelerometerListener) }
        }
        currentAccelMode = AccelPlan.NONE
        if (mode == AccelPlan.NONE || mgr == null) return
        val sensor = accelerometer ?: return
        val ok = runCatching {
            if (mode == AccelPlan.WINDOW) {
                mgr.registerListener(accelerometerListener, sensor, SensorManager.SENSOR_DELAY_UI, handler)
            } else {
                mgr.registerListener(
                    accelerometerListener,
                    sensor,
                    SensorManager.SENSOR_DELAY_NORMAL,
                    BATCH_LATENCY_US,
                    handler,
                )
            }
        }.getOrDefault(false)
        if (!ok) {
            Log.w(tag, "门禁传感器：加速度计注册失败（门禁保持当前状态）")
            return
        }
        currentAccelMode = mode
        if (mode == AccelPlan.WINDOW) {
            // 观察窗重新打开：清掉上一次留存的静止 / 步态计时。观察窗之间可能隔着几十分钟，
            // 旧计时会让第一帧样本就命中「持续静止 60 秒」，刚出门就被误判静止。
            host.onMotionReset()
            Log.i(tag, "门禁传感器：加速度计观察窗已开（约 16Hz）")
        } else {
            Log.i(tag, "门禁传感器：加速度计常开 batched（30s 上报）")
        }
    }

    private fun setStepCounterActive(active: Boolean) {
        val mgr = manager ?: return
        if (!active) {
            if (stepCounterRegistered) {
                stepCounterRegistered = false
                runCatching { mgr.unregisterListener(stepCounterListener) }
            }
            return
        }
        if (stepCounterRegistered) return
        val sensor = stepCounter ?: return
        val ok = runCatching {
            // 步数计是累计值，30s 一次上报就够，不需要每条事件唤醒 CPU
            mgr.registerListener(stepCounterListener, sensor, SensorManager.SENSOR_DELAY_NORMAL, BATCH_LATENCY_US, handler)
        }.onFailure {
            Log.w(tag, "门禁传感器：步数计注册异常（" + it.javaClass.simpleName + "：" + it.message + "）")
        }.getOrDefault(false)
        stepCounterRegistered = ok
        if (ok) {
            host.onHardwareStepsAvailable()
        } else if (!stepCounterFailureLogged) {
            // 23127PN0CC 实测：没有 ACTIVITY_RECOGNITION 权限时 step_counter 注册会失败。
            // 不加新权限（用户没同意运动权限），失败就把原因写清楚，软件步数兜底。
            stepCounterFailureLogged = true
            Log.w(
                tag,
                "门禁传感器：步数计不可用（缺少 ACTIVITY_RECOGNITION 或硬件不支持），改用加速度峰值软件步数",
            )
        }
    }

    private companion object {
        /** 无显著运动传感器时加速度计的 batching 延迟（微秒）：30 秒。 */
        const val BATCH_LATENCY_US = 30_000_000
    }
}
