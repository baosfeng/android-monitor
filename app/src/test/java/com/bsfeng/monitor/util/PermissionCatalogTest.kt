package com.bsfeng.monitor.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 权限清单的版本过滤与顺序。
 *
 * 真机踩过：ACTIVITY_RECOGNITION 与 READ_PHONE_STATE 在清单里声明了，但从来没有被
 * requestPermissions 过 —— Android 上这样的权限**不会出现在应用信息列表**，用户想开都
 * 找不到入口。这里把「哪些版本该申、按什么顺序申」钉住。
 */
class PermissionCatalogTest {

    @Test
    fun `安卓 33 以下不申请通知权限`() {
        val entries = PermissionCatalog.applicable(32)
        assertFalse(entries.any { it == PermissionCatalog.NOTIFICATIONS })
        assertTrue(entries.any { it == PermissionCatalog.LOCATION })
    }

    @Test
    fun `安卓 33 起把通知排在第一位`() {
        val entries = PermissionCatalog.applicable(33)
        assertEquals(PermissionCatalog.NOTIFICATIONS, entries.first())
    }

    @Test
    fun `安卓 29 以下不申请运动权限`() {
        // ACTIVITY_RECOGNITION 是 API 29 才有的运行时权限，对更老的系统申请等于空转
        assertFalse(PermissionCatalog.applicable(28).any { it == PermissionCatalog.ACTIVITY_RECOGNITION })
        assertTrue(PermissionCatalog.applicable(29).any { it == PermissionCatalog.ACTIVITY_RECOGNITION })
    }

    @Test
    fun `位置权限必须同时提交精确与大概`() {
        // Android 12+ 只申请 FINE 会被系统直接忽略 —— 两个必须同批
        assertEquals(2, PermissionCatalog.LOCATION.permissions.size)
        assertTrue(PermissionCatalog.LOCATION.permissions.any { it.endsWith("ACCESS_FINE_LOCATION") })
        assertTrue(PermissionCatalog.LOCATION.permissions.any { it.endsWith("ACCESS_COARSE_LOCATION") })
    }

    @Test
    fun `每一项都带申请理由与标题`() {
        // 设置页逐项展示用；空文案会让用户在「申请」按钮旁边看到一片空白
        PermissionCatalog.all.forEach { entry ->
            assertTrue(entry.title.isNotBlank())
            assertTrue("「" + entry.title + "」缺少理由文案", entry.rationale.isNotBlank())
            assertTrue(entry.permissions.isNotEmpty())
        }
    }

    @Test
    fun `申请顺序与展示顺序一致 且通知在最前`() {
        val entries = PermissionCatalog.applicable(34)
        assertEquals(PermissionCatalog.all.filter { 34 >= it.minSdk }, entries)
        assertEquals("通知", entries.first().title)
    }
}
