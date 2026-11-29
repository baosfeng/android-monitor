package com.bsfeng.monitor.ui.live

import android.app.Application
import com.bsfeng.monitor.data.DatabaseHelper
import com.bsfeng.monitor.domain.model.Record
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.record.RecordAggregates
import com.bsfeng.monitor.record.RecordStore
import com.bsfeng.monitor.ui.overview.period.OverviewPeriod
import com.bsfeng.monitor.ui.overview.period.PeriodDataFeed
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone
import java.util.UUID

/**
 * s02 档位控制器：切档换窗口、非今日档吃事件缓存、今日档每轮重查。
 *
 * 用真库（Robolectric）而不是 mock：这里要验证的正是「切档后拿到的确实是那一档窗口的记录」，
 * 拿假数据就只是把实现重述一遍。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LivePeriodControllerTest {

    private lateinit var store: RecordStore
    private lateinit var controller: LivePeriodController
    private val originalZone: TimeZone = TimeZone.getDefault()
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val now: Long = LocalDate.of(2026, 3, 2).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
        val context: Application = RuntimeEnvironment.getApplication()
        val helper = DatabaseHelper.getInstance(context)
        helper.writableDatabase.execSQL("DELETE FROM records")
        store = RecordStore(helper)
        controller = LivePeriodController(PeriodDataFeed(store, RecordAggregates(helper)))
        seed()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    private fun insert(day: Int, hour: Int, month: Int = 3) {
        val ts = LocalDate.of(2026, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        store.insert(
            Record(id = UUID.randomUUID().toString(), type = RecordType.SCREEN, action = "UNLOCKED", timestamp = ts, label = "测试"),
        )
    }

    private fun seed() {
        insert(2, 9) // 今天
        insert(1, 20) // 昨天（近 7 天窗口内）
        insert(20, 8, month = 2) // 2 月 20 日（只在近 30 天窗口内）
    }

    @Test
    fun 今日档只取今天而近七天档取整段窗口() {
        controller.setPeriod(OverviewPeriod.TODAY)
        assertEquals(1, controller.events(now).size)

        controller.setPeriod(OverviewPeriod.WEEK)
        // 近 7 天 = 2/24..3/2：含昨天，不含 2/20
        assertEquals(2, controller.events(now).size)
    }

    @Test
    fun 非今日档在缓存寿命内不重查() {
        controller.setPeriod(OverviewPeriod.WEEK)
        val first = controller.events(now)
        // 同一档、同一次缓存窗口内：返回同一个实例，说明没有重新查库
        assertTrue(first === controller.events(now + 1_000L))
        // 超过缓存寿命后重查（新 List 实例）
        assertTrue(first !== controller.events(now + 20_000L))
    }

    @Test
    fun 今日档每轮都重查保证实时() {
        // 今日档 ttl = 0：连续两次都应当重查（列表可能新增了事件）
        controller.events(now)
        insert(2, 10)
        assertEquals(2, controller.events(now + 1L).size)
    }

    @Test
    fun 切档后快照立刻跟随新档且三档都在() {
        controller.refresh(now)
        controller.setPeriod(OverviewPeriod.MONTH)

        val state = controller.state(eventCount = 3)
        assertEquals(OverviewPeriod.MONTH, state.period)
        assertEquals(3, state.eventCount)
        assertEquals(30, state.current.events.buckets.size)
        assertEquals(24, state.stats.today.events.buckets.size)
        assertEquals(3.0, state.stats.month.events.total, 0.0001)
    }
}
