package com.bsfeng.monitor.record.fixtures

import com.bsfeng.monitor.record.LocationSample
import com.bsfeng.monitor.record.LocationSubscriptionSource

/**
 * 订阅通道的共用替身：5 个 record 用例各抄过一份，字段与行为取并集。
 *
 * start 的返回值与 [isActive] 都由 [succeed] / 内部 active 推出；
 * 用例只按自己关心的字段断言（starts / stops / providers / consumer），
 * 未用到的字段留默认值，不改变任何既有控制流。
 */
class FakeSubscriptionSource(
    var succeed: Boolean = true,
    var starts: Int = 0,
    var stops: Int = 0,
) : LocationSubscriptionSource {

    var providers: List<String> = emptyList()
    var intervalMs: Long = 0L
    var minDistance: Float = -1f
    var lastConsumer: ((LocationSample) -> Unit)? = null

    private var active = false

    override fun start(
        providers: List<String>,
        intervalMs: Long,
        minDistanceMeters: Float,
        onSample: (LocationSample) -> Unit,
    ): Boolean {
        starts++
        this.providers = providers
        this.intervalMs = intervalMs
        this.minDistance = minDistanceMeters
        lastConsumer = onSample
        active = succeed
        return succeed
    }

    override fun stop() {
        stops++
        active = false
        lastConsumer = null
    }

    override fun isActive(): Boolean = active
}
