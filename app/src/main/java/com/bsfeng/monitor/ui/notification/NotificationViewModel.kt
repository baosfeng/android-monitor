package com.bsfeng.monitor.ui.notification

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bsfeng.monitor.notification.NotificationAppCount
import com.bsfeng.monitor.notification.NotificationDao
import com.bsfeng.monitor.notification.NotificationEntry
import com.bsfeng.monitor.core.di.serviceContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 通知历史页的状态。
 *
 * 分页口径与 [NotificationDao.queryPage] 一致：(ts, id) 复合游标，
 * 不重不漏 —— 同一毫秒的多条通知不会被页缝吃掉。
 */
data class NotificationUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val entries: List<NotificationEntry> = emptyList(),
    val todayCount: Int = 0,
    val topApps: List<NotificationAppCount> = emptyList(),
    val hasMore: Boolean = true,
    val query: String = "",
) {
    /** 按自然日分组（今天 / 昨天 / 更早），列表渲染直接消费。 */
    val grouped: List<Pair<LocalDate, List<NotificationEntry>>>
        get() = entries.groupBy { it.ts.toLocalDate() }.toList().sortedByDescending { it.first }

    private fun Long.toLocalDate(): LocalDate =
        Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()
}

/**
 * 通知历史的数据入口。
 *
 * 只读：所有写入都在 [com.bsfeng.monitor.notification.MonitorNotificationService] 里，
 * 页面不负责采集，只负责展示与删除。
 */
class NotificationViewModel(app: Application) : AndroidViewModel(app) {

    private companion object {
        /** 一页 50 条：原型 s28 的分页档位。 */
        const val PAGE_SIZE = 50
    }

    private val dao: NotificationDao = app.serviceContainer.notificationDao
    private val _state = MutableStateFlow(NotificationUiState())
    val state: StateFlow<NotificationUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    /** 重新加载第一页与统计（下拉刷新 / 从系统页回来后调用）。 */
    fun refresh() {
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val page = dao.queryPage(PAGE_SIZE, null, null)
                    val (from, to) = todayWindow()
                    Triple(page, dao.countBetween(from, to), dao.topAppsBetween(from, to, 3))
                }
            }
            result.onSuccess { (page, count, apps) ->
                _state.value = NotificationUiState(
                    loading = false,
                    entries = page,
                    todayCount = count,
                    topApps = apps,
                    hasMore = page.size >= PAGE_SIZE,
                )
            }.onFailure {
                _state.value = _state.value.copy(
                    loading = false,
                    error = "通知记录读取失败",
                )
            }
        }
    }

    /** 加载更早的一页（列表滚到底部时调用）。 */
    fun loadMore() {
        val current = _state.value
        if (current.loading || !current.hasMore || current.entries.isEmpty()) return
        val last = current.entries.last()
        viewModelScope.launch {
            val page = withContext(Dispatchers.IO) {
                runCatching { dao.queryPage(PAGE_SIZE, last.ts, last.id) }.getOrDefault(emptyList())
            }
            _state.value = current.copy(
                entries = current.entries + page,
                hasMore = page.size >= PAGE_SIZE,
            )
        }
    }

    /** 搜索：按应用名 / 标题 / 正文做本地过滤（量小，不建索引）。 */
    fun setQuery(text: String) {
        _state.value = _state.value.copy(query = text)
    }

    /** 清空全部通知记录（用户主动操作，不可撤销）。 */
    fun clearAll() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { dao.deleteAll() }
            refresh()
        }
    }

    /**
     * 今天的时间窗（本地时区零点到今天结束）。
     *
     * 用 [LocalDate.now] 而不是「最近 24 小时」：用户看到的「今天 128 条」应当与日历一致，
     * 跨零点后统计要归零。
     */
    private fun todayWindow(): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        val start = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
        return start to (start + 24L * 60 * 60 * 1000 - 1)
    }
}
