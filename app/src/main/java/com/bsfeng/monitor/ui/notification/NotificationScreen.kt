package com.bsfeng.monitor.ui.notification

// s28 通知历史（原型 .open-design/src/screens/s28-通知历史.html）。
// 锚点逐字取自原型 data-od-id：screen-s28 / s28-content / s28-kpis / s28-kpi-today /
// s28-kpi-noisy / s28-kpi-mute / s28-search / s28-search-input / s28-day-today /
// s28-list-today / s28-day-yesterday / s28-list-yesterday / s28-load-more /
// s28-empty / s28-empty-grant / s28-error / s28-error-retry / s28-loading。
//
// 一行一条、标题与正文各单行截断 —— 通知正文长度不受控，两行会让列表变成参差不齐的砖块，
// 一屏能从 ~9 条掉到 ~5 条（信息密度是本页的第一目标）。

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bsfeng.monitor.notification.NotificationAppCount
import com.bsfeng.monitor.notification.NotificationEntry
import com.bsfeng.monitor.ui.ScreenHead
import com.bsfeng.monitor.ui.components.EmptyState
import com.bsfeng.monitor.ui.components.ErrorState
import com.bsfeng.monitor.ui.components.StateSkeleton
import com.bsfeng.monitor.ui.theme.InsetGroupedCard
import com.bsfeng.monitor.ui.foundation.OverlayPage
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.fgFade
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 通知历史整屏（push 屏，无底部 Tab）。
 *
 * 五态：加载 / 空（未授权或没有记录）/ 错误 / 正常 / 分页到底。
 * 搜索是本地过滤，不做数据库查询 —— 通知库按天清理后量级在千行内，
 * 一次全量读回内存比给正文建全文索引划算得多。
 */
@Composable
fun NotificationScreen(
    onBack: () -> Unit,
    viewModel: NotificationViewModel = viewModel(),
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val filtered = remember(state.entries, state.query) {
        if (state.query.isBlank()) {
            state.entries
        } else {
            val q = state.query.trim()
            state.entries.filter {
                it.appName.contains(q, true) || it.title.contains(q, true) || it.text.contains(q, true)
            }
        }
    }

    OverlayPage(
        modifier = modifier,
        screenTag = "screen-s28",
        contentModifier = Modifier.fillMaxSize(),
        head = { ScreenHead(title = "通知历史", onBack = onBack) },
    ) {
        when {
            state.loading && state.entries.isEmpty() -> StateSkeleton(
                Modifier.fillMaxWidth().padding(horizontal = t.space4).testTag("s28-loading"),
            )

            state.error != null -> ErrorState(
                text = "本地数据库暂时不可用，已记录的内容不会丢失。",
                title = state.error ?: "通知记录读取失败",
                onRetry = viewModel::refresh,
                modifier = Modifier.fillMaxWidth().padding(horizontal = t.space4).testTag("s28-error"),
                actionModifier = Modifier.testTag("s28-error-retry"),
            )

            state.entries.isEmpty() -> EmptyState(
                text = "需要在系统设置里开启「通知使用权」。开启后通知只存本机，" +
                    "正文里的验证码、卡号、手机号会自动打码。",
                title = "还没有记录到通知",
                actionLabel = "去开启通知使用权",
                onAction = { viewModel.refresh() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = t.space4).testTag("s28-empty"),
                actionModifier = Modifier.testTag("s28-empty-grant"),
            )

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().testTag("s28-content"),
                contentPadding = PaddingValues(
                    start = t.space4,
                    end = t.space4,
                    bottom = t.space4,
                ),
                verticalArrangement = Arrangement.spacedBy(t.space2),
            ) {
                item(key = "body") {
                    // s28-body：正常态的容器锚点（原型挂在 .content 内层的正常态 div 上）
                    Spacer(Modifier.height(0.dp).testTag("s28-body"))
                }
                item(key = "kpis") {
                    NotificationKpis(
                        todayCount = state.todayCount,
                        topApp = state.topApps.firstOrNull(),
                        filteredCount = state.todayCount - state.entries.count { it.ts.isToday() },
                    )
                }
                item(key = "search") {
                    NotificationSearchBar(
                        query = state.query,
                        onQueryChange = viewModel::setQuery,
                    )
                }
                stateEntries(filtered, viewModel, scope)
                if (state.hasMore) {
                    item(key = "more") {
                        LoadMoreRow(
                            onLoadMore = viewModel::loadMore,
                            modifier = Modifier.testTag("s28-load-more"),
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.stateEntries(
    entries: List<NotificationEntry>,
    viewModel: NotificationViewModel,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    entries.groupBy { it.ts.toLocalDate() }
        .toList()
        .sortedByDescending { it.first }
        .forEach { (day, dayEntries) ->
            item(key = "day-" + day.toString()) {
                NotificationDayHeader(day)
            }
            item(key = "list-" + day.toString()) {
                // 分组容器的锚点跟「今天 / 昨天」走：原型在两天各挂一个，更早的日期没有固定锚点。
                // testTag 必须写成字面量 —— 锚点门禁做的是静态文本扫描，表达式求值不到会被判缺失。
                val groupTag = when (day) {
                    LocalDate.now() -> Modifier.testTag("s28-list-today")
                    LocalDate.now().minusDays(1) -> Modifier.testTag("s28-list-yesterday")
                    else -> Modifier
                }
                InsetGroupedCard(modifier = Modifier.fillMaxWidth().then(groupTag)) {
                    dayEntries.forEachIndexed { index, entry ->
                        NotificationRow(entry = entry, isFirst = index == 0)
                    }
                }
            }
        }
}

private fun Long.toLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

private fun Long.isToday(): Boolean = toLocalDate() == LocalDate.now()

/** 三格 KPI：今天多少条 / 谁最吵 / 被过滤掉多少。 */
@Composable
private fun NotificationKpis(todayCount: Int, topApp: NotificationAppCount?, filteredCount: Int) {
    val t = LocalDesignTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().testTag("s28-kpis"),
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        KpiCell(
            label = "今天",
            value = todayCount.toString(),
            unit = "条",
            sub = "自然日口径",
            modifier = Modifier.weight(1f).testTag("s28-kpi-today"),
        )
        KpiCell(
            label = "最吵",
            value = (topApp?.count ?: 0).toString(),
            unit = "条",
            sub = topApp?.appName?.takeIf { it.isNotBlank() } ?: "暂无",
            modifier = Modifier.weight(1f).testTag("s28-kpi-noisy"),
        )
        KpiCell(
            label = "已过滤",
            value = filteredCount.coerceAtLeast(0).toString(),
            unit = "条",
            sub = "常驻 · 去重",
            modifier = Modifier.weight(1f).testTag("s28-kpi-mute"),
        )
    }
}

@Composable
private fun KpiCell(label: String, value: String, unit: String, sub: String, modifier: Modifier) {
    val t = LocalDesignTokens.current
    Column(
        modifier = modifier
            .background(t.surface, RoundedCornerShape(t.radiusMd))
            .padding(t.space3),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = t.muted,
            maxLines = 1,
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = t.fg,
                maxLines = 1,
            )
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
                modifier = Modifier.padding(start = 2.dp, bottom = 3.dp),
            )
        }
        Text(
            text = sub,
            style = MaterialTheme.typography.labelSmall,
            color = t.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NotificationSearchBar(query: String, onQueryChange: (String) -> Unit) {
    val t = LocalDesignTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = t.tapMin)
            .background(t.surface, RoundedCornerShape(t.radiusMd))
            .padding(horizontal = t.space3)
            .testTag("s28-search"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.space2),
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = t.muted,
            modifier = Modifier.size(t.space5),
        )
        androidx.compose.foundation.text.BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = t.fg),
            modifier = Modifier.weight(1f).testTag("s28-search-input"),
            decorationBox = { inner ->
                if (query.isEmpty()) {
                    Text(
                        text = "搜索应用或通知内容",
                        style = MaterialTheme.typography.bodyMedium,
                        color = t.muted,
                    )
                }
                inner()
            },
        )
    }
}

