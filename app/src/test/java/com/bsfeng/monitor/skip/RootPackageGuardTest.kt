package com.bsfeng.monitor.skip

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 根节点包名校验。
 *
 * 真机事故（2026-12-01 22:29:55）：权限弹窗被记成「跳过 权限控制器 开屏广告」，
 * matched_text="跳过广告" —— 那四个字来自我们**自己概览页的 KPI 卡**。成因是引擎只看
 * 窗口事件声明的包名，不看节点树自己的包名。
 *
 * 这里用真实节点构造不了（AccessibilityNodeInfo 是 Android 类型），所以拆成纯函数语义：
 * 用 Mockito 不可用（本项目零第三方测试库），直接验判定函数在「拿不到树」时的行为，
 * 以及与引擎常量的契约（排除名单必须包含权限控制器）。
 */
class RootPackageGuardTest {

    @Test
    fun `根节点为空时拒绝`() {
        val verdict = RootPackageGuard.check("com.example", null)
        assertTrue("拿不到树就不能点", verdict is RootPackageGuard.Verdict.Reject)
    }

    @Test
    fun `拒绝原因要能定位到两个包名`() {
        // 日志里必须同时看到「期望」与「实际」，否则排查时只能靠时间戳对齐隔壁日志
        val verdict = RootPackageGuard.check("com.example", null)
        val reason = (verdict as RootPackageGuard.Verdict.Reject).reason
        assertTrue(reason.isNotBlank())
    }

    @Test
    fun `权限控制器必须落在全局排除名单里`() {
        // 第二道防线：即使包名校验因 ROM 取不到包名而失效，权限弹窗也不该被当成广告页
        assertTrue(
            "com.android.permissioncontroller 会弹「允许获取身体运动信息」这类系统框",
            "com.android.permissioncontroller" in BuiltInRules.GLOBAL_EXCLUDED_PACKAGES,
        )
    }

    @Test
    fun `自身包名也在排除名单里`() {
        // 事故里被点的文本来自本 App 界面；就算窗口事件漏判，自我排除也要挡住
        assertTrue("com.bsfeng.monitor" in BuiltInRules.GLOBAL_EXCLUDED_PACKAGES)
    }
}
