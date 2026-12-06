package com.bsfeng.monitor.totp.ui

// 六屏共用的页壳与输入控件：TotpScaffold（push 屏：底部渐变 + 导航栏 + 可滚动内容）、
// TotpTextField（原型 .s25-in / .s26-in：surface 底 + 1px 描边 + 最小 48dp）。
// 只承接布局与 token，不含业务判断（校验在上层或 TotpFormat）。

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.AppButton
import com.bsfeng.monitor.ui.AppButtonVariant
import com.bsfeng.monitor.ui.foundation.pageBackdrop
import com.bsfeng.monitor.ui.theme.IOSNavigationBar
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.monitorMonoMeta

/**
 * push 屏页壳：全屏底衬 + iOS 导航栏 + 占满剩余高度、可纵向滚动的内容区。
 *
 * [onBack] 为 null 时不画返回键（由外壳接管返回），踩不到「双返回键」。
 */
@Composable
fun TotpScaffold(
    title: String,
    testTag: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    TotpScaffold(
        title = title,
        screenTag = testTag,
        contentTag = null,
        onBack = onBack,
        modifier = modifier,
        actions = actions,
        content = content,
    )
}

/**
 * 带内容区锚点的页壳（原型 sNN-content）。
 *
 * 原型把内容锚点挂在导航栏之下的滚动内容区上，实现同样挂在滚动列上：
 * 锚点盒即内容区盒，长页只判存在性（parity-native 对 -content 跳过几何）。
 */
@Composable
fun TotpScaffold(
    title: String,
    screenTag: String,
    contentTag: String?,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalDesignTokens.current
    Box(modifier.fillMaxSize().pageBackdrop()) {
        Column(Modifier.fillMaxSize().testTag(screenTag)) {
            // 状态栏避让放在导航栏这一层，而不是整列：整列 padding 会让状态栏露出渐变底、
            // 与下面同色的导航栏断开，页面就不再是沉浸式。这里让导航栏背景**顶到**状态栏，
            // 内容从它下面开始 —— 与设置子页（页头自带 statusBarsPadding）同一形态。
            Box(Modifier.fillMaxWidth().statusBarsPadding()) {
                IOSNavigationBar(title = title, onBack = onBack, actions = actions, background = false)
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .then(if (contentTag != null) Modifier.testTag(contentTag) else Modifier)
                    .padding(horizontal = t.space4, vertical = t.space2),
                verticalArrangement = Arrangement.spacedBy(t.space2),
                content = content,
            )
        }
    }
}

/**
 * 表单输入框（原型 .s25-in / .s26-in / .s27-in）。
 *
 * 只做视觉与 IME：值 / 错误 / 是否掩码都由调用方给。[obscure] 仅用于「备份密码」这类真密码；
 * 验证码本身永不走掩码（否则读屏会把它当密码字段朗读）。
 */
@Composable
fun TotpTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    invalid: Boolean = false,
    obscure: Boolean = false,
    mono: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    trailing: (@Composable () -> Unit)? = null,
) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(t.radiusMd)
    val baseStyle = if (mono) {
        monitorMonoMeta.copy(color = t.fg, fontSize = t.textBase)
    } else {
        MaterialTheme.typography.bodyLarge.copy(color = t.fg)
    }
    Column(modifier.fillMaxWidth()) {
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = t.fg2)
            Spacer(Modifier.height(t.space1))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = t.tapMin)
                .clip(shape)
                .background(t.surface)
                .border(1.dp, if (invalid) t.danger else t.borderSoft, shape)
                .padding(horizontal = t.space3, vertical = t.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    readOnly = readOnly,
                    singleLine = true,
                    textStyle = baseStyle,
                    cursorBrush = SolidColor(t.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    visualTransformation = if (obscure) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = label ?: placeholder },
                    decorationBox = { inner ->
                        if (value.isEmpty()) {
                            Text(placeholder, style = baseStyle, color = t.muted, maxLines = 1)
                        }
                        inner()
                    },
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(t.space2))
                trailing()
            }
        }
    }
}

