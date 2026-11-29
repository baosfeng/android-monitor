package com.bsfeng.monitor.ui

import android.app.Application
import com.bsfeng.monitor.data.DatabaseHelper
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.RecordStore
import com.bsfeng.monitor.ui.live.HOUR_MS
import com.bsfeng.monitor.ui.live.startOfDaysAgo
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.util.TimeZone
import java.util.UUID

/**
 * 概览三档（今日 / 近 7 天 / 近 30 天）接到真库上后的口径。
 *
 * 重点钉三件事：① 三档桶数与 KPI 同源；② 切档不重算 —— 同一份快照里三档都在；
 * ③ 当前档位不会因为下一轮轮询被弹回「今日」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OverviewPeriodStateTest {

    private lateinit var store: RecordStore
    private val originalZone: TimeZone = TimeZone.getDefault()
    private val now: Long = java.time.ZonedDateTime.of(
        2026, 3, 2, 12, 0, 0, 0, ZoneId.of("Asia/Shanghai"),
    ).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
        val context: Application = RuntimeEnvironment.getApplication()
        val helper = DatabaseHelper.getInstance(context)
        helper.writableDatabase.execSQL("DELETE FROM records")
        store = RecordStore(helper)
        seed()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    private fun at(daysAgo: Int, hour: Int): Long = startOfDaysAgo(daysAgo, now) + hour * HOUR_MS

    private fun insert(timestamp: Long, type: RecordType, action: String, duration: Long? = null) {
        store.insert(
            Record(
                id = UUID.randomUUID().toString(),
                type = type,
                action = action,
                timestamp = timestamp,
                duration = duration,
                label = "测试",
            ),
        )
    }

    private fun seed() {
        insert(at(0, 9), RecordType.SCREEN, "AD_SKIPPED")
        insert(at(0, 10), RecordType.APP_USAGE, "USAGE", 120_000L)
        insert(at(3, 9), RecordType.WIFI, "CONNECTED")
        // 跨月：2 月 20 日（3/2 往前 10 天，仍在本月 30 天窗口内）
        insert(at(10, 9), RecordType.SCREEN, "AD_SKIPPED")
        // 窗口外：40 天前
        insert(at(40, 9), RecordType.WIFI, "CONNECTED")
    }

    @Test
    fun 三档桶数与合计都按窗口取且窗口外不计() = runBlocking {
        val vm = OverviewViewModel(RuntimeEnvironment.getApplication())
        val state = vm.buildSnapshot(now)

        assertEquals(24, state.periodStats.today.events.buckets.size)
        assertEquals(7, state.periodStats.week.events.buckets.size)
        assertEquals(30, state.periodStats.month.events.buckets.size)
        // 今日 2 条、近 7 天 3 条、近 30 天 4 条（40 天前那条被窗口丢弃）
        assertEquals(2.0, state.periodStats.today.events.total, 0.0001)
        assertEquals(3.0, state.periodStats.week.events.total, 0.0001)
        assertEquals(4.0, state.periodStats.month.events.total, 0.0001)
        // 与既有 KPI 同源：今日事件数 / 近 7 天事件数 / 近 30 天事件数
        assertEquals(state.todayEventCount.toDouble(), state.periodStats.today.events.total, 0.0001)
        assertEquals(state.weekEventCount.toDouble(), state.periodStats.week.events.total, 0.0001)
        assertEquals(state.monthEventCount.toDouble(), state.periodStats.month.events.total, 0.0001)
        // 跳过次数：今日 1、近 7 天 1、近 30 天 2（含 2/20 那条）
        assertEquals(1.0, state.periodStats.today.skips.total, 0.0001)
        assertEquals(2.0, state.periodStats.month.skips.total, 0.0001)
        // 活跃分钟：今日 2 分钟
        assertEquals(2.0, state.periodStats.today.activeMinutes.total, 0.0001)
    }

    @Test
    fun 默认档是今日切档后再刷新不会弹回今日() = runBlocking {
        val vm = OverviewViewModel(RuntimeEnvironment.getApplication())
        val first = vm.buildSnapshot(now)
        assertEquals(OverviewPeriod.TODAY, first.period)
        assertTrue(first.currentStats === first.periodStats.today)

        vm.setPeriod(OverviewPeriod.MONTH)
        val second = vm.buildSnapshot(now)

        assertEquals(OverviewPeriod.MONTH, second.period)
        // 切档后的快照仍带着三档全部数据：切回今日不需要再查库
        assertEquals(30, second.currentStats.events.buckets.size)
        assertEquals(4.0, second.currentStats.events.total, 0.0001)
        assertEquals(2.0, second.periodStats.today.events.total, 0.0001)
        assertEquals(second.periodStats.month, second.currentStats)
    }
}
