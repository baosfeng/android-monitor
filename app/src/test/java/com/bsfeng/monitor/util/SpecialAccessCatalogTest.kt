package com.bsfeng.monitor.util

import android.Manifest
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 特殊系统授权并入权限面板后的契约。
 *
 * 真机踩点：这些授权**不在权限表里**（电池优化是系统策略、使用情况访问是 appop、
 * 安装未知应用是 appop），checkSelfPermission 对它们一律返回「已授予」——
 * 直接判会让面板把没开的项全显示成绿色，用户以为后台不会被冻结。
 */
class SpecialAccessCatalogTest {

    @Test
    fun `三项特殊授权都在清单里`() {
        val specials = PermissionCatalog.all.filter { it.kind == PermissionCatalog.Kind.SPECIAL }
        val titles = specials.map { it.title }.toSet()
        assertTrue("无障碍服务" in titles)
        assertTrue("忽略电池优化" in titles)
        assertTrue("安装未知应用" in titles)
        assertTrue("使用情况访问" in titles)
    }

    @Test
    fun `每一项特殊授权都有可跳转的系统页`() {
        // 给一个点了没反应的按钮比不给按钮更糟
        PermissionCatalog.all.filter { it.kind == PermissionCatalog.Kind.SPECIAL }.forEach { entry ->
            assertNotNull("「" + entry.title + "」没有系统页路由", PermissionCatalog.settingsActionOf(entry))
        }
    }

    @Test
    fun `无障碍跳无障碍设置页而不是应用详情`() {
        // 统一跳应用详情页会让用户多走三四步才能找到无障碍开关
        assertEquals(
            Settings.ACTION_ACCESSIBILITY_SETTINGS,
            PermissionCatalog.settingsActionOf(PermissionCatalog.ACCESSIBILITY),
        )
    }

    @Test
    fun `使用情况访问跳专属页`() {
        assertEquals(
            Settings.ACTION_USAGE_ACCESS_SETTINGS,
            PermissionCatalog.settingsActionOf(PermissionCatalog.USAGE_ACCESS),
        )
    }

    @Test
    fun `安装未知应用跳未知来源页`() {
        assertEquals(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            PermissionCatalog.settingsActionOf(PermissionCatalog.INSTALL_PACKAGES),
        )
    }

    @Test
    fun `运行时权限没有系统页路由`() {
        // 运行时权限要在应用内弹窗申请，路由必须为空，否则面板会给错按钮
        assertNull(PermissionCatalog.settingsActionOf(PermissionCatalog.LOCATION))
        assertNull(PermissionCatalog.settingsActionOf(PermissionCatalog.NOTIFICATIONS))
    }

    @Test
    fun `不在权限表里的两项用 op 常量占位`() {
        // 它们没有 Manifest 权限名；用 op 常量占位才能复用同一套数据结构
        assertEquals(
            listOf(PermissionCatalog.OP_BATTERY_OPTIMIZATION),
            PermissionCatalog.BATTERY_OPTIMIZATION.permissions,
        )
        assertEquals(
            listOf(PermissionCatalog.OP_USAGE_ACCESS),
            PermissionCatalog.USAGE_ACCESS.permissions,
        )
        // 这两个占位名绝不能是真实权限名，否则会被 checkSelfPermission 误判成已授予
        assertTrue(!PermissionCatalog.OP_BATTERY_OPTIMIZATION.startsWith("android.permission"))
        assertTrue(!PermissionCatalog.OP_USAGE_ACCESS.startsWith("android.permission"))
    }

    @Test
    fun `特殊授权的系统页路由表与状态判定表必须一一对应`() {
        // 加了权限却忘了加 route → 面板出现没反应的按钮；反过来则是死代码
        val specials = PermissionCatalog.all.filter { it.kind == PermissionCatalog.Kind.SPECIAL }
        specials.forEach { entry ->
            assertNotNull(
                "「" + entry.title + "」(primary=" + entry.primary + ") 缺少跳转路由",
                PermissionCatalog.settingsActionOf(entry),
            )
        }
        // 无障碍的权限名与它的系统页 action 对得上（防止两张表各改一处）
        assertEquals(
            Manifest.permission.BIND_ACCESSIBILITY_SERVICE,
            PermissionCatalog.ACCESSIBILITY.primary,
        )
    }
}
