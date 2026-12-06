package com.bsfeng.monitor.finance.ui

// 来源：原 finance/ui/FinanceMainScreen.kt 的三段列表项；职责：页头导入按钮、月份条、KPI 卡、双入口卡、明细标题行。
//
// s04 口径（锚点账本）要求**逐控件锚点 + 逐控件按下反馈**，
// 共享壳件 FinanceScreenChrome / FinanceMainCards 没有可注入的 interactionSource，
// 因此本文件按共享基元（PressFeedback / Haptics / FocusRing）就地组合出本页专属部件；
// 与共享件的关系：按共享基元复用，按下尺度与基建唯一取值 0.96 的差 ≤0.03。


import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.model.Budget
import com.bsfeng.monitor.finance.model.FinanceStats
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.GlassCard
import com.bsfeng.monitor.ui.components.MotionToken
import com.bsfeng.monitor.ui.components.animatedAmount
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.components.springOf
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.pressFeedback
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade

/** 月份标签弹回时的起点缩放（锚点 s04-prev/s04-next：月份文字从 0.86 弹回 1）。 */
private const val MONTH_LABEL_BUMP_FROM = 0.86f

/**
 * 页头右侧「记账设置」圆形图标按钮（锚点 s04-settings）。
 *
 * 44×44（tap-min）、accent 齿轮、按下走共享基元 [pressFeedback]（0.96 / --dur-press，精简档自动省略）
 * + LIGHT 触觉。数据导入与预算设置都收进它打开的抽屉里，页头只留一个入口。
 */
@Composable
internal fun S04SettingsButton(onClick: () -> Unit) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(t.radiusPill)
    Box(
        modifier = Modifier
            .testTag("s04-settings")
            .size(t.tapMin)
            .pressFeedback(interaction)
            .clip(shape)
            .background(t.fgFade(5))
            .border(1.dp, t.borderSoft, shape)
            .keyboardFocusRing(shape)
            .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                haptic(HapticTone.LIGHT)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Settings,
            contentDescription = "记账设置",
            tint = t.accent,
            modifier = Modifier.size(t.iconSize),
        )
    }
}

/**
 * 月份条（锚点 s04-monthbar / s04-prev / s04-next）。
 *
 * 胶囊自身不接收点击（口径：点胶囊中部或描边无任何反馈），只有两侧 44dp 箭头是命中目标；
 * 胶囊高 52dp 由 44dp 箭头 + 上下各 space-1（4dp）自然撑出。
 */
@Composable
internal fun S04MonthBar(
    monthText: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onMonthNow: () -> Unit,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val bump = remember { Animatable(1f) }
    LaunchedEffect(monthText) {
        bump.snapTo(MONTH_LABEL_BUMP_FROM)
        bump.animateTo(1f, t.springOf(MotionToken.Press))
    }
    val shape = RoundedCornerShape(t.radiusPill)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 原型 .pad 只给水平 16（s04-记账.html:96），月份条紧贴页头；上下 8 会让子 Tab 条整体下移
            .padding(horizontal = t.space4)
            .testTag("s04-monthbar")
            .clip(shape)
            .background(t.fgFade(4))
            .border(1.dp, t.borderSoft, shape)
            .padding(t.space1),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        S04MonthArrow(tag = "s04-prev", description = "上个月", onClick = onPrevious) { label ->
            Icon(
                Icons.Filled.ChevronLeft,
                contentDescription = label,
                tint = t.accent,
                modifier = Modifier.size(t.iconSize),
            )
        }
        // 月份文字本身就是「回到本月」（锚点 s04-month-now）：页头是唯一的月份控制点，
        // 统计汇总子 Tab 不再放第二个月份条（原型已删 s07-monthbar 一系列）
        val monthInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .testTag("s04-month-now")
                .pressFeedback(monthInteraction)
                .clip(RoundedCornerShape(t.radiusPill))
                .clickable(
                    interactionSource = monthInteraction,
                    indication = LocalIndication.current,
                    onClickLabel = "回到本月",
                ) {
                    haptic(HapticTone.LIGHT)
                    onMonthNow()
                }
                .padding(horizontal = t.space2)
                .graphicsLayer {
                    scaleX = bump.value
                    scaleY = bump.value
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                monthText,
                style = MaterialTheme.typography.titleLarge,
                color = t.fg,
                fontWeight = FontWeight.SemiBold,
            )
        }
        S04MonthArrow(tag = "s04-next", description = "下个月", onClick = onNext) { label ->
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = label,
                tint = t.accent,
                modifier = Modifier.size(t.iconSize),
            )
        }
    }
}

/**
 * 月份条单侧箭头：48dp 命中区、按下 [pressFeedback] + LIGHT。
 *
 * 可读名只有一处：[description] 交给内容 lambda 落到图标上（同 [FinanceIconButton] 的口径）。
 */
@Composable
private fun S04MonthArrow(
    description: String,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    content: @Composable (String?) -> Unit,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(t.tapMin)
            .testTag(tag)
            .pressFeedback(interaction)
            .clip(RoundedCornerShape(t.radiusPill))
            .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                haptic(HapticTone.LIGHT)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) { content(description) }
}



/**
 * 明细标题行（锚点 s04-list）：左「交易明细」+ 右「最近 3 天 · X 笔 / 共 X 笔 / 暂无记录」。
 *
 * 标题与计数都不可点（口径：无按下反馈）；[modifier] 供调用方挂焦点请求
 * （锚点 s04-retry「错态卡消失后焦点回明细区标题」）。
 */
@Composable
internal fun FinanceMainListHead(
    currentMonth: String,
    groupedIsEmpty: Boolean,
    recentCount: Int,
    transactionCount: Int,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("s04-list")
            .padding(horizontal = t.space4, vertical = t.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "交易明细",
            style = MaterialTheme.typography.headlineSmall,
            color = t.fg,
            modifier = Modifier.weight(1f),
        )
        Text(
            // 原型 s04-listmeta（s04-finance-home.html:95 / :319）：当月 =「最近 3 天 · N 笔」，
            // 其它月份 =「共 N 笔」（N = 当月总笔数）。
            if (groupedIsEmpty) {
                "暂无记录"
            } else if (isCurrentMonth(currentMonth)) {
                "最近 3 天 · " + recentCount + " 笔"
            } else {
                "共 " + transactionCount + " 笔"
            },
            // 原型 .meta --text-sm 14px（20-base.html:177；s04:117 的 s04-listmeta 正是 .meta）：
            // 原先用 labelSmall 12sp，比原型小一档，也与同屏其它 meta 不一致。
            style = MaterialTheme.typography.bodySmall,
            color = t.meta,
        )
    }
}
