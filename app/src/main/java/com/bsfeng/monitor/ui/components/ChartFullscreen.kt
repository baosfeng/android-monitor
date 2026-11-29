package com.bsfeng.monitor.ui.components

// 来源：s07 统计页「图表全屏」需求（页面内浮窗式最大化，不是系统 Fullscreen API）；
// 职责：图表放大看的可复用载体 —— 窗口级遮罩 + 居中大面板 + 关闭按钮 + 返回键关闭 + 焦点回原处。
// 只做外壳：图本身仍由调用方按同一份数据重画，保证「全屏里看到的」与卡片里的一致。

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.dialogEnter
import com.bsfeng.monitor.ui.foundation.dialogExit
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade
import com.bsfeng.monitor.ui.theme.opaquePanel

/** 大面板占屏高的比例：上下各留约 6%，遮罩仍可见、也不贴到挖孔与手势条。 */
private const val FULLSCREEN_HEIGHT_FRACTION = 0.88f

/**
 * 图表全屏浮窗的开关状态（与触发按钮共用同一个实例）。
 *
 * 为什么状态要独立成类而不是 `var show by remember { mutableStateOf(false) }`：
 * 触发按钮在页面里、面板在窗口级浮层里，两边都要读同一份开关；关闭后的「焦点回原处」
 * 也靠这里记的代次衔接（与 `QuotaSettingsFocusReturn` 同一手法，见 [dismissGeneration]）。
 */
@Stable
class ChartFullscreenState {
    var visible: Boolean by mutableStateOf(false)
        private set

    /**
     * 每次真正关闭 +1。触发按钮用它判「这次关闭是不是我造成的」——
     * 代次没变就不抢焦点，避免页面刚组合时把焦点从搜索框抢走。
     */
    var dismissGeneration: Int by mutableIntStateOf(0)
        private set

    /** 触发按钮的焦点落点；lazy 是为了让纯 JVM 单测不必构造 Compose 的 requester。 */
    internal val triggerFocus: FocusRequester by lazy { FocusRequester() }

    fun open() {
        if (!visible) visible = true
    }

    /** 幂等：已经关闭时再调不重复计代次（避免一次关闭回两次焦）。 */
    fun close() {
        if (!visible) return
        visible = false
        dismissGeneration++
    }
}

/** 记住一份 [ChartFullscreenState]（页面级：触发按钮与 [ChartFullscreenHost] 各用一处）。 */
@Composable
fun rememberChartFullscreenState(): ChartFullscreenState = remember { ChartFullscreenState() }

/** 触发按钮的修饰符：挂上状态里的焦点落点，浮窗关闭后焦点自动回到这颗按钮。 */
fun Modifier.chartFullscreenTrigger(state: ChartFullscreenState): Modifier =
    focusRequester(state.triggerFocus)

/**
 * 图表全屏浮窗（页面内浮窗式最大化）：
 * 遮罩点即关、返回键关（走 [WindowOverlay] 的窗口级口径）、右上关闭按钮按 44dp 触达；
 * 打开时焦点进面板（读屏直接念面板标题），关闭后焦点回 [triggerFocus] 的触发按钮。
 *
 * 面板尺寸随屏：宽 = 屏宽 − 2×space3，高 = 屏高 × 0.88 —— 图表按 `fillMaxWidth` 重画即可放大，
 * 不用在调用方算尺寸。
 *
 * 用法：
 * ```
 * val fullscreen = rememberChartFullscreenState()
 * ChartCardHeader(onFullscreen = fullscreen::open, modifier = Modifier.chartFullscreenTrigger(fullscreen))
 * ChartFullscreenHost(fullscreen, title = "近 7 天支出趋势") { BigChart() }
 * ```
 */
@Composable
fun ChartFullscreenHost(
    state: ChartFullscreenState,
    title: String,
    modifier: Modifier = Modifier,
    /** 关闭按钮的可读名（读屏念「关闭」而不是「按钮」）。 */
    closeLabel: String = "关闭",
    /** 面板锚点（页面级：`s07-fullscreen-{unit}`）。 */
    panelTag: String = "chart.fullscreen",
    /** 关闭按钮锚点。 */
    closeTag: String = "chart.fullscreen-close",
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val shape = RoundedCornerShape(t.radiusLg)
    val panelFocus = remember { FocusRequester() }
    // 只有这里开过浮窗，才在关闭后回焦（首次组合不抢页面的焦点）
    var openedAtLeastOnce by remember { mutableStateOf(false) }
    // 每次打开都从「未进入」开始，AnimatedVisibility 才会真正播放入场动画（与 AppDialog 同口径）
    var entered by remember(state.visible) { mutableStateOf(false) }
    LaunchedEffect(state.visible) {
        entered = state.visible
        if (state.visible) openedAtLeastOnce = true
    }
    // 焦点进面板：等 AnimatedVisibility 把面板组合出来再请求（同一帧请求会撞「requester 未初始化」）
    LaunchedEffect(entered) {
        if (entered) runCatching { panelFocus.requestFocus() }
    }
    // 关闭后把焦点送回触发按钮：只认「这里确实开过又关掉」的那一次，
    // 代次为 0 或页面刚组合时不动焦点（否则会把焦点从搜索框抢走）
    LaunchedEffect(state.dismissGeneration) {
        if (!openedAtLeastOnce || state.dismissGeneration == 0) return@LaunchedEffect
        runCatching { state.triggerFocus.requestFocus() }
    }
    WindowOverlay(visible = state.visible, onDismiss = state::close, modifier = modifier) {
        AnimatedVisibility(
            visible = entered,
            modifier = Modifier.align(Alignment.Center).fillMaxWidth().fillMaxHeight(FULLSCREEN_HEIGHT_FRACTION),
            enter = dialogEnter(),
            exit = dialogExit(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(horizontal = t.space3)
                    .tokenShadow(3, shape)
                    .clip(shape)
                    // 面板不透明：全屏里全是要读的数，不能透出下面的卡片（与 AppDialog 同一偏离理由）
                    .background(t.opaquePanel)
                    .testTag(panelTag)
                    // 面板自己是焦点停位：打开后读屏从标题开始念，不会漏到后面的页面
                    .focusRequester(panelFocus)
                    .focusable()
                    .semantics { paneTitle = title }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { }
                    .padding(t.space4),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        color = t.fg,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(t.space2))
                    Box(
                        modifier = Modifier
                            .size(t.tapMin)
                            .clip(RoundedCornerShape(t.radiusPill))
                            .background(t.fgFade(5))
                            .border(1.dp, t.borderSoft, RoundedCornerShape(t.radiusPill))
                            .testTag(closeTag)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = LocalIndication.current,
                            ) {
                                haptic(HapticTone.LIGHT)
                                state.close()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = closeLabel,
                            tint = t.fg2,
                            modifier = Modifier.size(t.space5),
                        )
                    }
                }
                Spacer(Modifier.height(t.space3))
                Column(Modifier.fillMaxWidth().weight(1f)) { content() }
            }
        }
    }
}