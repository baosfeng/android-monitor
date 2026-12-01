package com.bsfeng.monitor.service

/**
 * 「这次心跳该不该碰上报」的纯判定。
 *
 * **为什么要有这一层**：上报链路原先只受「退避未到期」一条闸保护，于是两种**常态**
 * 每 60 秒都走一遍完整链路 —— 没登录（Token 空，请求必然被拒）、库里没有待传记录
 * （本来就无事可做）。真机日志里这两种情况下心跳仍然建连接、读记录、发请求，
 * 一整天几百次，全部是空转。
 *
 * 三条闸按代价从低到高排：
 * 1. 没有 Token → 一定失败（服务端固定回 code=1001），直接跳过；
 * 2. 没有待传记录 → 读一次 COUNT（比一次网络请求便宜两个数量级）；
 * 3. 退避未到期 → 上一次刚失败过，等退避窗过去再试。
 *
 * 任何一条成立就返回 true（本次什么都不做）。
 */
internal object UploadIdleGate {

    fun shouldIdle(
        nowMs: Long,
        retryUntilMs: Long,
        hasToken: Boolean,
        pendingCount: Int,
    ): Boolean {
        if (!hasToken) return true
        if (pendingCount <= 0) return true
        return nowMs < retryUntilMs
    }
}
