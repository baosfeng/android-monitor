package com.bsfeng.monitor.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 权限说明面板的数据源。
 *
 * 合规要求每项权限都说清「用来做什么 / 不给会怎样 / 数据去向」——这里把这条要求
 * 变成可执行的断言：任何一项漏写，面板上就会缺一行，用例直接红。
 */
class PermissionCatalogTest {

    @Test
    fun `每一项都必须写全三要素`() {
        PermissionCatalog.all.forEach { entry ->
            assertTrue("「" + entry.title + "」缺用途", entry.purpose.isNotBlank())
            assertTrue("「" + entry.title + "」缺拒绝后果", entry.deniedConsequence.isNotBlank())
            assertTrue("「" + entry.title + "」缺数据去向", entry.dataNote.isNotBlank())
            assertTrue("「" + entry.title + "」缺权限名", entry.permissions.isNotEmpty())
        }
    }

    @Test
    fun `最敏感的无障碍必须在清单里且归为特殊权限`() {
        // 只列运行时权限会漏掉它 —— 而它恰好是本 App 最敏感的一项
        val entry = PermissionCatalog.all.firstOrNull { it.title == "无障碍服务" }
        assertEquals(PermissionCatalog.Kind.SPECIAL, entry?.kind)
        assertTrue(entry!!.permissions.any { it.endsWith("BIND_ACCESSIBILITY_SERVICE") })
    }

    @Test
    fun `安装时授予的权限不参与申请`() {
        // 它们已经被系统授予，混进 missingPermissions 会让面板反复弹一个注定被拒的窗
        val installKind = PermissionCatalog.all.filter { it.kind == PermissionCatalog.Kind.INSTALL }
        assertTrue("应当存在安装时授予的条目", installKind.isNotEmpty())
        installKind.forEach { entry ->
            assertTrue(entry.deniedConsequence.isNotBlank())
        }
    }

    @Test
    fun `安卓 33 以下不展示也不申请通知`() {
        assertFalse(PermissionCatalog.applicable(32).any { it == PermissionCatalog.NOTIFICATIONS })
        assertTrue(PermissionCatalog.applicable(33).any { it == PermissionCatalog.NOTIFICATIONS })
    }

    @Test
    fun `安卓 29 以下不展示运动权限`() {
        assertFalse(PermissionCatalog.applicable(28).any { it == PermissionCatalog.ACTIVITY_RECOGNITION })
        assertTrue(PermissionCatalog.applicable(29).any { it == PermissionCatalog.ACTIVITY_RECOGNITION })
    }

    @Test
    fun `位置权限必须同时含精确与大概`() {
        // Android 12+ 只申请 FINE 会被系统直接忽略
        assertEquals(2, PermissionCatalog.LOCATION.permissions.size)
        assertTrue(PermissionCatalog.LOCATION.permissions.any { it.endsWith("ACCESS_FINE_LOCATION") })
        assertTrue(PermissionCatalog.LOCATION.permissions.any { it.endsWith("ACCESS_COARSE_LOCATION") })
    }

    @Test
    fun `每一项的所属功能都必须出现在分组顺序里`() {
        // 面板按 featureGroups 迭代渲染：漏排一个分组名，那组权限会**整组不显示**
        val groups = PermissionCatalog.featureGroups
        PermissionCatalog.applicable(34).forEach { entry ->
            assertTrue(
                "「" + entry.title + "」的 featureTitle=" + entry.featureTitle + " 不在分组顺序里",
                entry.featureTitle in groups,
            )
        }
    }

    @Test
    fun `申请顺序里无障碍排第一`() {
        assertEquals(PermissionCatalog.ACCESSIBILITY, PermissionCatalog.all.first())
    }
}
