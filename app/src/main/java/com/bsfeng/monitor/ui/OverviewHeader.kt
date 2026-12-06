package com.bsfeng.monitor.ui

// 从 ui/overview/OverviewComponents.kt 拆出：概览页头、44dp 图标按钮、三态分段控件。
// 拆出理由：OverviewComponents 触到 800 行门禁，而页头这三块与「五态块 / 今日面板」没有耦合 ——
// 前者只吃 token 与回调，后者吃 Record 聚合结果，正好一条缝。

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NavigateNext
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bsfeng.monitor.domain.trip.DayTimeline
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.AppToast
import com.bsfeng.monitor.ui.components.AreaChart
import com.bsfeng.monitor.ui.components.BarChart
import com.bsfeng.monitor.ui.components.Badge
import com.bsfeng.monitor.ui.components.ChartAxisLabels
import com.bsfeng.monitor.ui.components.EdgeState
import com.bsfeng.monitor.ui.components.EmptyState
import com.bsfeng.monitor.ui.components.ErrorState
import com.bsfeng.monitor.ui.components.FiveState
import com.bsfeng.monitor.ui.components.Legend
import com.bsfeng.monitor.ui.components.LegendItem
import com.bsfeng.monitor.ui.components.PieChart
import com.bsfeng.monitor.ui.components.StateSkeleton
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.components.rememberToastHostState
import com.bsfeng.monitor.ui.components.rowPressFeedback
import com.bsfeng.monitor.ui.components.staggerEnterAt
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.pressFeedback
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.components.Sparkline
import com.bsfeng.monitor.ui.live.CardHead
import com.bsfeng.monitor.ui.live.HeatStrip
import com.bsfeng.monitor.ui.live.LiveEventRow
import com.bsfeng.monitor.ui.live.MetaText
import com.bsfeng.monitor.ui.live.PLACEHOLDER
import com.bsfeng.monitor.ui.live.formatClock
import com.bsfeng.monitor.ui.live.recordTypeLabel
import com.bsfeng.monitor.ui.live.TypeIconDot
import com.bsfeng.monitor.ui.live.formatFullDate
import com.bsfeng.monitor.ui.live.peakOf
import com.bsfeng.monitor.ui.live.rollingHourAxisLabels
import com.bsfeng.monitor.ui.live.rollingHourStartAt
import com.bsfeng.monitor.ui.live.weekdayLabel
import com.bsfeng.monitor.ui.theme.DesignTokens
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.categoryDot
import com.bsfeng.monitor.ui.theme.fgFade
import com.bsfeng.monitor.ui.theme.onAccent
import com.bsfeng.monitor.ui.theme.sparkHeight
import kotlinx.coroutines.launch
import com.bsfeng.monitor.ui.trip.TripBand
import com.bsfeng.monitor.ui.trip.TripBandAxis
import com.bsfeng.monitor.ui.trip.TripBandLegend
import com.bsfeng.monitor.ui.trip.basisBadge
import com.bsfeng.monitor.ui.trip.tripCoverageNote
import com.bsfeng.monitor.ui.trip.tripHeadline
import java.util.Locale

// ───────────────────────────── 页头 / 分段 ─────────────────────────────

@Composable
internal fun OverviewHead(
    dateText: String,
    onBell: () -> Unit,
    onOpenTotp: (() -> Unit)? = null,
    /**
     * 铃铛的第二去向：通知记录开着时，铃铛直接进通知历史。
     *
     * 为什么不加第三个图标：原型约定页头最多两个 44dp 动作，三个会挤掉标题的呼吸；
     * 而「看起来像通知入口」的铃铛本来就该通向通知，而不是弹一句 toast。
     */
    onOpenNotification: (() -> Unit)? = null,
) {
    val t = LocalDesignTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("s01-head")
            // 原型：.content 顶部 8 + .screen-head 顶部 8（外层 Spacer 补 8，这里取 8）→ 盒高 78、内容起点 16
            .padding(start = t.space4, end = t.space4, top = t.space2, bottom = t.space3),
        // 原型 .screen-head 是 align-items:flex-start，右侧图标与日期行顶部对齐
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            MetaText(dateText)
            Spacer(Modifier.height(t.space2))
            // 原型 .h1 行盒 = 28 × leading-tight(1.05) ≈ 29.4；Compose 的 CJK 自然行盒是 41.3，
            // 固定 30dp 让行盒按原型取值，文字用 unbounded 正常绘制（不裁字形）。
            Box(Modifier.height(30.dp)) {
                Text(
                    "今日概览",
                    style = MaterialTheme.typography.headlineMedium,
                    color = t.fg,
                    modifier = Modifier.wrapContentHeight(Alignment.Top, unbounded = true),
                )
            }
        }
        Spacer(Modifier.width(t.space3))
        OverviewIconButton(
            icon = Icons.Outlined.Notifications,
            description = if (onOpenNotification != null) "通知历史" else "今日提醒",
            modifier = Modifier.testTag("s01-bell"),
            onClick = onOpenNotification ?: onBell,
        )
        if (onOpenTotp != null) {
            Spacer(Modifier.width(t.space2))
            // s01-goto-totp：原型 .screen-head 右上角第二个 icon-btn（盾形 = 验证器）
            OverviewIconButton(
                icon = Icons.Outlined.Security,
                description = "验证器",
                modifier = Modifier.testTag("s01-goto-totp"),
                onClick = onOpenTotp,
            )
        }
    }
}

