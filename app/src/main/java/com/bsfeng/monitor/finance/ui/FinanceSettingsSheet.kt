package com.bsfeng.monitor.finance.ui

// 记账页右上角齿轮打开的「记账设置」抽屉（原型 s04-settings-sheet）。
//
// 为什么收进抽屉：预算设置与数据导入原本是统计汇总子 Tab 顶部的两张入口卡，
// 它们既不是"统计的一部分"又要占首屏空间。抽屉把入口从内容流里挪到页头动作位，
// 三行都是同一个目的地（s06 预算 / s08 导入 / s09 应用设置）。

import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.components.BottomSheet
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.pressFeedback
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade

/**
 * 记账设置抽屉：预算设置 / 数据导入 / 应用设置。
 *
 * 每行 44dp 起、整行可点；导航前先 [onDismiss] 收起抽屉，避免返回时抽屉还压在上面。
 */
@Composable
internal fun FinanceSettingsSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onBudget: () -> Unit,
    onImport: () -> Unit,
    onAppSettings: () -> Unit,
) {
    val t = LocalDesignTokens.current
    BottomSheet(
        visible = visible,
        onDismiss = onDismiss,
        modifier = Modifier.testTag("s04-settings-sheet"),
    ) {
        Text(
            "记账设置",
            style = MaterialTheme.typography.titleMedium,
            color = t.fg,
            modifier = Modifier.padding(start = t.space1, top = t.space1, bottom = t.space2),
        )
        FinanceSettingsRow(
            icon = Icons.Filled.Savings,
            title = "预算设置",
            subtitle = "按分类设定月度上限",
            tag = "s04-settings-budget",
            onClick = { onDismiss(); onBudget() },
        )
        FinanceSettingsRow(
            icon = Icons.Filled.Download,
            title = "数据导入",
            subtitle = "从支付宝 / 微信账单 CSV 导入",
            tag = "s04-settings-import",
            onClick = { onDismiss(); onImport() },
        )
        FinanceSettingsRow(
            icon = Icons.Filled.Tune,
            title = "应用设置",
            subtitle = "主题、隐私与数据保留",
            tag = "s04-settings-app",
            onClick = { onDismiss(); onAppSettings() },
        )
        Spacer(Modifier.height(t.space3))
    }
}

/** 抽屉里的一行：图标块 + 标题/说明 + 右箭头，整行 44dp 起可点。 */
@Composable
private fun FinanceSettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(t.radiusMd)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .heightIn(min = t.tapMin)
            .pressFeedback(interaction)
            .clip(shape)
            .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                haptic(HapticTone.LIGHT)
                onClick()
            }
            .padding(vertical = t.space2, horizontal = t.space1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space3),
    ) {
        Box(
            modifier = Modifier
                .size(t.tapMin)
                .background(t.fgFade(5), shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = t.accent, modifier = Modifier.size(t.iconSize))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = t.fg)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = t.meta,
            modifier = Modifier.size(t.iconSize),
        )
    }
}
