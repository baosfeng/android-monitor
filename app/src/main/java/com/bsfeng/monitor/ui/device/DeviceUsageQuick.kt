package com.bsfeng.monitor.ui.device

// s29 的概览快捷入口（锚点 s01-quick-device）：文案带「今日屏幕」值，点进设备使用页。
//
// 为什么要自己查一次：概览 VM 只统计事件量，没有 APP_USAGE 的时长聚合。这里只读**今天**的
// 一类记录（走 type 索引），量级与概览自身的今日事件数同级；不值得为此给概览 VM 加一份
// 30 天的设备使用快照。查询失败时退回「—」，不伪造一个数字。

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.bsfeng.monitor.core.di.serviceContainer
import com.bsfeng.monitor.device.DeviceUsageStats
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.ui.GhostTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** 概览快捷区的「设备使用」按钮：今日屏幕时长 + 进入设备使用页。 */
@Composable
internal fun DeviceUsageQuickButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val today = rememberTodayUsageText()
    GhostTextButton(
        text = "设备使用 · 今日屏幕 " + (today ?: "—"),
        modifier = modifier,
        onClick = onClick,
    )
}

/** 今日 APP_USAGE 时长文案（「6 时 12 分」）；还没读到 / 读失败为 null。 */
@Composable
private fun rememberTodayUsageText(): String? {
    val context = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val total = withContext(Dispatchers.IO) {
            runCatching {
                val zone = ZoneId.systemDefault()
                val start = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
                val records = context.applicationContext.serviceContainer.recordStore
                    .queryByType(RecordType.APP_USAGE, start, System.currentTimeMillis())
                DeviceUsageStats.totalUsageMs(records)
            }.getOrNull()
        }
        text = total?.let { formatDurationShort(it) }
    }
    return text
}
