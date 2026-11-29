package com.bsfeng.monitor.finance.ui

// s07 第四轮「点柱 / 节点下方展开该桶明细」的界面级回归（Robolectric 渲染真实明细块）：
// 五档锚点 s07-detail-{day|week|month|year|all} 各自的字面量、行文案（时间 · 分类 · 金额）、
// 退款负号、读取失败只补一行、整块不可点且读屏能一次读完。

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import com.bsfeng.monitor.finance.FinancePeriod
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.parity.RegisterComponentActivityRule
import com.bsfeng.monitor.ui.theme.MonitorTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FinanceS07DetailUiTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val chain: TestRule = RuleChain.outerRule(RegisterComponentActivityRule()).around(compose)

    private fun tx(amount: Double, category: String, dateTime: String = "2026-10-18 18:32:21"): Transaction =
        Transaction(type = 0, categoryName = category, amount = amount, date = "2026-10-18", dateTime = dateTime)

    /** 一档明细块（真实卡片外壳之外的独立组合：只验「怎么摆 / 怎么念」）。 */
    private fun setBlocks(detailOf: (FinancePeriod) -> S07BucketDetail?) {
        compose.setContent {
            MonitorTheme(themeId = "apple") {
                Column {
                    FinancePeriod.entries.forEach { unit ->
                        detailOf(unit)?.let { S07BucketDetailBlock(it) }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tagged(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun printed(fragment: String): Boolean =
        compose.onAllNodesWithText(fragment, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun described(fragment: String): Boolean =
        compose.onAllNodesWithContentDescription(fragment, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `五档锚点各自字面量`() {
        val rows = listOf(tx(38.0, "餐饮"))
        setBlocks { unit -> S07BucketDetail(unit, rows) }
        assertTrue("今日", tagged("s07-detail-day"))
        assertTrue("本周", tagged("s07-detail-week"))
        assertTrue("本月", tagged("s07-detail-month"))
        assertTrue("本年", tagged("s07-detail-year"))
        assertTrue("全部", tagged("s07-detail-all"))
    }

    @Test
    fun `明细行写时间分类金额且退款带负号`() {
        setBlocks {
            S07BucketDetail(
                it,
                listOf(
                    tx(38.0, "餐饮"),
                    tx(1200.0, "购物"),
                    tx(-30.0, "餐饮"),
                ),
            )
        }
        // 行由三列组成（时间 / 分类 / 金额）：时间取 HH:mm、金额走 displayAmount
        assertTrue("时间取 HH:mm", printed("18:32"))
        assertTrue("分类", printed("餐饮"))
        assertTrue("金额两位小数 + 千分位", printed("¥1,200.00"))
        assertTrue("退款照显示负号", printed("-¥30.00"))
        // 整块一个焦点停位：读屏按「时间 · 分类 · 金额」一次读完三行，行本身不可点
        assertTrue(
            "读屏一次读完",
            described("18:32 · 餐饮 · ¥38.00，18:32 · 购物 · ¥1,200.00，18:32 · 餐饮 · -¥30.00"),
        )
        compose.onNodeWithTag("s07-detail-month").assertHasNoClickAction()
    }

    @Test
    fun `读取失败只补一行文案`() {
        setBlocks { S07BucketDetail(it, failed = true) }
        assertTrue("失败一行", printed("明细读取失败"))
        assertTrue("锚点仍在", tagged("s07-detail-day"))
    }

    @Test
    fun `读取中不组合明细块`() {
        setBlocks { S07BucketDetail(it).takeIf { detail -> detail.visible } }
        assertFalse("没有行也没有失败 → 不占位", tagged("s07-detail-day"))
    }
}