/** 说明性小字（原型 .fine）：14sp、muted、行高 1.5。 */
@Composable
fun TotpFine(text: String, modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = t.muted,
        modifier = modifier.fillMaxWidth().padding(top = t.space2, bottom = t.space1),
    )
}

/** 分组标签（原型 .group-label）：14sp muted，带顶部间距。 */
@Composable
fun TotpGroupLabel(text: String, modifier: Modifier = Modifier, first: Boolean = true) {
    val t = LocalDesignTokens.current
    // 原型 .group-label{font-size:14px; margin:0 0 var(--space-2)}：**上下 margin 都被这条覆盖**，
    // 页面上写的 .mt-4 被同特异度的 margin:0 冲掉（实测第二组标签 y 紧贴上一组卡底，没有 16）。
    // 所以这里不给上内边距，只留底 8。
    // 早先统一 12 上 / 4 下，首组凭空高 8、后续组少 8，五条行锚点与两颗按钮整体漂 19–59dp。
    // 行盒按原型 .group-label（14px × 1.47 = 20.6）钉死：中文自然行盒是 1.47 倍的字体 metric，
    // labelMedium 撑出来的高度不稳定，会让每组整体下移 7 左右（s22 第二组行锚点因此偏 34–59dp）
    androidx.compose.foundation.layout.Box(
        modifier = modifier.fillMaxWidth().padding(bottom = t.space2),
    ) {
        androidx.compose.foundation.layout.Box(Modifier.height(GROUP_LABEL_LINE)) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = t.muted,
                modifier = Modifier.wrapContentHeight(Alignment.Top, unbounded = true),
            )
        }
    }
}

/** 原型 .group-label 行盒：14px × 1.47 ≈ 20.6。 */
private val GROUP_LABEL_LINE = 20.6.dp

/** 轻分隔线（原型 border-soft 1px）；[interaction] 仅用于让调用点复用同一按压源。 */
@Composable
fun TotpHairline(modifier: Modifier = Modifier) {
    val t = LocalDesignTokens.current
    Box(modifier.fillMaxWidth().height(1.dp).background(t.borderSoft))
}


/**
 * 识别失败横幅（原型 .s24-alert）：danger 10% 底 + 26% 描边 + 图标 + 两个动作。
 *
 * 抽到页壳里是因为它有两个落点：扫码页（相机 / 相册解码失败）与添加页（相册选图后
 * 解析失败）。后者原先只有 ViewModel 里写下的原因字符串，界面上一个字都不显示，
 * 用户看到的是「点完相册就静默退回添加页」——同一个组件出现在两处才不会漏。
 *
 * [title] 与动作文案可换：扫码页是「换一张图片」，添加页是「重新选一张」。
 */
@Composable
fun ScanFailureBanner(
    message: String,
    modifier: Modifier = Modifier,
    title: String = "没有识别到二维码",
    primaryLabel: String = "换一张图片",
    onPrimary: () -> Unit = {},
    secondaryLabel: String = "手动输入",
    onSecondary: () -> Unit = {},
) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(t.radiusMd)
    Column(
        modifier
            .fillMaxWidth()
            .padding(top = t.space3)
            .clip(shape)
            .background(t.danger.copy(alpha = t.danger.alpha * 0.1f))
            .border(1.dp, t.danger.copy(alpha = t.danger.alpha * 0.26f), shape)
            .padding(t.space3),
        verticalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(t.tapMin)
                    .clip(RoundedCornerShape(t.radiusSm))
                    .background(t.danger.copy(alpha = t.danger.alpha * 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Warning,
                    contentDescription = null,
                    tint = t.dangerText,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(t.space3))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = t.dangerText)
                Text(message, style = MaterialTheme.typography.bodySmall, color = t.fg2)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(t.space2)) {
            AppButton(
                text = primaryLabel,
                onClick = onPrimary,
                variant = AppButtonVariant.Ghost,
                modifier = Modifier.weight(1f),
            )
            AppButton(text = secondaryLabel, onClick = onSecondary, modifier = Modifier.weight(1f))
        }
    }
}

internal fun rememberNoIndication(): MutableInteractionSource = MutableInteractionSource()
