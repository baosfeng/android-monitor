package com.bsfeng.monitor.ui

import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.Badge
import com.bsfeng.monitor.ui.components.BadgeTone
import com.bsfeng.monitor.ui.components.Chip
import com.bsfeng.monitor.ui.components.performConfirmHaptic
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.util.PermissionCatalog
import com.bsfeng.monitor.util.PermissionSummary

/**
 * 权限面板：**先给操作，再给解释**。
 *
 * ## 为什么长这样（真机反馈驱动的改动）
 *
 * 第一版是「每项权限都铺三行说明」，用户原话是「文字太多了，没告诉我我能怎么一键设置」——
 * 合规要的是「能查到」，不是「一眼必须读完」。现在的结构：
 *
 * 1. 顶部一句总览 + **一键申请全部**（缺几项就写几项）；
 * 2. 每项一行：标题 + 状态角标 + 一个动作按钮（申请 / 去设置 / 已授权），**默认不展开**；
 * 3. 想看「不给会怎样、数据去哪」再点行展开 —— 合规信息一条不少，只是不挡路。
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
    // 从系统设置返回后重读：用户可能在那边刚开完无障碍 / 电池优化
    LaunchedEffect(rt.notificationsOn.value, rt.locationOn) {
        statuses.value = PermissionCatalog.statusOf(rt.context, sdk)
    }

    val current = statuses.value
    val applicable = PermissionCatalog.applicable(sdk)
    // 统计与文案走纯函数（util/PermissionSummary）：它决定一键申请按钮出不出现，
    // 放在 Composable 里没法断言，而「把安装时授予的算进还差几项」正是最容易错的地方。
    val summary = PermissionSummary.of(applicable, current)

    // ① 概览 + 一键申请
    AppCard(Modifier.padding(horizontal = t.space4), padding = 0.dp) {
        Column(Modifier.fillMaxWidth().padding(t.space4)) {
            Text(
                text = "已授权 " + summary.grantedCount + " / " + summary.total + " 项",
                style = MaterialTheme.typography.titleMedium,
                color = t.fg,
            )
            Text(
                text = PermissionSummary.summaryText(summary),
                style = MaterialTheme.typography.bodySmall,
                color = t.muted,
                modifier = Modifier.padding(top = t.space1),
            )
            if (summary.missingRuntime.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = t.space3),
                    horizontalArrangement = Arrangement.spacedBy(t.space2),
                ) {
                    AppButton(
                        text = "一键申请 " + summary.missingRuntime.size + " 项",
                        onClick = {
                            // 一次提交全部缺失的运行时权限：系统会按权限逐个弹窗，
                            // 但用户只需点一次按钮（旧版本要逐行点）
                            val names = summary.oneTapPermissions
                            if (names.isNotEmpty()) launcher.launch(names.toTypedArray())
                        },
                        modifier = Modifier.testTag("s09-perm-apply-all"),
                        variant = AppButtonVariant.Primary,
                    )
                }
            }
            if (summary.missingSpecial.isNotEmpty()) {
                // 特殊授权没法批量跳（每项是不同系统页），按顺序逐个给入口，一键只覆盖发生在应用内的那批
                Row(
                    Modifier.fillMaxWidth().padding(top = t.space2),
                    horizontalArrangement = Arrangement.spacedBy(t.space2),
                ) {
                    summary.missingSpecial.take(3).forEach { entry ->
                        Chip(
                            label = entry.title,
                            selected = false,
                            onClick = {
                                val action = PermissionCatalog.settingsActionOf(entry)
                                    ?: Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                                rt.openSystemSettings(action, entry.primary)
                            },
                        )
                    }
                }
            }
        }
    }

    // ② 逐项：一行一个动作，说明默认收起
    PermissionCatalog.featureGroups.forEach { group ->
        val entries = applicable.filter { it.featureTitle == group }
        if (entries.isEmpty()) return@forEach
        GroupHeader(group ?: "基础能力")
        AppCard(Modifier.padding(horizontal = t.space4), padding = 0.dp) {
            entries.forEachIndexed { index, entry ->
                if (index > 0) TokenDivider(first = false)
                PermissionRow(
                    entry = entry,
                    granted = current[entry] == true,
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
                        val action = PermissionCatalog.settingsActionOf(entry)
                            ?: Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                        rt.openSystemSettings(action, entry.primary)
                    },
                )
            }
        }
    }
}

/** 分组小标题。 */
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
 * 单条权限：一行「标题 + 状态 + 动作」，点行展开三行说明。
 *
 * 状态用角标、动作给按钮：面板的价值是「一键把没开的开掉」，不是读散文。
 */
@Composable
private fun PermissionRow(
    entry: PermissionCatalog.PermissionEntry,
    granted: Boolean,
    onRuntimeRequest: () -> Unit,
    onOpenSystem: () -> Unit,
    testTag: String? = null,
) {
    val t = LocalDesignTokens.current
    var expanded by remember { mutableStateOf(false) }
    val chevronAngle by animateFloatAsState(if (expanded) 90f else 0f, label = "perm-chevron")
    // 安装时授予没有可执行动作，也不值得展开：它永远不会变
    val expandable = entry.kind != PermissionCatalog.Kind.INSTALL

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = expandable,
            ) { expanded = !expanded }
            .padding(horizontal = t.space4, vertical = t.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyLarge,
                color = t.fg,
            )
            if (!granted && entry.kind != PermissionCatalog.Kind.INSTALL) {
                // 只给一句后果，不铺三行：想看全的点开
                Text(
                    text = entry.deniedConsequence,
                    style = MaterialTheme.typography.labelSmall,
                    color = t.muted,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        when {
            entry.kind == PermissionCatalog.Kind.INSTALL ->
                Badge(text = "安装时授予", tone = BadgeTone.Neutral)
            granted -> Badge(text = "已授权", tone = BadgeTone.Success)
            // 特殊授权的动作名带上语境：只说「去设置」用户不知道跳过去要找什么
            entry.kind == PermissionCatalog.Kind.SPECIAL ->
                AppButton(text = "去开启", onClick = onOpenSystem, variant = AppButtonVariant.Ghost)
            else ->
                AppButton(text = "申请", onClick = onRuntimeRequest, variant = AppButtonVariant.Ghost)
        }
        if (expandable) {
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = if (expanded) "收起说明" else "展开说明",
                tint = t.muted,
                modifier = Modifier.size(t.space5).rotate(chevronAngle),
            )
        }
    }
    AnimatedVisibility(visible = expanded && expandable) {
        PermissionDetail(entry)
    }
}

/** 展开后的说明：用来做什么 / 不给会怎样 / 数据去向。 */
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
