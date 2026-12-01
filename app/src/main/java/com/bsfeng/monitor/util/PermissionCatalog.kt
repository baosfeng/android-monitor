package com.bsfeng.monitor.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

/**
 * 运行时权限的唯一清单与判定（纯逻辑，不碰 UI，可单测）。
 *
 * **为什么要集中一处**：权限散落在几个地方申请（MainActivity 只申通知、设置页定位行只申
 * 位置+运动、电话状态从来没申请过），结果是「清单里声明了、系统却从不弹窗、用户也找不到
 * 这一项」—— Android 上**从未 requestPermissions 过的权限不会出现在应用信息列表里**，
 * 用户想开都无从下手。真机实测：ACTIVITY_RECOGNITION 与 READ_PHONE_STATE 都停在这个状态。
 *
 * 口径（按「不做会怎样」排优先级，申请顺序即此顺序）：
 * 1. 通知：[NOTIFICATIONS] —— 前台服务常驻通知与故障告警都靠它，缺了静默降级；
 * 2. 位置：[LOCATION] —— 轨迹采集的依据，缺了功能整体不可用；
 * 3. 运动：[ACTIVITY_RECOGNITION] —— 只影响「用硬件计步器还是软件步态」，缺了定位照常工作，
 *    但**更耗电**（16Hz 加速度计判步态替代零成本的硬件计数）；
 * 4. 电话状态：[PHONE_STATE] —— 只影响通话事件记录，缺了少一类记录。
 *
 * 后台定位不在这张表里：Android 11+ 要求**单独**引导到系统设置，硬塞进批量申请会被系统忽略。
 */
object PermissionCatalog {

    /** 一项运行时权限的申请元数据。 */
    data class PermissionEntry(
        /** 申请时提交的系统权限名 */
        val permissions: List<String>,
        /** 设置页展示用的短名 */
        val title: String,
        /** 一句话说清「给你什么」与「不给会怎样」 */
        val rationale: String,
        /** 最低生效 SDK：低于它的设备不申请（申请不存在的权限会被系统直接拒绝） */
        val minSdk: Int = 0,
    ) {
        val primary: String get() = permissions.first()
    }

    val NOTIFICATIONS = PermissionEntry(
        permissions = listOf(Manifest.permission.POST_NOTIFICATIONS),
        title = "通知",
        rationale = "前台服务常驻通知与「监控已停止」告警；不给则这些提示静默失效",
        minSdk = 33,
    )

    val LOCATION = PermissionEntry(
        // FINE 与 COARSE 必须同批申请：Android 12+ 只申请 FINE 会被系统直接忽略
        permissions = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ),
        title = "位置",
        rationale = "每日行程与轨迹；不给则定位功能不可用",
    )

    val ACTIVITY_RECOGNITION = PermissionEntry(
        permissions = listOf(Manifest.permission.ACTIVITY_RECOGNITION),
        title = "运动与健身",
        rationale = "硬件计步器判断「真的走远了」，只在走路时才采点；" +
            "不给则退化为加速度计判步态，更耗电也更迟钝",
        minSdk = 29,
    )

    val PHONE_STATE = PermissionEntry(
        permissions = listOf(Manifest.permission.READ_PHONE_STATE),
        title = "电话状态",
        rationale = "记录来电 / 通话事件；不给则少一类事件记录，其他功能不受影响",
    )

    /** 全部条目，顺序 = 申请顺序 = 设置页展示顺序。 */
    val all: List<PermissionEntry> = listOf(NOTIFICATIONS, LOCATION, ACTIVITY_RECOGNITION, PHONE_STATE)

    /** 该系统版本上真正可申请的条目（过滤掉高版本才存在的权限）。 */
    fun applicable(sdkInt: Int): List<PermissionEntry> = all.filter { sdkInt >= it.minSdk }

    /** 单项是否已授予。 */
    fun isGranted(context: Context, entry: PermissionEntry): Boolean =
        entry.permissions.all { permission ->
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }

    /** 全部条目的授权状态，供设置页逐条展示。 */
    fun statusOf(context: Context, sdkInt: Int): Map<PermissionEntry, Boolean> =
        applicable(sdkInt).associateWith { isGranted(context, it) }

    /**
     * 当前缺失、且这次可以申请的权限名（供一次 requestPermissions 提交）。
     *
     * @param onlyTargets 只检查这几项（null = 全部）；设置页按行申请时用得到
     */
    fun missingPermissions(
        context: Context,
        sdkInt: Int,
        onlyTargets: List<PermissionEntry>? = null,
    ): List<String> {
        val targets = onlyTargets ?: applicable(sdkInt)
        return targets.filter { sdkInt >= it.minSdk }
            .filterNot { isGranted(context, it) }
            .flatMap { it.permissions }
    }

    /** 是否还有缺失项（设置页据此显示「补齐权限」入口）。 */
    fun hasMissing(context: Context, sdkInt: Int): Boolean = missingPermissions(context, sdkInt).isNotEmpty()
}
