package com.bsfeng.monitor.ui.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** 骨架最长停留时间：超过即转错误态，给用户一个可操作的出口（重试 / 返回）。 */
const val LOAD_TIMEOUT_MS = 8_000L

/**
 * 加载超时兜底：骨架停满 [timeoutMs] 就返回 true，页面据此从 LOADING 翻到 ERROR。
 *
 * 为什么要有：事件表被占用 / 损坏时 loading 可能永远不翻 false，页面停在骨架 ——
 * 没有文案、没有重试入口，用户只能杀进程。概览 / 预算 / 统计 / 实时四屏同一口径。
 *
 * [loading] 用 [remember] 的 key 而不是在 effect 里复位：loading 一结束，超时标记
 * 在**同一帧**就归零，重试成功的画面不会先闪一帧错误态、也不会把焦点抢到重试按钮上。
 */
@Composable
fun rememberLoadTimedOut(loading: Boolean, timeoutMs: Long = LOAD_TIMEOUT_MS): Boolean {
    var timedOut by remember(loading) { mutableStateOf(false) }
    LaunchedEffect(loading, timeoutMs) {
        if (!loading) return@LaunchedEffect
        delay(timeoutMs)
        timedOut = true
    }
    return timedOut
}
