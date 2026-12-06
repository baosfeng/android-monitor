package com.bsfeng.monitor.notification

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 通知记录的细粒度开关。
 *
 * 与 [com.bsfeng.monitor.feature.FeatureFlags] 的关系：FeatureFlags 控制**整个功能**
 * （关掉 = 服务不再落库、入口收起），这里控制功能开着时的三个独立行为。
 * 分两层是因为「我想看通知历史」和「我想让支付通知自动记账」是两件事 ——
 * 后者会把通知内容送进记账链路，用户应该能单独否决。
 *
 * 落盘在 `monitor_prefs`，与 [com.bsfeng.monitor.autobook.AutoBookConfig] 共用同一份。
 */
object NotificationConfig {

    private const val PREFS_NAME = "monitor_prefs"
    private const val KEY_ENABLED = "notification_record_enabled"
    private const val KEY_STORE_TEXT = "notification_store_text"
    private const val KEY_AUTOBOOK = "notification_autobook"

    @Volatile
    private var initialized = false

    /**
     * 正文是否落库。默认**开启** —— 关掉后通知历史只剩标题，
     * 「谁给我发了什么」这种最常见的用途就失效了；正文已过脱敏，风险可控。
     */
    private const val DEFAULT_STORE_TEXT = true

    /**
     * 支付通知是否转记账草稿。默认**关闭** ——
     * 它会直接改变账本内容，用户必须自己选「允许」。
     */
    private const val DEFAULT_AUTOBOOK = false

    @Volatile
    private var _enabled = true
    @Volatile
    private var _storeText = DEFAULT_STORE_TEXT
    @Volatile
    private var _autobook = DEFAULT_AUTOBOOK

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** 总开关：落库与否。功能开关关掉时这个值不生效（见 MonitorNotificationService）。 */
    val enabled: Boolean get() = _enabled

    /** 正文是否入库。关掉时 text 列恒为空串。 */
    val storeText: Boolean get() = _storeText

    /** 支付通知是否转记账草稿。 */
    val autoBook: Boolean get() = _autobook

    data class State(
        val enabled: Boolean = true,
        val storeText: Boolean = DEFAULT_STORE_TEXT,
        val autoBook: Boolean = DEFAULT_AUTOBOOK,
    )

    fun init(context: Context) {
        if (initialized) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _enabled = prefs.getBoolean(KEY_ENABLED, true)
        _storeText = prefs.getBoolean(KEY_STORE_TEXT, DEFAULT_STORE_TEXT)
        _autobook = prefs.getBoolean(KEY_AUTOBOOK, DEFAULT_AUTOBOOK)
        _state.value = State(_enabled, _storeText, _autobook)
        initialized = true
    }

    fun setEnabled(context: Context, value: Boolean) {
        _enabled = value
        _state.value = _state.value.copy(enabled = value)
        prefs(context).edit { putBoolean(KEY_ENABLED, value) }
    }

    fun setStoreText(context: Context, value: Boolean) {
        _storeText = value
        _state.value = _state.value.copy(storeText = value)
        prefs(context).edit { putBoolean(KEY_STORE_TEXT, value) }
    }

    fun setAutoBook(context: Context, value: Boolean) {
        _autobook = value
        _state.value = _state.value.copy(autoBook = value)
        prefs(context).edit { putBoolean(KEY_AUTOBOOK, value) }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 测试用：重置到默认值。 */
    internal fun resetForTesting() {
        initialized = false
        _enabled = true
        _storeText = DEFAULT_STORE_TEXT
        _autobook = DEFAULT_AUTOBOOK
        _state.value = State()
    }
}
