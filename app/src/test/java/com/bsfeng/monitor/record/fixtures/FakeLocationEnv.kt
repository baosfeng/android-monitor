package com.bsfeng.monitor.record.fixtures

import com.bsfeng.monitor.record.FixBudget
import com.bsfeng.monitor.record.LocationCollector
import com.bsfeng.monitor.record.LocationSample
import com.bsfeng.monitor.record.LocationSubscriptionSource

/**
 * [LocationCollector.Env] 的共用替身：6 个 record 用例各抄过一份，字段取并集。
 *
 * 主动定位有两个回调口径：既有的两参版本按「满预算」转给三参版本，与接口默认实现一致，
 * 老用例的 `onActive = { _, cb -> ... }` 只需补一个预算参数即可原样保留断言。
 * [budgets] 记录每次实际档位，供主动定位预算用例断言。
 */
class FakeEnv(
    var fine: Boolean = true,
    var background: Boolean = fine,
    /** 大致位置独立可配：默认跟随 fine（精确位置必然包含大致位置）。 */
    var coarse: Boolean = fine,
    var cached: List<LocationSample> = emptyList(),
    var providers: List<String> = listOf("gps", "network"),
    var powerSave: Boolean = false,
    var source: LocationSubscriptionSource? = FakeSubscriptionSource(),
    var passive: LocationSubscriptionSource? = null,
    var onActive: (Long, FixBudget, (LocationSample?) -> Unit) -> Unit = { _, _, cb -> cb(null) },
) : LocationCollector.Env {

    var activeRequests = 0
    var lastRequestedAt = 0L
    val budgets = mutableListOf<FixBudget>()
    val logs = mutableListOf<String>()

    override fun isFineGranted(): Boolean = fine
    override fun isCoarseGranted(): Boolean = coarse
    override fun isBackgroundGranted(): Boolean = background
    override fun readCached(): List<LocationSample> = cached

    override fun requestActiveFix(nowMs: Long, onResult: (LocationSample?) -> Unit) =
        requestActiveFix(nowMs, FixBudget.FULL, onResult)

    override fun requestActiveFix(nowMs: Long, budget: FixBudget, onResult: (LocationSample?) -> Unit) {
        activeRequests++
        lastRequestedAt = nowMs
        budgets += budget
        onActive(nowMs, budget, onResult)
    }

    override fun log(message: String, warn: Boolean) {
        logs += message
    }

    override fun subscriptionSource(): LocationSubscriptionSource? = source
    override fun passiveSource(): LocationSubscriptionSource? = passive
    override fun availableProviders(): List<String> = providers
    override fun isPowerSaveMode(): Boolean = powerSave
}
