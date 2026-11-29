package com.bsfeng.monitor.finance.ui

// 来源：定稿原型 s07 第四轮「本月日历热力图」（.open-design/impl-notes/s07-period-redesign.md 第四轮 §2 第 3 项）。
// 职责：本月档 7 列 × 5–6 行月历热力块（日号 + 当日支出深浅，今天描边、未来日期淡、点某天选中该日）；数据只吃
// PeriodStats.buckets（label 为日号 "1".."31"），解析失败 / 空桶时整块退化成一行说明、不画空网格。

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bsfeng.monitor.finance.model.PeriodBucket
import com.bsfeng.monitor.ui.components.AppCard
import com.bsfeng.monitor.ui.components.keyboardFocusRing
import com.bsfeng.monitor.ui.foundation.HapticTone
import com.bsfeng.monitor.ui.foundation.rememberHaptic
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.heatCell
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

private const val CAL_HEAT_LEVELS = 6 // 与 heatCell(intensity, levels) 的默认档数同源（原型 .h0..h5）
private const val CAL_COLUMNS = 7 // 周一..周日
private val CAL_CELL_H = 44.dp // 单行高 = 触达下限 --tap-min，7 列均分后单格约 46×44
private val CAL_CELL_GAP = 2.dp // 格间呼吸缝（原型日历格之间的 2px）
private val CAL_EDGE_W = 1.5.dp // 今天描边；选中日环用 2dp 画在热力底之外（深色格上也看得见），环内留 2dp 空隙

internal val S07_CALENDAR_WEEKDAYS: List<String> = listOf("一", "二", "三", "四", "五", "六", "日")
internal const val S07_CALENDAR_A11Y: String = "本月日历热力，点某天看该日支出"
internal const val S07_CALENDAR_EMPTY: String = "本月还没有每日数据"

/** 月历一格：日号 + 当日支出 + 热力深浅档（0 = 当日无支出）。 */
internal data class S07CalendarCell(val day: Int, val expense: Double, val level: Int)

/** 网格：cells 行优先铺满 7 × rows，null = 月首 / 月尾空格。 */
internal data class S07CalendarGrid(val month: YearMonth, val cells: List<S07CalendarCell?>, val rows: Int) {
    operator fun get(row: Int, col: Int): S07CalendarCell? = cells.getOrNull(row * CAL_COLUMNS + col)
}

/** 当日支出 → 热力档：0 = 无支出；有支出按占当月峰值的比例分到 1..levels-1。 */
internal fun s07HeatLevel(expense: Double, maxExpense: Double, levels: Int = CAL_HEAT_LEVELS): Int {
    if (expense <= 0.0 || maxExpense <= 0.0) return 0
    return (1 + ((expense / maxExpense) * (levels - 2)).roundToInt()).coerceIn(1, levels - 1)
}

/** 7 列 × 5–6 行网格；null = 不画格子（浏览月解析失败，或没有一个桶能解析成日号）。 */
internal fun s07CalendarGrid(yearMonth: String, buckets: List<PeriodBucket>): S07CalendarGrid? {
    val month = runCatching { YearMonth.parse(yearMonth) }.getOrNull() ?: return null
    val days = month.lengthOfMonth()
    val expenseByDay = buckets.mapNotNull { bucket ->
        bucket.label.toIntOrNull()?.takeIf { it in 1..days }?.let { it to bucket.expense }
    }.toMap()
    if (expenseByDay.isEmpty()) return null
    val peak = expenseByDay.values.max()
    val offset = month.atDay(1).dayOfWeek.value - 1
    val rows = (offset + days + CAL_COLUMNS - 1) / CAL_COLUMNS
    val cells = List(rows * CAL_COLUMNS) { index ->
        val day = index - offset + 1
        if (day !in 1..days) {
            null
        } else {
            val expense = expenseByDay[day] ?: 0.0
            S07CalendarCell(day, expense, s07HeatLevel(expense, peak))
        }
    }
    return S07CalendarGrid(month, cells, rows)
}

/** 日号 → buckets 下标（标签不是日号时按 1..N 顺序兜底）：点格复用主图的选中桶联动。 */
internal fun s07CalendarDayBucketIndex(buckets: List<PeriodBucket>, day: Int): Int {
    val hit = buckets.indexOfFirst { it.label.toIntOrNull() == day }
    return if (hit >= 0) hit else (day - 1).coerceIn(0, (buckets.size - 1).coerceAtLeast(0))
}

