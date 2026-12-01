package com.bsfeng.monitor.ui

import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.Badge
import com.bsfeng.monitor.ui.components.BadgeTone
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.util.PermissionCatalog

/**
 * 权限说明面板（合规口径）：一次列全「申请了什么 / 用来做什么 / 不给会怎样 / 数据怎么处理」。
 *
 * ## 为什么是独立一页而不是设置页里的一张卡
 *
 * 设置页那张卡只装了运行时权限，而本 App 最敏感的一项（无障碍服务）是**特殊权限**、
 * 根本不在运行时清单里。合规要求的是「一次讲全」，所以这页把三类权限放在一处：
 *
 * - 运行时权限：行尾给「申请」，应用内就能弹窗；
 * - 特殊权限（无障碍）：只能跳系统设置，行尾给「去设置」；
 * - 安装时授予（网络 / 应用列表 / Wi-Fi）：只做说明，不给假按钮。
 *
 * 每条都带「数据去向」：这是合规审查最先问的一项，和「用来做什么」分开写，
 * 避免用一句「用于提升体验」把两者一起糊过去。
 */
@Composable
internal fun SettingsPermissionPanel(rt: SettingsScreenRuntime) {
    val t = LocalDesignTokens.current
    val sdk = Build.VERSION.SDK_INT
    val statuses = remember { mutableStateOf(PermissionCatalog.statusOf(rt.context, sdk)) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // 不按回调布尔值下结论：以系统真实状态为准回读一次
        statuses.value = PermissionCatalog.statusOf(rt.context, sdk)
    }
    // 从系统设置返回后重读：用户可能在那边刚开完无障碍
    LaunchedEffect(rt.notificationsOn.value, rt.locationOn) {
        statuses.value = PermissionCatalog.statusOf(rt.context, sdk)
    }

    PermissionCatalog.featureGroups.forEach { group ->
        val entries = PermissionCatalog.applicable(sdk).filter { it.featureTitle == group }
        if (entries.isEmpty()) return@forEach
        // 分组标题：null 组写「基础能力」，其余直接写功能名
        GroupHeader(group ?: "基础能力")
        AppCard(Modifier.padding(horizontal = t.space4), padding = 0.dp) {
            entries.forEachIndexed { index, entry ->
                if (index > 0) TokenDivider(first = false)
                PermissionRow(
                    entry = entry,
                    granted = statuses.value[entry] == true,
                    // 锚点 s09-battery 随「忽略电池优化」一起迁到本面板：入口合并后
                    // 设置页不再有那一行，锚点若留在原处就成了指向空气的标签。
                    testTag = if (entry == PermissionCatalog.BATTERY_OPTIMIZATION) "s09-battery" else null,
                    onRuntimeRequest = {
                        val missing = PermissionCatalog.missingPermissions(
                            rt.context, sdk, onlyTargets = listOf(entry),
                        )
                        if (missing.isEmpty()) {
                            statuses.value = PermissionCatalog.statusOf(rt.context, sdk)
                        } else {
                            launcher.launch(missing.toTypedArray())
                        }
                    },
                    onOpenSystem = {
                        // 每项特殊授权跳**它自己的**系统页：无障碍/使用情况访问/安装未知应用
                        // 各有专属页面，统一跳应用详情页会让用户多走三四步才能找到开关。
                        val action = PermissionCatalog.settingsActionOf(entry)
                            ?: Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                        rt.openSystemSettings(action, entry.primary)
                    },
                )
            }
        }
    }
}

/** 分组小标题（左右与卡片同内边距，字阶用小标签）。 */
@Composable
private fun GroupHeader(text: String) {
    val t = LocalDesignTokens.current
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = t.space5, end = t.space4, top = t.space5, bottom = t.space2),
        style = MaterialTheme.typography.labelMedium,
        color = t.muted,
    )
}

/**
 * 单条权限：标题 + 状态角标 + 三行说明。
 *
 * 状态用角标而不是开关：权限不是本应用能「打开」的东西，做成开关就是假开关 ——
 * 开着不代表已授权，关着用户又点不动系统弹窗。
 */
@Composable
private fun PermissionRow(
    entry: PermissionCatalog.PermissionEntry,
    granted: Boolean,
    onRuntimeRequest: () -> Unit,
    onOpenSystem: () -> Unit,
    testTag: String? = null,
) {
    TokenRow(
        title = entry.title,
        // 锚点账本里的 s09-battery 挂在这一行上（入口从设置页合并过来）
        modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
        // **不要**在这里再放 purpose：TokenRow 的 subtitle 是单行（maxLines = 1），
        // 长句会被截成「读取当前前台应用与界面文本，用于…」，而下面三行里的
        // 「用来做什么」已经把它写全了 —— 真机截图里两处重复且上面那份是残句。
        trailing = {
            when {
                // 安装时授予的权限永远是 granted（checkSelfPermission 恒真），
                // 标成绿色「已授权」会让用户以为可以关掉它 —— 如实写授予方式。
                entry.kind == PermissionCatalog.Kind.INSTALL ->
                    Badge(text = "安装时授予", tone = BadgeTone.Neutral)
                granted -> Badge(text = "已授权", tone = BadgeTone.Success)
                // 特殊权限在应用内申请不了，只能引导到系统设置
                entry.kind == PermissionCatalog.Kind.SPECIAL ->
                    AppButton(text = "去设置", onClick = onOpenSystem, variant = AppButtonVariant.Ghost)
                // 运行时权限：应用内就能弹窗
                else -> AppButton(text = "申请", onClick = onRuntimeRequest, variant = AppButtonVariant.Ghost)
            }
        },
    )
    PermissionDetail(entry)
}

/** 权限的三行说明：用来做什么 / 不给会怎样 / 数据去向。 */
@Composable
private fun PermissionDetail(entry: PermissionCatalog.PermissionEntry) {
    val t = LocalDesignTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = t.space4, end = t.space4, bottom = t.space3)
    ) {
        DetailLine("用来做什么", entry.purpose, t)
        DetailLine("不给会怎样", entry.deniedConsequence, t)
        DetailLine("数据去向", entry.dataNote, t)
    }
}

@Composable
private fun DetailLine(label: String, value: String, t: com.bsfeng.monitor.ui.theme.DesignTokens) {
    Row(Modifier.padding(vertical = 1.dp)) {
        Text(
            text = label,
            modifier = Modifier.width(72.dp),
            style = MaterialTheme.typography.labelSmall,
            color = t.muted,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall,
            color = t.fg2,
        )
    }
}
