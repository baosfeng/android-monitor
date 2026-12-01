package com.bsfeng.monitor.ui

import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.util.PermissionCatalog

/**
 * 运行时权限卡：逐项展示「已授权 / 未授权」，未授权项点一下就地申请。
 *
 * **为什么必须有这张卡**：启动时那次批量申请只能覆盖「从未申请过」的权限 —— 用户点过一次
 * 拒绝之后系统就不再弹窗，此时唯一的出路是引导他去系统设置。而没有这张卡，用户既不知道
 * 缺哪一项，也不知道缺了会怎样（运动权限缺失的真实后果是「门禁退化为加速度计判步态、更耗电」，
 * 界面上一度完全看不出来）。
 *
 * 申请策略：整批提交缺失项（空列表时给一句「全部已授权」的提示，不做假按钮）。
 */
@Composable
internal fun SettingsPermissionCard(rt: SettingsScreenRuntime) {
    val t = rt.t
    val statuses = remember {
        mutableStateOf(PermissionCatalog.statusOf(rt.context, Build.VERSION.SDK_INT))
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // 不按回调布尔值下结论：以系统真实状态为准回读一次
        statuses.value = PermissionCatalog.statusOf(rt.context, Build.VERSION.SDK_INT)
    }
    // 从系统设置返回时（LifecycleResumeEffect 已经触发重建）重新读一次，避免显示过期状态
    LaunchedEffect(rt.notificationsOn.value, rt.locationOn) {
        statuses.value = PermissionCatalog.statusOf(rt.context, Build.VERSION.SDK_INT)
    }

    AppCard(Modifier.padding(horizontal = t.space4), padding = 0.dp) {
        PermissionCatalog.applicable(Build.VERSION.SDK_INT).forEachIndexed { index, entry ->
            if (index > 0) TokenDivider(first = false)
            val granted = statuses.value[entry] == true
            TokenRow(
                title = entry.title,
                subtitle = if (granted) "已授权" else entry.rationale,
                trailing = {
                    if (!granted) {
                        AppButton(
                            text = "申请",
                            onClick = {
                                val missing = PermissionCatalog.missingPermissions(
                                    rt.context,
                                    Build.VERSION.SDK_INT,
                                    onlyTargets = listOf(entry),
                                )
                                if (missing.isEmpty()) {
                                    statuses.value =
                                        PermissionCatalog.statusOf(rt.context, Build.VERSION.SDK_INT)
                                    rt.toast.show("「" + entry.title + "」已授权")
                                } else {
                                    launcher.launch(missing.toTypedArray())
                                }
                            },
                            variant = AppButtonVariant.Ghost,
                        )
                    }
                },
            )
        }
    }
}
