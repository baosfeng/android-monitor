package com.bsfeng.monitor.ui.device

// s29 设备使用（push 屏，原型 .open-design/src/screens/s29-设备使用.html）。
//
// 骨架照 s28 通知历史（OverlayPage + ScreenHead + 五态）：页头由外壳统一给返回，
// 内容区是同一份滚动容器（s29-content 挂在容器上，五态共用一个锚点）。
//
// 五态：加载 / 空（无记录或未授权）/ 错误 / 边界（超长应用名在排行卡内按行截断）/ 正常。
// 三档只在「正常态」内切换：档位条与数据一起被 LazyColumn 承载，切档后仍停在同一个滚动位置。
// 电池卡挂在页面尾且不随档位变（固定近 7 日，理由见 DeviceUsageBattery.kt 文件头）。

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bsfeng.monitor.ui.ScreenHead
import com.bsfeng.monitor.ui.components.EmptyState
import com.bsfeng.monitor.ui.components.ErrorState
import com.bsfeng.monitor.ui.components.SegmentedControl
import com.bsfeng.monitor.ui.components.StateSkeleton
import com.bsfeng.monitor.ui.foundation.OverlayPage
import com.bsfeng.monitor.ui.theme.LocalDesignTokens

/**
 * 设备使用整屏。
 *
 * 入口两处：设置页「设备使用」分组与概览快捷区。三块内容随档位变，电池卡固定近 7 日
 * （电是跨天连续量，按「今日」切会把整晚待机切成两半）。
 */
@Composable
fun DeviceUsageScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DeviceUsageViewModel = viewModel(),
) {
    val t = LocalDesignTokens.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // 去系统「使用情况访问」页授权，回来后重读一次（不重读则流量卡会一直停在「待授权」）
    var awaitingUsageAccessReturn by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (awaitingUsageAccessReturn) {
            awaitingUsageAccessReturn = false
            viewModel.refresh()
        }
        onPauseOrDispose { }
    }
    // 空态 CTA 与流量卡「去授权」共用：没有这条系统页的机型上静默失败，不崩
    val openUsageAccess: () -> Unit = {
        awaitingUsageAccessReturn = true
        // 系统没有这条设置页时静默失败：跳转失败不该把整屏打成错误态
        runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
    }
    OverlayPage(
        modifier = modifier,
        screenTag = "screen-s29",
        contentModifier = Modifier.fillMaxSize().testTag("s29-content"),
        head = { ScreenHead(title = "设备使用", onBack = onBack) },
    ) {
        when {
            // 首次加载才铺骨架：切档时保留旧数据，避免每次换档整屏闪一下
            state.loading && state.isEmpty -> StateSkeleton(
                Modifier.fillMaxWidth().padding(horizontal = t.space4).testTag("s29-loading"),
                rows = 6,
            )

            state.error != null -> ErrorState(
                // 异常原文只进日志：上屏只用概括文案（原型 s29 错态逐字）
                text = "本地数据库暂时不可用，已采集的记录不会丢失，稍后重试即可。",
                title = state.error ?: "设备数据读取失败",
                onRetry = viewModel::refresh,
                modifier = Modifier.fillMaxWidth().padding(horizontal = t.space4).testTag("s29-error"),
                actionModifier = Modifier.testTag("s29-error-retry"),
            )

            state.isEmpty -> EmptyState(
                text = "应用时长来自无障碍服务的前台识别，开启「实时监控」后开始累计；" +
                    "流量需要「使用情况访问」授权。",
                title = "还没有使用记录",
                icon = Icons.Outlined.Devices,
                // 已授权时不伪造跳转：CTA 只在确实缺授权时出现
                actionLabel = if (state.hasUsageAccess) null else "开启使用情况访问",
                onAction = if (state.hasUsageAccess) null else openUsageAccess,
                modifier = Modifier.fillMaxWidth().padding(horizontal = t.space4).testTag("s29-empty"),
                actionModifier = Modifier.testTag("s29-empty-grant"),
            )

            else -> DeviceUsageBody(
                state = state,
                onSelectPeriod = viewModel::setPeriod,
                onGrantUsageAccess = openUsageAccess,
            )
        }
    }
}

/** 正常态：档位条 + 该档的面板 + 固定近 7 日的电池卡。 */
@Composable
private fun DeviceUsageBody(
    state: DeviceUsageUiState,
    onSelectPeriod: (UsagePeriod) -> Unit,
    onGrantUsageAccess: () -> Unit,
) {
    val t = LocalDesignTokens.current
    val battBarsTag = Modifier.testTag("s29-batt-bars")
    val battSegTag = Modifier.testTag("s29-batt-seg")
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("s29-body"),
        contentPadding = PaddingValues(
            start = t.space4,
            end = t.space4,
            bottom = t.space6,
        ),
        verticalArrangement = Arrangement.spacedBy(t.space3),
    ) {
        item(key = "periodbar") {
            SegmentedControl(
                options = UsagePeriod.entries.map { it.label },
                selectedIndex = state.period.ordinal,
                onSelect = { index -> onSelectPeriod(UsagePeriod.entries[index]) },
                optionTags = listOf("s29-period-day", "s29-period-week", "s29-period-month"),
                modifier = Modifier.testTag("s29-periodbar"),
            )
        }
        item(key = "pane-" + state.period.key) {
            val paneTag = when (state.period) {
                UsagePeriod.DAY -> Modifier.testTag("s29-pane-day")
                UsagePeriod.WEEK -> Modifier.testTag("s29-pane-week")
                UsagePeriod.MONTH -> Modifier.testTag("s29-pane-month")
            }
            UsagePeriodPane(
                state = state,
                modifier = paneTag,
                onGrantUsageAccess = onGrantUsageAccess,
            )
        }
        item(key = "battery") {
            BatteryCard(
                battery = state.battery,
                dailyMs = state.batteryDailyMs,
                totalMs = state.batteryTotalMs,
                now = state.loadedAt,
                modifier = Modifier.testTag("s29-battery"),
                barsModifier = battBarsTag,
                segModifier = battSegTag,
            )
        }
    }
}
