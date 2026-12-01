package com.bsfeng.monitor.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上报空转闸：真机上「没登录」与「库里没待传」两种常态原先每分钟都要走一遍 网络请求，
 * 这两条必须被挡住（见 UploadIdleGate）。
 */
class UploadIdleGateTest {

    private val now = 1_000_000L

    @Test
    fun `没有 token 直接空转 必然 1001`() {
        assertTrue(
            UploadIdleGate.shouldIdle(now, 0L, hasToken = false, pendingCount = 50),
        )
    }

    @Test
    fun `没有待传记录不建连接`() {
        assertTrue(
            UploadIdleGate.shouldIdle(now, 0L, hasToken = true, pendingCount = 0),
        )
    }

    @Test
    fun `退避未到期等待`() {
        assertTrue(
            UploadIdleGate.shouldIdle(now, retryUntilMs = now + 60_000L, hasToken = true, pendingCount = 5),
        )
    }

    @Test
    fun `退避到期且有数据才真正上报`() {
        assertFalse(
            UploadIdleGate.shouldIdle(now, retryUntilMs = now - 1L, hasToken = true, pendingCount = 5),
        )
    }
}