/** 44dp 图标按钮：0.96 按下 + LIGHT 触感 + 仅键盘可见焦点环（锚点 s01-bell）。 */
@Composable
internal fun OverviewIconButton(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .then(modifier)
            .size(t.tapMin)
            .clip(CircleShape)
            .background(t.surface)
            .border(1.dp, t.borderSoft, CircleShape)
            .pressFeedback(interaction)
            .keyboardFocusRing(CircleShape)
            .clickable(interactionSource = interaction, indication = null) {
                haptic(HapticTone.LIGHT)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = t.fg2, modifier = Modifier.size(t.iconSize / 2).testTag("button.icon"))
    }
}

/**
 * 时间范围分段：三选一互斥、切换 120ms（--dur-state）、LIGHT 触感、44dp 段高 + 外框 4dp。
 * 键盘：左右方向键即时切换，Tab 只落在当前选中项（锚点 s01-range 的 click / 键盘 / focus 三行）。
 */
@Composable
internal fun RangeSegment(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onHaptic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(t.radiusPill)
    val focusRequesters = remember { List(RANGE_OPTIONS.size) { FocusRequester() } }
    // 键盘切换后的焦点请求不能在按键栈里直接发：此刻新段的 canFocus 还是 false
    // （下面 focusProperties 的 canFocus 要等重组才按新的 selected 重算），请求会当场失败；
    // 重组后旧段 canFocus=false、请求也落了空 → 焦点被清空，第一次切换后方向键再也到不了分段。
    // 口径照 MainScreen.kt:357-364 的 s02 chips：先记「下次该聚焦谁」，等重组把 canFocus 算完，
    // 再在 keyed effect 里请求（LaunchedEffect 在组件树应用之后才启动，那时 canFocus 已是新值）。
    var pendingFocusIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(pendingFocusIndex) {
        pendingFocusIndex?.let { index ->
            runCatching { focusRequesters[index].requestFocus() }
            pendingFocusIndex = null
        }
    }
    val segmentPad = t.space1
    Row(
        modifier = modifier
            .fillMaxWidth()
            // 原型 .segmented 是 52 内容 + 1px 上下边框 = 54（20-base.html:254-258）；
            // Compose 的 border 画在内侧不占布局，所以要显式把这 2dp 补回来
            .height(t.tapMin + segmentPad * 2 + 2.dp)
            .clip(shape)
            .background(t.fgFade(5))
            .border(1.dp, t.borderSoft, shape)
            .padding(segmentPad)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val next = when (event.key) {
                    Key.DirectionLeft -> selectedIndex - 1
                    Key.DirectionRight -> selectedIndex + 1
                    else -> return@onPreviewKeyEvent false
                }
                if (next in RANGE_OPTIONS.indices) {
                    // 先切状态、再把焦点请求交给重组后的 effect（不在按键栈里零帧 requestFocus）。
                    onSelect(next)
                    pendingFocusIndex = next
                }
                true
            },
        horizontalArrangement = Arrangement.spacedBy(segmentPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RANGE_OPTIONS.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val bg by androidx.compose.animation.animateColorAsState(
                targetValue = if (selected) t.surface else Color.Transparent,
                animationSpec = androidx.compose.animation.core.tween<Color>(t.durState),
                label = "segBg",
            )
            val fg by androidx.compose.animation.animateColorAsState(
                targetValue = if (selected) t.fg else t.muted,
                animationSpec = androidx.compose.animation.core.tween<Color>(t.durState),
                label = "segFg",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(t.tapMin)
                    .focusRequester(focusRequesters[index])
                    .focusProperties { canFocus = selected }
                    .keyboardFocusRing(shape)
                    .clip(shape)
                    .background(bg)
                    .clickable { onHaptic(); onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = fg,
                )
            }
        }
    }
}
