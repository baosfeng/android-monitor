package com.bsfeng.monitor.record

import android.content.Context
import com.bsfeng.monitor.data.DatabaseHelper
import com.bsfeng.monitor.domain.model.RecordType
import com.bsfeng.monitor.util.DiagnosticCounters
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 「事件为什么没落库」的可观测性（审视 R3-05）：emit 的静默丢弃必须留下计数。
 *
 * 断言取**增量**而不是绝对值 —— DiagnosticCounters 是进程单例，同一个 JVM 里别的用例也在累加。
 * 与 [MonitorPauseGateTest] 同一套夹具：走真实 SQLite，断言的是事件表行数而不是内存标志。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordCollectorDropCountersTest {

    private lateinit var context: Context
    private lateinit var helper: DatabaseHelper
    private lateinit var store: RecordStore
    private lateinit var collector: RecordCollector

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        helper = DatabaseHelper(context)
        store = RecordStore(helper)
        val usageTracker = UsageTracker { record -> store.insertOrMerge(record) }
        collector = RecordCollector(store, usageTracker, RecordHandlerRegistry.createDefault(), geocoder = null)
        context.getSharedPreferences(MonitorPauseGate.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(MonitorPauseGate.KEY_PAUSED).commit()
        MonitorPauseGate.resetForTesting()
    }

    @After
    fun tearDown() {
        MonitorPauseGate.resetForTesting()
        helper.close()
    }

    @Test
    fun `暂停闸打开时 emit 不写库且 emitDroppedPaused 加一`() {
        val pausedBefore = DiagnosticCounters.emitDroppedPaused
        MonitorPauseGate.setPaused(true)

        collector.onAudioChanged("PLUGGED", "耳机", System.currentTimeMillis())

        assertEquals(
            "暂停期间不得落库（onAudioChanged 经 emit，与监控闸同一入口）",
            0,
            store.queryByType(RecordType.AUDIO, 0L, Long.MAX_VALUE).size,
        )
        assertEquals("被暂停闸拦下的事件必须计数，否则「为什么没落库」永远查不出来", pausedBefore + 1, DiagnosticCounters.emitDroppedPaused)
    }

    @Test
    fun `validate 拒收时 emitDroppedInvalid 加一且不写库`() {
        val invalidBefore = DiagnosticCounters.emitDroppedInvalid

        // ScreenHandler 只认 OFF / UNLOCKED / AD_SKIPPED / AD_SKIP_UNCONFIRMED
        collector.onScreenChanged("BOGUS", System.currentTimeMillis())

        assertEquals(
            "非法 action 被 validate 拦下，库里不该有 SCREEN 行",
            0,
            store.queryByType(RecordType.SCREEN, 0L, Long.MAX_VALUE).size,
        )
        assertEquals("被 validate 拒收的事件必须计数", invalidBefore + 1, DiagnosticCounters.emitDroppedInvalid)
    }

    @Test
    fun `正常落库不污染丢弃计数`() {
        val pausedBefore = DiagnosticCounters.emitDroppedPaused
        val invalidBefore = DiagnosticCounters.emitDroppedInvalid

        collector.onAudioChanged("PLUGGED", "耳机", System.currentTimeMillis())

        assertEquals("未暂停时事件应正常落库", 1, store.queryByType(RecordType.AUDIO, 0L, Long.MAX_VALUE).size)
        assertEquals("正常落库不得计入暂停丢弃", pausedBefore, DiagnosticCounters.emitDroppedPaused)
        assertEquals("正常落库不得计入无效丢弃", invalidBefore, DiagnosticCounters.emitDroppedInvalid)
    }
}
