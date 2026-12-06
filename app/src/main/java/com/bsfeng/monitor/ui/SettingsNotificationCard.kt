package com.bsfeng.monitor.ui

// 功能细则页「通知记录」：功能开关 + 通知使用权引导 + 三项行为开关。
//
// 权限这一行是这一页的重点：通知使用权不在权限表里（见 util/SpecialAccessState），
// 系统对它的 checkSelfPermission 恒返回已授予，只能跳专属系统页让用户手动开。

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.feature.Feature
import com.bsfeng.monitor.notification.NotificationConfig
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.AppSwitch
import com.bsfeng.monitor.util.PermissionCatalog
import com.bsfeng.monitor.util.SpecialAccessState

/**
 * 设置「功能 · 通知记录」卡。
 *
 * 三层结构，顺序就是用户的心智顺序：
 * 1. 总开关（关掉 = 服务不落库、入口收起，已记录的内容保留）；
 * 2. 通知使用权（没有它整个功能是空的，所以未授权时置顶提示）；
 * 3. 行为开关（存正文 / 支付通知记账），总开关开着才展开。
 */
@Composable
internal fun SettingsNotificationDetail(rt: SettingsScreenRuntime) {
    val t = rt.t
    val context = rt.context
    // 通知使用权只能跳系统页，回到应用时状态要重读，否则会一直显示「未开启」
    var granted by remember { mutableStateOf(SpecialAccessState.hasNotificationAccess(context)) }
    var storeText by remember { mutableStateOf(NotificationConfig.storeText) }
    var autoBook by remember { mutableStateOf(NotificationConfig.autoBook) }

    AppCard(Modifier.padding(horizontal = t.space4).testTag("s09-notification"), padding = 0.dp) {
        SettingsRow(
            title = "通知记录",
            subtitle = if (rt.notificationOn) {
                if (granted) "已开启通知使用权 · 通知历史与推送统计" else "功能已开，但还没授予「通知使用权」"
            } else {
                "已关闭：不再记录新通知，已有记录保留"
            },
            subtitleModifier = Modifier.testTag("s09-notification-sub"),
            icon = Icons.Outlined.Notifications,
            trailing = {
                AppSwitch(
                    checked = rt.notificationOn,
                    onCheckedChange = { rt.setFeature(Feature.NOTIFICATION, it) },
                    modifier = Modifier.testTag("s09-notification-switch"),
                    contentDescription = "通知记录",
                )
            },
        )
        if (rt.notificationOn) {
            TokenDivider(first = false)
            // 通知使用权：未授权时这一行是唯一可点的动作，文案直接写「去开启」
            TokenRow(
                title = if (granted) "通知使用权已开启" else "开启通知使用权",
                subtitle = if (granted) {
                    "系统设置 → 通知使用权 → 本应用"
                } else {
                    "必须手动开启，否则读不到任何通知"
                },
                icon = Icons.Outlined.Notifications,
                onClick = {
                    val action = PermissionCatalog.settingsActionOf(PermissionCatalog.NOTIFICATION_ACCESS)
                    if (action != null) {
                        runCatching { context.startActivity(android.content.Intent(action)) }
                    }
                    // 从系统页回来时重读一次：不做生命周期监听，切回应用的首次重组即可刷新
                    granted = SpecialAccessState.hasNotificationAccess(context)
                },
                trailing = { TailChevron() },
            )
            TokenDivider(first = false)
            TokenRow(
                title = "保存通知正文",
                subtitle = if (storeText) {
                    "正文脱敏后存本机（验证码 / 卡号 / 手机号会打码）"
                } else {
                    "只存应用名与标题，正文不留"
                },
                icon = Icons.Outlined.TextFields,
                trailing = {
                    AppSwitch(
                        checked = storeText,
                        onCheckedChange = {
                            storeText = it
                            NotificationConfig.setStoreText(context, it)
                        },
                        modifier = Modifier.testTag("s09-notification-text"),
                        contentDescription = "保存通知正文",
                    )
                },
            )
            TokenDivider(first = false)
            TokenRow(
                title = "支付通知转记账",
                subtitle = if (autoBook) {
                    "支付宝 / 微信的支付通知弹出确认浮窗"
                } else {
                    "已关闭：只有无障碍读到支付页时才会提示"
                },
                icon = Icons.Outlined.Payments,
                trailing = {
                    AppSwitch(
                        checked = autoBook,
                        onCheckedChange = {
                            autoBook = it
                            NotificationConfig.setAutoBook(context, it)
                        },
                        modifier = Modifier.testTag("s09-notification-autobook"),
                        contentDescription = "支付通知转记账",
                    )
                },
            )
        }
    }
}
