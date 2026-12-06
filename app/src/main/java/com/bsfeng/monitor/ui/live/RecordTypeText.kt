package com.bsfeng.monitor.ui.live

// 从 ui/live/LiveCards.kt 拆出：事件类型与来源的文案 / 图标映射 —— recordTypeIcon、recordTypeLabel、recordSourceLabel、recordSubtitle。负责「一条记录该显示什么名字、什么图标」。

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AirplanemodeActive
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType

fun recordTypeIcon(type: RecordType): ImageVector = when (type) {
    RecordType.SCREEN -> Icons.Outlined.Smartphone
    RecordType.APP_USAGE -> Icons.Outlined.Apps
    RecordType.CHARGING -> Icons.Outlined.Bolt
    RecordType.BATTERY -> Icons.Outlined.BatteryStd
    RecordType.WIFI -> Icons.Outlined.Wifi
    RecordType.AUDIO -> Icons.Outlined.MusicNote
    RecordType.PACKAGE -> Icons.Outlined.Build
    RecordType.POWER_SAVE -> Icons.Outlined.BatteryStd
    RecordType.AIRPLANE -> Icons.Outlined.AirplanemodeActive
    RecordType.PHONE_STATE -> Icons.Outlined.Phone
    RecordType.LOCATION -> Icons.Outlined.LocationOn
    RecordType.NOTIFICATION -> Icons.Outlined.Notifications
}

fun recordTypeLabel(type: RecordType): String = when (type) {
    RecordType.SCREEN -> "屏幕"
    RecordType.APP_USAGE -> "前台使用"
    RecordType.CHARGING -> "充电"
    RecordType.BATTERY -> "电量"
    RecordType.WIFI -> "网络"
    RecordType.AUDIO -> "音频"
    RecordType.PACKAGE -> "应用"
    RecordType.POWER_SAVE -> "省电"
    RecordType.AIRPLANE -> "飞行模式"
    RecordType.PHONE_STATE -> "通话"
    RecordType.LOCATION -> "定位"
    RecordType.NOTIFICATION -> "通知"
}

/** 采集来源短名（对齐原型行副标题的「· 无障碍服务 / 广播接收」）。 */
fun recordSourceLabel(type: RecordType): String = when (type) {
    RecordType.APP_USAGE -> "无障碍服务"
    RecordType.AUDIO -> "音频焦点"
    RecordType.LOCATION -> "位置服务"
    RecordType.NOTIFICATION -> "通知监听"
    else -> "广播接收"
}

fun recordSubtitle(record: Record): String =
    // 原型副行（s02:209「前台使用 · 无障碍服务」/ :221「屏幕事件 · 广播接收」）：
    // APP_USAGE 的类型名本身已是「前台使用」，不再拼「事件」。
    when (record.type) {
        RecordType.APP_USAGE -> recordTypeLabel(record.type)
        else -> recordTypeLabel(record.type) + "事件"
    } + " · " + recordSourceLabel(record.type)

/**
 * 行标题：原型口径是「事件名 · 细节」（s02:209「微信 · 前台 12 分钟」、:227「Wi-Fi 连接 · Home-5G」）。
 *
 * 细节只取记录里真实存在的字段，取不到就只显示事件名 —— 不编造「前台 0 分钟」这类读数。
 */
fun recordTitle(record: Record): String {
    val base = record.label.ifBlank { "未知事件" }
    val detail = record.detail.orEmpty()
    val suffix = when {
        record.type == RecordType.APP_USAGE -> record.duration?.let { " · 前台 " + minutesCn(it) }
        record.type == RecordType.WIFI -> detail["ssid"]?.takeIf { it.isNotBlank() }?.let { " · " + it }
        else -> null
    }
    return if (suffix == null) base else base + suffix
}

/** 时长中文：<1 分钟写秒数（同详情抽屉），整分钟写「12 分钟」，否则「12 分 04 秒」。 */
private fun minutesCn(ms: Long): String {
    val totalSec = (ms / 1000).toInt()
    // 与详情抽屉的 formatDurationMs 同口径：同一事件在列表行与抽屉里都是「31 秒」
    if (totalSec < 60) return totalSec.toString() + " 秒"
    val min = totalSec / 60
    val sec = totalSec % 60
    return if (sec == 0) min.toString() + " 分钟" else min.toString() + " 分 " + String.format(java.util.Locale.US, "%02d", sec) + " 秒"
}

// ───────────────────────── 页头 / 图标按钮 ─────────────────────────
