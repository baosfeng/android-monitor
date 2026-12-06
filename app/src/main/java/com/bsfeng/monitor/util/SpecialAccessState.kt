package com.bsfeng.monitor.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * 特殊系统授权的「已授予 / 未授予」判定。
 *
 * **为什么单独一个文件**：这些授权都**不在权限表里**（电池优化、使用情况访问是系统侧的
 * 策略开关或 appop，安装未知应用是 appop），checkSelfPermission 对它们一律返回"已授予"，
 * 直接拿来判状态会全部显示绿色 —— 用户以为都开了，实际后台早被冻结。
 *
 * 判定方式与各自的系统 API 对应，且全部只在设置页/面板刷新时调用（不是轮询路径）。
 */
internal object SpecialAccessState {

    /** 电池优化白名单：true = 已忽略（不会被冻结）。 */
    fun ignoresBatteryOptimizations(context: Context): Boolean = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    }.getOrDefault(false)

    /**
     * 安装未知应用：API 26+ 用 canRequestPackageInstalls，以下版本安装时即授予。
     */
    fun canInstallPackages(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }.getOrDefault(false)

    /**
     * 使用情况访问：读 appops 的 GET_USAGE_STATS。
     *
     * 没有 AppOpsManager.MODE_ALLOWED 以外的"部分允许"，所以只判一次；
     * 读不到 appops（厂商裁剪）时按未授予处理 —— 宁可让用户去系统页确认，也不假报已开启。
     */
    fun hasUsageAccess(context: Context): Boolean = runCatching {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE)
            as? android.app.AppOpsManager ?: return@runCatching false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName,
            )
        }
        mode == android.app.AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /**
     * 无障碍服务是否已开启（用户勾选或服务已连接都算）。
     *
     * 走 [AccessibilityStatus] 的实时判定，与设置页状态行同一来源 —— 面板不该比状态行更乐观。
     */
    fun hasAccessibility(context: Context): Boolean =
        AccessibilityStatus.isEnabled(context, com.bsfeng.monitor.service.MonitorAccessibilityService.isRunning)

    /** 该特殊授权当前是否已授予；无法识别的权限名按 false（宁可让用户去系统页确认）。 */
    fun isGranted(context: Context, permission: String?): Boolean = when (permission) {
        Manifest.permission.BIND_ACCESSIBILITY_SERVICE -> hasAccessibility(context)
        Manifest.permission.REQUEST_INSTALL_PACKAGES -> canInstallPackages(context)
        PermissionCatalog.OP_BATTERY_OPTIMIZATION -> ignoresBatteryOptimizations(context)
        PermissionCatalog.OP_USAGE_ACCESS -> hasUsageAccess(context)
        PermissionCatalog.OP_NOTIFICATION_ACCESS -> hasNotificationAccess(context)
        else -> false
    }

    /** 供 boot 检查：某项特殊授权的系统设置页 Intent action。 */
    fun settingsActionOf(permission: String?): String? = when (permission) {
        Manifest.permission.BIND_ACCESSIBILITY_SERVICE -> Settings.ACTION_ACCESSIBILITY_SETTINGS
        Manifest.permission.REQUEST_INSTALL_PACKAGES -> Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
        PermissionCatalog.OP_USAGE_ACCESS -> Settings.ACTION_USAGE_ACCESS_SETTINGS
        // 电池优化没有统一的"按包名跳转"页面，走应用详情页最稳（省电策略也在这页）
        PermissionCatalog.OP_BATTERY_OPTIMIZATION -> Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        PermissionCatalog.OP_NOTIFICATION_ACCESS -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
        else -> null
    }

    /**
     * 通知使用权是否已授予。
     *
     * 判据是 [android.app.NotificationManager.getEnabledListenerPackages] 里有没有本包 ——
     * 这是系统侧唯一可靠来源。**不能**用 checkSelfPermission：BIND_NOTIFICATION_LISTENER_SERVICE
     * 是绑定用的服务权限，对发起方恒返回已授予，用它判会让面板永远显示绿色。
     *
     * 用包名而不是服务全名做判定：同一 App 只可能有一个通知监听服务，按包名更稳定
     * （改类名不会让状态变红，与无障碍服务的教训一致）。
     */
    fun hasNotificationAccess(context: Context): Boolean = runCatching {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as? android.app.NotificationManager ?: return@runCatching false
        nm.isNotificationListenerAccessGranted(
            android.content.ComponentName(
                context,
                com.bsfeng.monitor.notification.MonitorNotificationService::class.java,
            )
        )
    }.getOrDefault(false)
}
