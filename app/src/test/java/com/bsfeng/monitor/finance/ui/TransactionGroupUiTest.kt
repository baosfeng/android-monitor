package com.bsfeng.monitor.finance.ui

// Robolectric + Compose：订单合并的界面口径 —— 折叠行只出一行（净额 + 整组笔数），
// 编辑页「同一订单」卡列出成员并能看到取消合并。纯逻辑在 TransactionGroupingTest。

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.bsfeng.monitor.finance.ListEntry
import com.bsfeng.monitor.finance.TransactionGrouping
import com.bsfeng.monitor.finance.model.Transaction
import com.bsfeng.monitor.parity.RegisterComponentActivityRule
import com.bsfeng.monitor.ui.components.FiveState
import com.bsfeng.monitor.ui.theme.LocalDesignTokens
import com.bsfeng.monitor.ui.theme.MonitorTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TransactionGroupUiTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val chain: TestRule = RuleChain.outerRule(RegisterComponentActivityRule()).around(compose)

    private fun expense(id: Long, amount: Double, date: String, key: String = "") = Transaction(
        id = id,
        type = 0,
        categoryName = "数码",
        amount = amount,
        accountName = "支付宝",
        date = date,
        dateTime = "$date 18:00:00",
        groupKey = key,
    )

    @Test
    fun `折叠行只出一行并显示整组笔数与净额`() {
        val key = "g-ui-1"
        val buy = expense(2, 100.0, "2026-11-20", key)
        val refund = expense(1, -30.0, "2026-11-18", key)
        val entries = TransactionGrouping.fold(listOf(buy, refund), mapOf(key to 2))

        compose.setContent {
            MonitorTheme(themeId = "apple") {
                val t = LocalDesignTokens.current
                LazyColumn(Modifier.fillMaxSize()) {
                    financeMainItems(
                        state = FiveState.POPULATED,
                        grouped = linkedMapOf("2026-11-20" to entries),
                        highlightId = -1L,
                        tokens = t,
                        onRowClick = {},
                        onAddClick = {},
                        onRetry = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("共 2 笔").assertIsDisplayed()
        compose.onNodeWithText("-¥70.00").assertIsDisplayed()
        // 被折叠的退款那笔不单独成行：整组只出现一行金额
        compose.onNodeWithText("+¥30.00").assertDoesNotExist()
    }

    @Test
    fun `未合并的单笔不显示组徽标`() {
        val single = expense(9, 38.0, "2026-11-20")
        compose.setContent {
            MonitorTheme(themeId = "apple") {
                val t = LocalDesignTokens.current
                LazyColumn(Modifier.fillMaxSize()) {
                    financeMainItems(
                        state = FiveState.POPULATED,
                        grouped = linkedMapOf("2026-11-20" to listOf(ListEntry(single, listOf(single), 1))),
                        highlightId = -1L,
                        tokens = t,
                        onRowClick = {},
                        onAddClick = {},
                        onRetry = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("-¥38.00").assertIsDisplayed()
        compose.onNodeWithText("共 1 笔").assertDoesNotExist()
    }

    @Test
    fun `同单卡列出成员并给出取消合并入口`() {
        val key = "g-ui-2"
        val buy = expense(2, 100.0, "2026-11-20", key)
        val refund = expense(1, -30.0, "2026-11-18", key)
        compose.setContent {
            MonitorTheme(themeId = "apple") {
                RecordGroupCard(
                    editing = buy,
                    mates = listOf(refund, buy),
                    busy = false,
                    onMergeClick = {},
                    onUnmergeClick = {},
                    onMateClick = {},
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("2 笔 · 净额", substring = true).assertIsDisplayed()
        compose.onNodeWithText("-¥70.00").assertIsDisplayed()
        compose.onNodeWithText("取消合并").assertIsDisplayed()
        compose.onNodeWithText("编辑中").assertIsDisplayed()
    }

    @Test
    fun `未合并时同单卡只留合并入口`() {
        val single = expense(5, 12.0, "2026-11-20")
        compose.setContent {
            MonitorTheme(themeId = "apple") {
                RecordGroupCard(
                    editing = single,
                    mates = emptyList(),
                    busy = false,
                    onMergeClick = {},
                    onUnmergeClick = {},
                    onMateClick = {},
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("单独一笔").assertIsDisplayed()
        compose.onNodeWithText("与同一订单的其他笔合并").assertIsDisplayed()
        compose.onNodeWithText("取消合并").assertDoesNotExist()
    }
}