@Composable
private fun NotificationDayHeader(day: LocalDate) {
    val t = LocalDesignTokens.current
    Text(
        text = dayLabel(day),
        style = MaterialTheme.typography.labelSmall,
        color = t.muted,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = t.space2)
            .testTag(if (day == LocalDate.now()) "s28-day-today" else "s28-day-yesterday"),
    )
}

private fun dayLabel(day: LocalDate): String {
    val today = LocalDate.now()
    val prefix = when (day) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> day.format(DateTimeFormatter.ofPattern("M月d日"))
    }
    return prefix + " · " + day.format(DateTimeFormatter.ofPattern("M月d日"))
}

/**
 * 一条通知：应用色块 + 标题/正文各一行 + 右侧时间。
 *
 * 标题用应用名而不是通知标题：列表里「微信 / 张三：晚上见」比「张三 / 晚上见」更好扫读 ——
 * 用户找的是「哪个 App 又弹了」，通知标题本身往往就是正文的第一句。
 */
@Composable
private fun NotificationRow(entry: NotificationEntry, isFirst: Boolean) {
    val t = LocalDesignTokens.current
    Column {
        if (!isFirst) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(t.borderSoft),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(vertical = t.space2)
                .testTag("s28-notif-" + entry.id),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.space3),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(t.fgFade(8), RoundedCornerShape(t.radiusSm)),
                contentAlignment = Alignment.Center,
            ) {
                val initial = entry.appName.firstOrNull()?.toString() ?: "?"
                Text(text = initial, style = MaterialTheme.typography.labelLarge, color = t.fg2)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.appName.ifBlank { entry.pkg },
                    style = MaterialTheme.typography.bodyMedium,
                    color = t.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val body = listOf(entry.title, entry.text).filter { it.isNotBlank() }.joinToString("：")
                if (body.isNotBlank()) {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.labelSmall,
                        color = t.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // 时间只是标注，不是动作：这里**不加** clickable。
            // 真机审计踩过：曾给整行挂 clickable 弹出详情，结果时间文本被算成一个
            // 38.1dp 的独立点击区（低于 44dp 红线）。通知详情页还没做，先不伪造可点。
            Text(
                text = entry.ts.formatClock(),
                style = MaterialTheme.typography.labelSmall,
                color = t.muted,
            )
        }
    }
}

private fun Long.formatClock(): String =
    Instant.ofEpochMilli(this)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm"))

@Composable
private fun LoadMoreRow(onLoadMore: () -> Unit, modifier: Modifier) {
    val t = LocalDesignTokens.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = t.tapMin)
            .clickable(onClick = onLoadMore),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = "加载更早 20 条", style = MaterialTheme.typography.bodyMedium, color = t.accentText)
    }
}