/**
 * 本月日历热力卡（锚点 s07-calendar-month 由调用点给）：整卡一个焦点停位，单格不挂 clickable（否则 42 格各成焦点停位），
 * 点选由网格整块命中测试接管、← → 移动选中日；yearMonth 浏览月、buckets 逐日桶、selectedIndex 共享选中桶（-1 = 无）。
 */
@Composable
internal fun FinanceStatsCalendarCard(
    yearMonth: String,
    today: LocalDate,
    buckets: List<PeriodBucket>,
    selectedIndex: Int,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalDesignTokens.current
    val haptic = rememberHaptic()
    val grid = s07CalendarGrid(yearMonth, buckets)
    val selectedDay = buckets.getOrNull(selectedIndex)?.label?.toIntOrNull()
    val keyNav = grid?.let { Modifier.chartKeyNav((selectedDay ?: 0) - 1, it.month.lengthOfMonth()) { i -> onSelectDay(i + 1) } } ?: Modifier
    Box(
        Modifier.padding(top = t.space3).then(modifier).fillMaxWidth().focusable().then(keyNav)
            .keyboardFocusRing(RoundedCornerShape(t.radiusLg))
            .semantics(mergeDescendants = true) { contentDescription = S07_CALENDAR_A11Y },
    ) {
        AppCard(modifier = Modifier.padding(horizontal = t.space4), padding = t.space4 + 1.dp) {
            StatsCardTitleRow("本月日历", "按日支出深浅")
            Spacer(Modifier.height(t.space2))
            if (grid == null) {
                Text(S07_CALENDAR_EMPTY, style = MaterialTheme.typography.bodySmall, color = t.meta)
            } else {
                Row(Modifier.fillMaxWidth()) {
                    S07_CALENDAR_WEEKDAYS.forEach { label ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = t.meta)
                        }
                    }
                }
                Spacer(Modifier.height(CAL_CELL_GAP))
                CalendarGridBody(grid, today, selectedDay) { day ->
                    haptic(HapticTone.LIGHT)
                    onSelectDay(day)
                }
                Spacer(Modifier.height(t.space2))
                Text("点某天看该日支出", style = MaterialTheme.typography.bodySmall, color = t.meta)
            }
        }
    }
}

/** 网格本体：列宽 weight 均分、行高固定，offset ÷（整块尺寸 ÷ 列数 / 行数）直接落到行列（与行优先布局同源）。 */
@Composable
private fun CalendarGridBody(
    grid: S07CalendarGrid,
    today: LocalDate,
    selectedDay: Int?,
    onSelectDay: (Int) -> Unit,
) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(t.radiusSm)
    val thisMonth = YearMonth.from(today)
    val selectDay by rememberUpdatedState(onSelectDay)
    Column(
        Modifier.fillMaxWidth().pointerInput(grid) {
            detectTapGestures { offset ->
                val col = (offset.x / (size.width / CAL_COLUMNS.toFloat())).toInt().coerceIn(0, CAL_COLUMNS - 1)
                val row = (offset.y / (size.height / grid.rows.toFloat())).toInt().coerceIn(0, grid.rows - 1)
                grid[row, col]?.let { selectDay(it.day) }
            }
        },
    ) {
        for (row in 0 until grid.rows) {
            Row(Modifier.fillMaxWidth().height(CAL_CELL_H)) {
                for (col in 0 until CAL_COLUMNS) {
                    val cell = grid[row, col]
                    val selected = cell != null && cell.day == selectedDay
                    Box(
                        Modifier.weight(1f).fillMaxHeight().padding(CAL_CELL_GAP)
                            .then(if (selected) Modifier.border(2.dp, t.accent, shape) else Modifier)
                            .padding(if (selected) 2.dp else 0.dp),
                    ) {
                        if (cell != null) DayCell(cell, grid.month == thisMonth && cell.day == today.dayOfMonth, grid.month.atDay(cell.day).isAfter(today))
                    }
                }
            }
        }
    }
}

/** 单格：热力底 + 日号；今天描边（选中日的环画在外层，不在这儿叠）。 */
@Composable
private fun DayCell(cell: S07CalendarCell, isToday: Boolean, isFuture: Boolean) {
    val t = LocalDesignTokens.current
    val shape = RoundedCornerShape(t.radiusSm)
    val edge = if (isToday) t.fg else Color.Transparent
    Box(
        Modifier.fillMaxSize().clip(shape).background(t.heatCell(cell.level)).border(CAL_EDGE_W, edge, shape),
        contentAlignment = Alignment.Center,
    ) {
        // 未来日期淡：日号退到 muted，格子本身也落在最浅一档（当日还没有支出）
        Text(cell.day.toString(), style = MaterialTheme.typography.labelSmall, color = if (isFuture) t.muted else t.fg)
    }
}

