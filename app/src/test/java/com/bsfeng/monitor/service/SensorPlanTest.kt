package com.bsfeng.monitor.service

import com.bsfeng.monitor.record.LocationTickerPolicy
import com.bsfeng.monitor.record.MotionGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 传感器编排的纯决策（R3-02 ①）：门禁态 × 观察窗 × 设备能力 → 这一轮该开哪几路。
 *
 * 回归点：这三条判据原来藏在 1300 行服务的 when 分支里，只能上真机看 sensorservice 的连接列表。
 * 最要命的是「无 TYPE_SIGNIFICANT_MOTION 且非窗 → 加速度计必须 batching」：写错成 NONE，
 * 这台设备就再也拿不到加速度样本，抖动开窗（判 GAIT 的唯一路径）直接失效 —— R3-01 那一类
 * 「只能靠真机 logcat 才看得见」的缺陷正是没有这层用例造成的。
 */
class SensorPlanTest {

    private fun caps(
        accelerometer: Boolean = true,
        stepCounter: Boolean = true,
        significantMotion: Boolean = true,
        motionDetect: Boolean = true,
        stationaryDetect: Boolean = true,
    ) = SensorCapabilities(accelerometer, stepCounter, significantMotion, motionDetect, stationaryDetect)

    @Test
    fun `无显著运动且非观察窗时加速度计退化到 batching`() {
        val plan = SensorPlan.of(
            state = MotionGate.State.SLEEPING,
            windowActive = false,
            capabilities = caps(significantMotion = false),
        )
        assertEquals(AccelPlan.BATCHED, plan.accel)
    }

    @Test
    fun `有显著运动且非观察窗时加速度计完全不注册`() {
        val plan = SensorPlan.of(MotionGate.State.SLEEPING, windowActive = false, capabilities = caps())
        assertEquals(AccelPlan.NONE, plan.accel)
        assertTrue("显著运动要一直待命，它才是非窗时的唯一唤醒源", plan.significantMotion)
    }

    @Test
    fun `观察窗活跃时开 16Hz 窗口 三种门禁态都一样`() {
        for (state in MotionGate.State.values()) {
            assertEquals(
                "窗口内必须 16Hz，否则步态判据跑不起来（$state）",
                AccelPlan.WINDOW,
                SensorPlan.of(state, windowActive = true, capabilities = caps()).accel,
            )
        }
    }

    @Test
    fun `PROBING 与 MOVING 期间加速度计常开 不依赖观察窗`() {
        assertEquals(AccelPlan.WINDOW, SensorPlan.of(MotionGate.State.PROBING, false, caps()).accel)
        assertEquals(AccelPlan.WINDOW, SensorPlan.of(MotionGate.State.MOVING, false, caps()).accel)
    }

    @Test
    fun `静止态只等运动检测 移动态只等静止检测`() {
        assertEquals(
            TriggerPlan.MOTION_DETECT,
            SensorPlan.of(MotionGate.State.SLEEPING, false, caps()).trigger,
        )
        assertEquals(
            TriggerPlan.STATIONARY_DETECT,
            SensorPlan.of(MotionGate.State.PROBING, false, caps()).trigger,
        )
        assertEquals(
            TriggerPlan.STATIONARY_DETECT,
            SensorPlan.of(MotionGate.State.MOVING, true, caps()).trigger,
        )
    }

    @Test
    fun `两路 trigger 传感器互斥 缺能力时不会退化成另一路`() {
        assertEquals(TriggerPlan.NONE, SensorPlan.of(MotionGate.State.SLEEPING, false, caps(motionDetect = false)).trigger)
        assertEquals(TriggerPlan.NONE, SensorPlan.of(MotionGate.State.MOVING, false, caps(stationaryDetect = false)).trigger)
    }

    @Test
    fun `没有加速度计时窗口期也不注册 不硬开 16Hz`() {
        val plan = SensorPlan.of(MotionGate.State.SLEEPING, windowActive = true, capabilities = caps(accelerometer = false))
        assertEquals(AccelPlan.NONE, plan.accel)
        assertEquals(AccelPlan.NONE, SensorPlan.of(MotionGate.State.SLEEPING, false, caps(accelerometer = false, significantMotion = false)).accel)
    }

    @Test
    fun `步数计只看硬件能力 不看门禁态`() {
        for (state in MotionGate.State.values()) {
            assertTrue("步数计常驻：唯一「真的走路才产生数据」的证据源（$state）", SensorPlan.of(state, false, caps()).stepCounter)
        }
        assertFalse(SensorPlan.of(MotionGate.State.SLEEPING, false, caps(stepCounter = false)).stepCounter)
    }

    @Test
    fun `充电只放宽兜底间隔 不减少任何传感器路数`() {
        val still = LocationTickerPolicy.SLEEPING_STILL_FALLBACK_INTERVAL_MS
        // 插着电就不必省电：兜底回到 30 分钟，比断电静止时更勤
        assertEquals(
            LocationTickerPolicy.SLEEPING_FALLBACK_INTERVAL_MS,
            LocationTickerPolicy.sleepingFallbackIntervalMs(stillSinceMs = 0L, nowMs = still * 2, charging = true),
        )
        assertEquals(
            LocationTickerPolicy.SLEEPING_STILL_FALLBACK_INTERVAL_MS,
            LocationTickerPolicy.sleepingFallbackIntervalMs(stillSinceMs = 1_000L, nowMs = still * 2, charging = false),
        )
        // 传感器路数与充电无关：计划里根本没有充电输入，这条防止有人把「省电」错加到传感器上
        val plan = SensorPlan.of(MotionGate.State.SLEEPING, false, caps(significantMotion = false))
        assertEquals(AccelPlan.BATCHED, plan.accel)
        assertTrue(plan.stepCounter)
    }
}
