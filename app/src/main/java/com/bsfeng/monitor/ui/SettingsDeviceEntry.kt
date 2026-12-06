package com.bsfeng.monitor.ui

// 设置一级页「设备使用」分组（原型 s09-设置.html 的 s09-device / s09-goto-device）。
//
// 为什么单独成组而不是塞进「通用」二级页：它是报表入口（只读、无开关），
// 与「通用」里那排开关不是同一类操作；单独一行也让「设备使用」在设置页一屏可见。

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.theme.LocalDesignTokens

/** 设备使用分组：图标 + 标题 + 副标题 + chevron，整行点进 s29。 */
@Composable
internal fun SettingsDeviceGroup(onOpenDeviceUsage: () -> Unit) {
    val t = LocalDesignTokens.current
    AppCard(Modifier.padding(horizontal = t.space4).testTag("s09-device"), padding = 0.dp) {
        TokenRow(
            title = "设备使用",
            subtitle = "应用时长、分应用流量与电池统计",
            icon = Icons.Outlined.Devices,
            // 原型 .row-icon 的 --k: var(--chart-2)：身份色只染图标底，不做整屏强调色
            iconTone = t.chart2,
            onClick = onOpenDeviceUsage,
            modifier = Modifier.testTag("s09-goto-device"),
            trailing = { TailChevron() },
        )
    }
}
