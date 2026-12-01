package com.bsfeng.monitor.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 面板顶部「还差几项」与一键申请按钮的判定。
 *
 * 这里最容易错的一处：把「安装时授予」的项算进「还差几项」—— 按钮会永远存在，
 * 点了又什么都不发生（那些权限用户改不了）。
 */
class PermissionSummaryTest {

    private val all = PermissionCatalog.applicable(34)

    private fun allGranted(): Map<PermissionCatalog.PermissionEntry, Boolean> =
        all.associateWith { true }

    @Test
    fun `全部已授予时不给一键申请按钮`() {
        val s = PermissionSummary.of(all, allGranted())
        assertTrue(s.allReady)
        assertTrue("不该给一键申请", s.oneTapPermissions.isEmpty())
        assertEquals("全部已就绪，无需操作", PermissionSummary.summaryText(s))
    }

    @Test
    fun `安装时授予的项不计入还差几项`() {
        // 用户可控的项全部授予，但安装时授予的项在状态表里是 false
        //（它们没有可判定的授权语义）→ 仍应判「全部已就绪」
        val statuses = all.associateWith { it.kind != PermissionCatalog.Kind.INSTALL }
        val s = PermissionSummary.of(all, statuses)
        assertTrue("安装时授予的项不该让面板报「还差」", s.allReady)
        assertTrue(s.oneTapPermissions.isEmpty())
    }

    @Test
    fun `分子分母都不含安装时授予`() {
        val s = PermissionSummary.of(all, allGranted())
        val userControlled = all.count { it.kind != PermissionCatalog.Kind.INSTALL }
        assertEquals(userControlled, s.total)
        assertEquals(userControlled, s.grantedCount)
    }

    @Test
    fun `缺运行时权限时一键申请带上它的全部权限名`() {
        val statuses = allGranted().toMutableMap()
        // 位置是一条含 FINE + COARSE 两项的条目：一键提交必须两个都带上
        statuses[PermissionCatalog.LOCATION] = false
        val s = PermissionSummary.of(all, statuses)
        assertEquals(1, s.missingRuntime.size)
        assertEquals(
            PermissionCatalog.LOCATION.permissions,
            s.oneTapPermissions,
        )
        assertTrue(s.missingSpecial.isEmpty())
    }

    @Test
    fun `运行时与特殊授权分别计数并写进文案`() {
        val statuses = allGranted().toMutableMap()
        statuses[PermissionCatalog.LOCATION] = false
        statuses[PermissionCatalog.USAGE_ACCESS] = false
        val s = PermissionSummary.of(all, statuses)
        val text = PermissionSummary.summaryText(s)
        assertTrue("文案=$text", text.contains("1 项可在应用内申请"))
        assertTrue("文案=$text", text.contains("1 项需去系统设置"))
    }

    @Test
    fun `只有特殊授权缺失时不出现一键申请`() {
        val statuses = allGranted().toMutableMap()
        statuses[PermissionCatalog.USAGE_ACCESS] = false
        val s = PermissionSummary.of(all, statuses)
        assertFalse(s.allReady)
        assertTrue("特殊授权没法在应用内批量申请", s.oneTapPermissions.isEmpty())
        assertEquals(1, s.missingSpecial.size)
    }

    @Test
    fun `未记录的项按未授予处理`() {
        // statuses 里没有这个键 = 还没读到状态，不能乐观地当成已授权
        val s = PermissionSummary.of(all, emptyMap())
        assertEquals(s.total, s.missingRuntime.size + s.missingSpecial.size)
        assertEquals(0, s.grantedCount)
    }
}
